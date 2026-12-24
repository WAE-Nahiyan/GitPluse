package com.example.data.download

import android.content.Context
import android.os.Build
import com.example.data.api.ArtifactDto
import com.example.data.api.GitHubApiClient
import com.example.data.security.TokenRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

sealed class ArtifactDownloadOutcome {
    data class SavedToDownloads(
        val saved: SavedApkResult,
        val shareableCacheApk: File?
    ) : ArtifactDownloadOutcome()

    data class NeedsSafDestination(
        val apkFile: File,
        val suggestedName: String,
        val sizeBytes: Long,
        val stagingDirToClean: File
    ) : ArtifactDownloadOutcome()

    data class MultipleApksFound(
        val apks: List<ExtractedApk>,
        val artifactName: String,
        val stagingDirToClean: File
    ) : ArtifactDownloadOutcome()

    data class Failed(val message: String) : ArtifactDownloadOutcome()
    data object Cancelled : ArtifactDownloadOutcome()
}

data class DownloadProgress(
    val artifactId: Long,
    val phaseLabel: String,
    val bytesRead: Long,
    val totalBytes: Long,
    val stage: DownloadStage = DownloadStage.DOWNLOADING,
    val retryAttempt: Int = 0,
    val maxRetries: Int = ResumableDownloadPolicy.MAX_ATTEMPTS
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val percent: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)
}

/**
 * Resilient APK artifact pipeline:
 * 1. Downloads incrementally to cacheDir/artifact_dl/<id>.part with HTTP Range resume (206 append / 200 restart).
 * 2. Re-requests the GitHub redirect URL on EVERY retry/resume (never reuses expired signed S3 URLs and
 *    NEVER forwards the Authorization header to non-api.github.com hosts).
 * 3. Automatic retry with backoff (1s -> 2s -> 4s -> 8s, max 5 attempts) ONLY on transient errors.
 *    Never retries 401/403/404/410.
 * 4. Network-aware pause ("Waiting for network…") & auto-resume via ConnectivityManager/NetworkCallback.
 * 5. Validates size + ZipFile central directory before extraction.
 * 6. Safely extracts with zip-slip/zip-bomb guards, saves APK via MediaStore (IS_PENDING) or SAF,
 *    and guarantees complete cleanup of .part, .zip, metadata, staging dir, and pending MediaStore rows.
 */
