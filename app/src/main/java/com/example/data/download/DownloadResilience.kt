package com.example.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.data.api.GitHubApiClient
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlin.coroutines.resume

enum class DownloadStage {
    CONNECTING,
    DOWNLOADING,
    PAUSED_NETWORK,
    RETRYING,
    VALIDATING,
    EXTRACTING,
    SAVING,
    DONE,
    FAILED
}

enum class RangeMode {
    APPEND,
    RESTART,
    RANGE_UNSATISFIABLE
}

class NonRetryableDownloadException(
    val httpCode: Int? = null,
    override val message: String
) : RuntimeException(message)

object ResumableDownloadPolicy {
    const val MAX_ATTEMPTS = 5
    const val LARGE_FILE_METERED_THRESHOLD_BYTES = 50L * 1024L * 1024L // 50 MB
    const val STALE_PART_MAX_AGE_MILLIS = 3L * 24L * 60L * 60L * 1000L // 3 days
    val RETRY_BACKOFF_MILLIS = listOf(1_000L, 2_000L, 4_000L, 8_000L)

    fun backoffForRetryNumber(retryNumber: Int): Long {
        if (RETRY_BACKOFF_MILLIS.isEmpty()) return 1_000L
        val idx = (retryNumber - 1).coerceIn(0, RETRY_BACKOFF_MILLIS.lastIndex)
        return RETRY_BACKOFF_MILLIS[idx]
    }

    fun isRetryableHttpCode(code: Int): Boolean =
        code in 500..599 || code == 408 || code == 429

    fun isRetryableException(t: Throwable): Boolean =
        t is IOException && t !is java.io.FileNotFoundException

    fun resolveRangeMode(httpCode: Int, requestedOffset: Long): RangeMode = when {
        httpCode == 206 && requestedOffset > 0L -> RangeMode.APPEND
        httpCode == 416 -> RangeMode.RANGE_UNSATISFIABLE
        else -> RangeMode.RESTART
    }

    fun supportsByteRanges(acceptRangesHeader: String?): Boolean =
        acceptRangesHeader?.contains("bytes", ignoreCase = true) == true

    /**
     * Parses total archive size from HTTP Content-Range header, e.g. `bytes 100-999/1000`.
     */
    fun parseContentRangeTotal(contentRangeHeader: String?): Long? {
        if (contentRangeHeader.isNullOrBlank()) return null
        val slashPart = contentRangeHeader.substringAfter('/', missingDelimiterValue = "").trim()
        if (slashPart.isEmpty() || slashPart == "*") return null
        return slashPart.toLongOrNull()?.takeIf { it > 0L }
    }
}

sealed class ZipValidationResult {
    data object Valid : ZipValidationResult()
    data class Invalid(val reason: String) : ZipValidationResult()
}

object ZipArchiveValidator {
    fun validate(zipFile: File, expectedSizeBytes: Long): ZipValidationResult {
        if (!zipFile.exists() || zipFile.length() <= 0L) {
            return ZipValidationResult.Invalid("Downloaded file is corrupt — retry")
        }
        val actualLength = zipFile.length()
        if (expectedSizeBytes > 0L && actualLength != expectedSizeBytes) {
            return ZipValidationResult.Invalid("Downloaded file is corrupt — retry")
        }
        return try {
            ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                if (!entries.hasMoreElements()) {
                    ZipValidationResult.Invalid("Downloaded file is corrupt — retry")
                } else {
                    // Touch central directory entries to confirm structure is intact
                    var count = 0
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.name.isBlank()) {
                            return ZipValidationResult.Invalid("Downloaded file is corrupt — retry")
                        }
                        count++
                        if (count > ZipApkExtractor.DEFAULT_MAX_ENTRIES + 50) break
                    }
                    ZipValidationResult.Valid
                }
            }
        } catch (_: Throwable) {
            ZipValidationResult.Invalid("Downloaded file is corrupt — retry")
        }
    }
}

@JsonClass(generateAdapter = true)
data class ResumableDownloadMetadata(
    val artifactId: Long,
    val owner: String,
    val repo: String,
    val artifactName: String,
    val partPath: String,
    val bytesDownloaded: Long,
    val expectedSizeBytes: Long,
    val updatedAtMillis: Long
)