class ArtifactDownloader(
    private val context: Context,
    private val downloadClient: OkHttpClient = GitHubApiClient.createRedirectSafeDownloadClient(),
    private val tokenProvider: () -> String?,
    private val networkMonitor: NetworkMonitor = AndroidNetworkMonitor(context),
    private val metadataStore: DownloadMetadataRepository = FileDownloadMetadataStore(
        File(context.cacheDir, "artifact_dl/resumable_downloads.json")
    ),
    private val retryDelayFn: suspend (Long) -> Unit = { delay(it) },
    private val cacheRootDir: File = context.cacheDir
) {
    @Volatile
    private var activeCall: Call? = null
    private val cancelFlag = AtomicBoolean(false)

    private val dlDir: File
        get() = File(cacheRootDir, "artifact_dl").apply { mkdirs() }

    fun cancelActiveDownload() {
        cancelFlag.set(true)
        runCatching { activeCall?.cancel() }
    }

    fun shouldWarnMetered(artifactSizeBytes: Long): Boolean =
        networkMonitor.isMetered() && artifactSizeBytes >= ResumableDownloadPolicy.LARGE_FILE_METERED_THRESHOLD_BYTES

    fun cleanupStaleParts(): Int = metadataStore.cleanStale(dlDir)

    fun getResumableDownloads(): List<ResumableDownloadMetadata> {
        metadataStore.cleanStale(dlDir)
        return metadataStore.getAll()
    }

    fun discardResumable(artifactId: Long) {
        val meta = metadataStore.get(artifactId)
        meta?.let { runCatching { File(it.partPath).delete() } }
        runCatching { File(dlDir, "$artifactId.part").delete() }
        runCatching { File(dlDir, "$artifactId.zip").delete() }
        metadataStore.remove(artifactId)
    }

    suspend fun downloadAndExtract(
        owner: String,
        repo: String,
        artifact: ArtifactDto,
        onProgress: (DownloadProgress) -> Unit
    ): ArtifactDownloadOutcome = withContext(Dispatchers.IO) {
        cancelFlag.set(false)
        val partFile = File(dlDir, "${artifact.id}.part")
        val zipFile = File(dlDir, "${artifact.id}.zip")
        val stagingDir = File(cacheRootDir, "artifact_extract/${artifact.id}")
        var keepStagingForFollowUp = false
        var preservePartForRestart = false

        try {
            val token = tokenProvider()?.trim()
            if (token.isNullOrEmpty()) {
                return@withContext ArtifactDownloadOutcome.Failed("Missing GitHub token. Please sign in again.")
            }

            // If we already have a stale/empty .zip from a previous run, drop it before starting
            if (zipFile.exists()) {
                runCatching { zipFile.delete() }
            }

            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            onProgress(
                DownloadProgress(
                    artifactId = artifact.id,
                    phaseLabel = if (existingBytes > 0L) "Resuming download..." else "Connecting...",
                    bytesRead = existingBytes,
                    totalBytes = artifact.sizeInBytes,
                    stage = DownloadStage.CONNECTING
                )
            )

            val apiUrl = "https://api.github.com/repos/$owner/$repo/actions/artifacts/${artifact.id}/zip"
            val resultMeta = downloadWithResumeAndRetry(
                owner = owner,
                repo = repo,
                artifact = artifact,
                apiUrl = apiUrl,
                token = token,
                partFile = partFile,
                onProgress = onProgress
            )

            currentCoroutineContext().ensureActive()

            // Rename .part -> .zip atomically (with copy+delete fallback across filesystems)
            if (!partFile.renameTo(zipFile)) {
                partFile.copyTo(zipFile, overwrite = true)
                partFile.delete()
            }
            metadataStore.remove(artifact.id)

            // Validate archive size and central directory before extraction
            onProgress(
                DownloadProgress(
                    artifactId = artifact.id,
                    phaseLabel = "Validating archive...",
                    bytesRead = zipFile.length(),
                    totalBytes = if (resultMeta.expectedTotalBytes > 0L) resultMeta.expectedTotalBytes else zipFile.length(),
                    stage = DownloadStage.VALIDATING
                )
            )
            when (val validation = ZipArchiveValidator.validate(zipFile, resultMeta.expectedTotalBytes)) {
                is ZipValidationResult.Invalid -> {
                    return@withContext ArtifactDownloadOutcome.Failed(validation.reason)
                }
                ZipValidationResult.Valid -> Unit
            }

            currentCoroutineContext().ensureActive()

            onProgress(
                DownloadProgress(
                    artifactId = artifact.id,
                    phaseLabel = "Extracting APK...",
                    bytesRead = zipFile.length(),
                    totalBytes = zipFile.length(),
                    stage = DownloadStage.EXTRACTING
                )
            )

            when (
                val extract = ZipApkExtractor.extractAndFindApks(
                    zipFile = zipFile,
                    stagingDir = stagingDir,
                    isCancelled = { cancelFlag.get() }
                )
            ) {
                is ZipExtractResult.NoApkFound -> {
                    ArtifactDownloadOutcome.Failed(
                        "No .apk found inside '${artifact.name}' (${extract.extractedEntryCount} files checked). Temp files cleaned up."
                    )
                }

                is ZipExtractResult.Failure -> {
                    ArtifactDownloadOutcome.Failed(extract.reason)
                }

                is ZipExtractResult.Success -> {
                    if (extract.apks.size > 1) {
                        keepStagingForFollowUp = true
                        ArtifactDownloadOutcome.MultipleApksFound(
                            apks = extract.apks,
                            artifactName = artifact.name,
                            stagingDirToClean = stagingDir
                        )
                    } else {
                        val chosen = extract.apks.first()
                        val outcome = finalizeSelectedApk(
                            apk = chosen,
                            artifact = artifact,
                            stagingDir = stagingDir,
                            onProgress = onProgress
                        )
                        if (outcome is ArtifactDownloadOutcome.NeedsSafDestination) {
                            keepStagingForFollowUp = true
                        }
                        outcome
                    }
                }
            }
        } catch (ce: CancellationException) {
            if (!cancelFlag.get()) {
                // Non-user cancellation (e.g., process/scope teardown): keep .part for resume across restart
                preservePartForRestart = partFile.exists() && partFile.length() > 0L
            }
            ArtifactDownloadOutcome.Cancelled
        } catch (nre: NonRetryableDownloadException) {
            ArtifactDownloadOutcome.Failed(TokenRedactor.redact(nre.message))
        } catch (t: Throwable) {
            val redacted = TokenRedactor.redact(t.message)
            onProgress(
                DownloadProgress(
                    artifactId = artifact.id,
                    phaseLabel = "Download failed",
                    bytesRead = if (partFile.exists()) partFile.length() else 0L,
                    totalBytes = artifact.sizeInBytes,
                    stage = DownloadStage.FAILED
                )
            )
            ArtifactDownloadOutcome.Failed(
                if (redacted.isNotBlank()) redacted else "Artifact download failed."
            )
        } finally {
            activeCall = null
            // ALWAYS delete temporary ZIP archive
            runCatching { if (zipFile.exists()) zipFile.delete() }
            if (!preservePartForRestart) {
                runCatching { if (partFile.exists()) partFile.delete() }
                metadataStore.remove(artifact.id)
            }
            if (!keepStagingForFollowUp) {
                runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
            }
        }
    }

    suspend fun finalizeSelectedApk(
        apk: ExtractedApk,
        artifact: ArtifactDto,
        stagingDir: File,
        onProgress: (DownloadProgress) -> Unit
    ): ArtifactDownloadOutcome = withContext(Dispatchers.IO) {
        val safeName = ZipApkExtractor.sanitizeApkFileName(apk.fileName, artifact.name)
        onProgress(
            DownloadProgress(
                artifactId = artifact.id,
                phaseLabel = "Saving $safeName...",
                bytesRead = apk.sizeBytes,
                totalBytes = apk.sizeBytes,
                stage = DownloadStage.SAVING
            )
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val writer = AndroidMediaStoreApkWriter(context.contentResolver)
            val saved = ApkSaver.saveToMediaStoreDownloads(
                sourceApk = apk.file,
                displayName = safeName,
                writer = writer,
                isCancelled = { cancelFlag.get() }
            )
            val shareCopy = saved.getOrNull()?.let { copyToShareableCache(apk.file, safeName) }
            runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
            saved.fold(
                onSuccess = {
                    onProgress(
                        DownloadProgress(
                            artifactId = artifact.id,
                            phaseLabel = "Done",
                            bytesRead = it.sizeBytes,
                            totalBytes = it.sizeBytes,
                            stage = DownloadStage.DONE
                        )
                    )
                    ArtifactDownloadOutcome.SavedToDownloads(it, shareCopy)
                },
                onFailure = {
                    ArtifactDownloadOutcome.Failed(it.message ?: "Failed to save APK to Downloads.")
                }
            )
        } else {
            ArtifactDownloadOutcome.NeedsSafDestination(
                apkFile = apk.file,
                suggestedName = safeName,
                sizeBytes = apk.sizeBytes,
                stagingDirToClean = stagingDir
            )
        }
    }

    fun cleanupStaging(stagingDir: File) {
        runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
    }

    private fun copyToShareableCache(sourceApk: File, safeName: String): File? {
        return runCatching {
            val dir = File(cacheRootDir, "shared_apks").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() }
            }
            val dest = File(dir, safeName)
            sourceApk.copyTo(dest, overwrite = true)
            dest
        }.getOrNull()
    }

    private data class StreamOutcome(
        val bytesDownloaded: Long,
        val expectedTotalBytes: Long
    )

    private suspend fun downloadWithResumeAndRetry(
        owner: String,
        repo: String,
        artifact: ArtifactDto,
        apiUrl: String,
        token: String,
        partFile: File,
        onProgress: (DownloadProgress) -> Unit
    ): StreamOutcome {
        var attempt = 0
        var lastError: Throwable? = null
        var knownTotalBytes = artifact.sizeInBytes

        while (attempt < ResumableDownloadPolicy.MAX_ATTEMPTS) {
            currentCoroutineContext().ensureActive()
            if (cancelFlag.get()) throw CancellationException("Download cancelled by user.")

            // Wait for network before attempting if currently offline
            if (!networkMonitor.isConnected()) {
                val soFar = if (partFile.exists()) partFile.length() else 0L
                persistMeta(owner, repo, artifact, partFile, soFar, knownTotalBytes)
                onProgress(
                    DownloadProgress(
                        artifactId = artifact.id,
                        phaseLabel = "Waiting for network…",
                        bytesRead = soFar,
                        totalBytes = knownTotalBytes,
                        stage = DownloadStage.PAUSED_NETWORK,
                        retryAttempt = attempt
                    )
                )
                networkMonitor.awaitConnected { cancelFlag.get() }
                currentCoroutineContext().ensureActive()
                if (cancelFlag.get()) throw CancellationException("Download cancelled by user.")
            }

            attempt++
            try {
                // ALWAYS re-request the redirect URL from GitHub on every attempt/resume
                return streamSingleAttemptWithSafeRedirects(
                    owner = owner,
                    repo = repo,
                    artifact = artifact,
                    initialApiUrl = apiUrl,
                    token = token,
                    partFile = partFile,
                    knownTotalBytes = knownTotalBytes,
                    onTotalDiscovered = { discovered ->
                        if (discovered > 0L) knownTotalBytes = discovered
                    },
                    onProgress = onProgress
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (nre: NonRetryableDownloadException) {
                throw nre
            } catch (t: Throwable) {
                if (cancelFlag.get()) throw CancellationException("Download cancelled by user.")
                lastError = t

                val soFar = if (partFile.exists()) partFile.length() else 0L
                if (soFar > 0L) {
                    persistMeta(owner, repo, artifact, partFile, soFar, knownTotalBytes)
                }

                // If the failure happened because the network dropped, pause and wait for connectivity
                // without wasting the remaining retry budget unnecessarily.
                if (!networkMonitor.isConnected()) {
                    onProgress(
                        DownloadProgress(
                            artifactId = artifact.id,
                            phaseLabel = "Waiting for network…",
                            bytesRead = soFar,
                            totalBytes = knownTotalBytes,
                            stage = DownloadStage.PAUSED_NETWORK,
                            retryAttempt = attempt
                        )
                    )
                    networkMonitor.awaitConnected { cancelFlag.get() }
                    currentCoroutineContext().ensureActive()
                    if (attempt < ResumableDownloadPolicy.MAX_ATTEMPTS) {
                        continue
                    }
                }

                if (!ResumableDownloadPolicy.isRetryableException(t) ||
                    attempt >= ResumableDownloadPolicy.MAX_ATTEMPTS
                ) {
                    throw t
                }

                val backoffMs = ResumableDownloadPolicy.backoffForRetryNumber(attempt)
                onProgress(
                    DownloadProgress(
                        artifactId = artifact.id,
                        phaseLabel = "Retrying ($attempt/${ResumableDownloadPolicy.MAX_ATTEMPTS})…",
                        bytesRead = soFar,
                        totalBytes = knownTotalBytes,
                        stage = DownloadStage.RETRYING,
                        retryAttempt = attempt
                    )
                )
                retryDelayFn(backoffMs)
            }
        }

        throw lastError ?: IllegalStateException("Download failed after ${ResumableDownloadPolicy.MAX_ATTEMPTS} attempts.")
    }

    private suspend fun streamSingleAttemptWithSafeRedirects(
        owner: String,
        repo: String,
        artifact: ArtifactDto,
        initialApiUrl: String,
        token: String,
        partFile: File,
        knownTotalBytes: Long,
        onTotalDiscovered: (Long) -> Unit,
        onProgress: (DownloadProgress) -> Unit
    ): StreamOutcome {
        var currentUrl = initialApiUrl
        var redirects = 0
        val maxRedirects = 5
        var restartFromZeroOnRangeError = false

        while (redirects <= maxRedirects) {
            currentCoroutineContext().ensureActive()
            if (cancelFlag.get()) throw CancellationException("Download cancelled by user.")

            val parsedUrl = currentUrl.toHttpUrlOrNull()
                ?: throw NonRetryableDownloadException(null, "Invalid download URL.")
            val isGitHubApiHost = parsedUrl.host.equals(GitHubApiClient.API_HOST, ignoreCase = true)

            val requestBuilder = Request.Builder()
                .url(currentUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "GitDeck-Android/1.0")

            // CRITICAL: Only attach Authorization header when host is api.github.com!
            // Never forward PAT to signed S3 / Azure Blob redirect URLs.
            if (isGitHubApiHost) {
                requestBuilder.header("Authorization", "Bearer $token")
                requestBuilder.header("X-GitHub-Api-Version", "2022-11-28")
            }

            val existingBytes = if (!restartFromZeroOnRangeError && partFile.exists()) partFile.length() else 0L
            // Send Range header ONLY to the redirected artifact storage URL (or non-redirect download)
            if (!isGitHubApiHost && existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }

            val call = downloadClient.newCall(requestBuilder.build())
            activeCall = call
            val response = call.execute()

            response.use { resp ->
                if (resp.code in listOf(301, 302, 303, 307, 308)) {
                    val location = resp.header("Location")
                        ?: throw NonRetryableDownloadException(resp.code, "Redirect response missing Location header.")
                    val nextUrl = resp.request.url.resolve(location)?.toString()
                        ?: throw NonRetryableDownloadException(resp.code, "Malformed redirect URL.")
                    currentUrl = nextUrl
                    redirects++
                    return@use
                }

                // Handle 416 Range Not Satisfiable
                if (resp.code == 416 && existingBytes > 0L) {
                    val totalFromRange = ResumableDownloadPolicy.parseContentRangeTotal(resp.header("Content-Range"))
                    if (totalFromRange != null && existingBytes == totalFromRange) {
                        onTotalDiscovered(totalFromRange)
                        return StreamOutcome(existingBytes, totalFromRange)
                    }
                    // Otherwise restart cleanly from byte 0 on next hop
                    runCatching { partFile.delete() }
                    restartFromZeroOnRangeError = true
                    redirects++
                    return@use
                }

                if (!resp.isSuccessful) {
                    val msg = when (resp.code) {
                        401 -> "Token rejected (401) while downloading artifact."
                        403 -> "Access denied (403). Check repo/actions scope or artifact expiry."
                        404 -> "Artifact not found (404) or expired."
                        410 -> "Artifact has expired and is no longer downloadable (410)."
                        else -> "Download failed with HTTP ${resp.code}."
                    }
                    if (ResumableDownloadPolicy.isRetryableHttpCode(resp.code)) {
                        throw java.io.IOException(msg)
                    } else {
                        throw NonRetryableDownloadException(resp.code, msg)
                    }
                }

                val body = resp.body ?: throw java.io.IOException("Empty download response body.")
                val contentLength = body.contentLength()
                val rangeMode = ResumableDownloadPolicy.resolveRangeMode(resp.code, existingBytes)
                val shouldAppend = rangeMode == RangeMode.APPEND

                if (!shouldAppend && partFile.exists() && existingBytes > 0L) {
                    // Server returned 200 OK (ignored Range) -> restart cleanly from byte 0
                    runCatching { partFile.delete() }
                }

                val contentRangeTotal = ResumableDownloadPolicy.parseContentRangeTotal(resp.header("Content-Range"))
                val totalExpected = when {
                    contentRangeTotal != null -> contentRangeTotal
                    shouldAppend && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    knownTotalBytes > 0L -> knownTotalBytes
                    else -> artifact.sizeInBytes
                }
                if (totalExpected > 0L) onTotalDiscovered(totalExpected)

                val startOffset = if (shouldAppend) existingBytes else 0L
                var readTotal = startOffset
                var lastEmit = 0L
                var lastPersist = 0L

                FileOutputStream(partFile, shouldAppend).buffered().use { out ->
                    body.byteStream().buffered().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (cancelFlag.get()) throw CancellationException("Download cancelled by user.")
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            readTotal += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 80L || (totalExpected > 0L && readTotal == totalExpected)) {
                                lastEmit = now
                                onProgress(
                                    DownloadProgress(
                                        artifactId = artifact.id,
                                        phaseLabel = if (shouldAppend) "Resuming ZIP..." else "Downloading ZIP...",
                                        bytesRead = readTotal,
                                        totalBytes = totalExpected,
                                        stage = DownloadStage.DOWNLOADING
                                    )
                                )
                            }
                            if (now - lastPersist > 500L) {
                                lastPersist = now
                                persistMeta(owner, repo, artifact, partFile, readTotal, totalExpected)
                            }
                        }
                    }
                    out.flush()
                }
                persistMeta(owner, repo, artifact, partFile, readTotal, totalExpected)
                return StreamOutcome(bytesDownloaded = readTotal, expectedTotalBytes = totalExpected)
            }
        }
        throw java.io.IOException("Too many redirects while downloading artifact.")
    }

    private fun persistMeta(
        owner: String,
        repo: String,
        artifact: ArtifactDto,
        partFile: File,
        bytesDownloaded: Long,
        expectedSizeBytes: Long
    ) {
        metadataStore.save(
            ResumableDownloadMetadata(
                artifactId = artifact.id,
                owner = owner,
                repo = repo,
                artifactName = artifact.name,
                partPath = partFile.absolutePath,
                bytesDownloaded = bytesDownloaded,
                expectedSizeBytes = expectedSizeBytes,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }
}