interface DownloadMetadataRepository {
    fun save(metadata: ResumableDownloadMetadata)
    fun get(artifactId: Long): ResumableDownloadMetadata?
    fun getAll(): List<ResumableDownloadMetadata>
    fun remove(artifactId: Long)
    fun cleanStale(dlDir: File, maxAgeMillis: Long = ResumableDownloadPolicy.STALE_PART_MAX_AGE_MILLIS, nowMillis: Long = System.currentTimeMillis()): Int
}

class FileDownloadMetadataStore(
    private val metadataFile: File,
    moshi: Moshi = GitHubApiClient.createMoshi()
) : DownloadMetadataRepository {
    private val lock = Any()
    private val adapter = moshi.adapter<List<ResumableDownloadMetadata>>(
        Types.newParameterizedType(List::class.java, ResumableDownloadMetadata::class.java)
    )

    override fun save(metadata: ResumableDownloadMetadata) {
        synchronized(lock) {
            val current = readLocked().filterNot { it.artifactId == metadata.artifactId } + metadata
            writeLocked(current)
        }
    }

    override fun get(artifactId: Long): ResumableDownloadMetadata? {
        synchronized(lock) {
            return readLocked().firstOrNull { it.artifactId == artifactId }
        }
    }

    override fun getAll(): List<ResumableDownloadMetadata> {
        synchronized(lock) {
            return readLocked().filter { meta ->
                val f = File(meta.partPath)
                f.exists() && f.length() > 0L
            }
        }
    }

    override fun remove(artifactId: Long) {
        synchronized(lock) {
            val next = readLocked().filterNot { it.artifactId == artifactId }
            writeLocked(next)
        }
    }

    override fun cleanStale(dlDir: File, maxAgeMillis: Long, nowMillis: Long): Int {
        var removedCount = 0
        synchronized(lock) {
            val cutoff = nowMillis - maxAgeMillis
            if (dlDir.exists()) {
                dlDir.listFiles()?.forEach { file ->
                    if ((file.name.endsWith(".part") || file.name.endsWith(".zip")) && file.lastModified() < cutoff) {
                        if (runCatching { file.delete() }.getOrDefault(false)) {
                            removedCount++
                        }
                    }
                }
            }
            val current = readLocked()
            val kept = current.filter { meta ->
                val f = File(meta.partPath)
                val fresh = meta.updatedAtMillis >= cutoff
                val valid = f.exists() && f.length() > 0L && f.lastModified() >= cutoff
                if (!fresh || !valid) {
                    runCatching { if (f.exists()) f.delete() }
                    removedCount++
                    false
                } else {
                    true
                }
            }
            if (kept.size != current.size) {
                writeLocked(kept)
            }
        }
        return removedCount
    }

    private fun readLocked(): List<ResumableDownloadMetadata> {
        if (!metadataFile.exists()) return emptyList()
        return runCatching {
            adapter.fromJson(metadataFile.readText()).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun writeLocked(list: List<ResumableDownloadMetadata>) {
        runCatching {
            metadataFile.parentFile?.mkdirs()
            if (list.isEmpty()) {
                if (metadataFile.exists()) metadataFile.delete()
            } else {
                metadataFile.writeText(adapter.toJson(list))
            }
        }
    }
}

interface NetworkMonitor {
    fun isConnected(): Boolean
    fun isMetered(): Boolean
    suspend fun awaitConnected(isCancelled: () -> Boolean)
}

class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override fun isConnected(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun isMetered(): Boolean = connectivityManager.isActiveNetworkMetered

    override suspend fun awaitConnected(isCancelled: () -> Boolean) {
        if (isConnected() || isCancelled()) return

        suspendCancellableCoroutine { cont ->
            val resumed = AtomicBoolean(false)
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(Unit)
                    }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        resumed.compareAndSet(false, true) && cont.isActive
                    ) {
                        cont.resume(Unit)
                    }
                }
            }

            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            val registered = runCatching {
                connectivityManager.registerNetworkCallback(request, callback)
            }.isSuccess

            if (!registered) {
                if (resumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(Unit)
                }
                return@suspendCancellableCoroutine
            }

            cont.invokeOnCancellation {
                runCatching { connectivityManager.unregisterNetworkCallback(callback) }
            }

            // Re-check immediately after registration to avoid race condition
            if ((isConnected() || isCancelled()) && resumed.compareAndSet(false, true) && cont.isActive) {
                runCatching { connectivityManager.unregisterNetworkCallback(callback) }
                cont.resume(Unit)
            }
        }

        // Small settle delay when connectivity returns
        if (!isCancelled()) {
            delay(300L)
        }
    }
}
