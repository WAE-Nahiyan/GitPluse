package com.example

import com.example.data.api.ArtifactDto
import com.example.data.download.ArtifactDownloadOutcome
import com.example.data.download.ArtifactDownloader
import com.example.data.download.DownloadMetadataRepository
import com.example.data.download.DownloadProgress
import com.example.data.download.DownloadStage
import com.example.data.download.FileDownloadMetadataStore
import com.example.data.download.NetworkMonitor
import com.example.data.download.RangeMode
import com.example.data.download.ResumableDownloadMetadata
import com.example.data.download.ResumableDownloadPolicy
import com.example.data.download.ZipArchiveValidator
import com.example.data.download.ZipValidationResult
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class DownloadResilienceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createValidApkZipBytes(apkCount: Int = 2): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            repeat(apkCount) { idx ->
                zos.putNextEntry(ZipEntry("build/app-$idx.apk"))
                zos.write("fake-apk-payload-$idx-0123456789abcdef".toByteArray())
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun createEmptyZipBytes(): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { }
        return baos.toByteArray()
    }

    private class FakeNetworkMonitor(
        var connected: Boolean = true,
        var metered: Boolean = false,
        var onAwait: (() -> Unit)? = null
    ) : NetworkMonitor {
        var awaitCalls = 0
        override fun isConnected(): Boolean = connected
        override fun isMetered(): Boolean = metered
        override suspend fun awaitConnected(isCancelled: () -> Boolean) {
            awaitCalls++
            onAwait?.invoke()
            connected = true
        }
    }

    private class InMemoryMetadataStore : DownloadMetadataRepository {
        private val map = mutableMapOf<Long, ResumableDownloadMetadata>()
        override fun save(metadata: ResumableDownloadMetadata) {
            map[metadata.artifactId] = metadata
        }
        override fun get(artifactId: Long): ResumableDownloadMetadata? = map[artifactId]
        override fun getAll(): List<ResumableDownloadMetadata> = map.values.toList()
        override fun remove(artifactId: Long) {
            map.remove(artifactId)
        }
        override fun cleanStale(dlDir: File, maxAgeMillis: Long, nowMillis: Long): Int = 0
    }

    private fun buildClient(interceptor: Interceptor): OkHttpClient =
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(interceptor)
            .build()

    @Test
    fun `policy retry backoff and HTTP classification are exact`() {
        assertEquals(1_000L, ResumableDownloadPolicy.backoffForRetryNumber(1))
        assertEquals(2_000L, ResumableDownloadPolicy.backoffForRetryNumber(2))
        assertEquals(4_000L, ResumableDownloadPolicy.backoffForRetryNumber(3))
        assertEquals(8_000L, ResumableDownloadPolicy.backoffForRetryNumber(4))

        assertTrue(ResumableDownloadPolicy.isRetryableHttpCode(500))
        assertTrue(ResumableDownloadPolicy.isRetryableHttpCode(502))
        assertTrue(ResumableDownloadPolicy.isRetryableHttpCode(503))
        assertTrue(ResumableDownloadPolicy.isRetryableHttpCode(408))
        assertTrue(ResumableDownloadPolicy.isRetryableHttpCode(429))

        assertFalse(ResumableDownloadPolicy.isRetryableHttpCode(401))
        assertFalse(ResumableDownloadPolicy.isRetryableHttpCode(403))
        assertFalse(ResumableDownloadPolicy.isRetryableHttpCode(404))
        assertFalse(ResumableDownloadPolicy.isRetryableHttpCode(410))

        assertEquals(RangeMode.APPEND, ResumableDownloadPolicy.resolveRangeMode(206, 128L))
        assertEquals(RangeMode.RESTART, ResumableDownloadPolicy.resolveRangeMode(200, 128L))
        assertEquals(RangeMode.RANGE_UNSATISFIABLE, ResumableDownloadPolicy.resolveRangeMode(416, 128L))

        assertEquals(1024L, ResumableDownloadPolicy.parseContentRangeTotal("bytes 100-1023/1024"))
        assertNull(ResumableDownloadPolicy.parseContentRangeTotal("bytes 100-1023/*"))
        assertNull(ResumableDownloadPolicy.parseContentRangeTotal(null))
    }

    @Test
    fun `zip archive validator verifies size and central directory`() {
        val validBytes = createValidApkZipBytes(1)
        val validFile = tempFolder.newFile("valid.zip").apply { writeBytes(validBytes) }
        assertEquals(ZipValidationResult.Valid, ZipArchiveValidator.validate(validFile, validBytes.size.toLong()))

        val mismatch = ZipArchiveValidator.validate(validFile, validBytes.size.toLong() + 50L)
        assertTrue(mismatch is ZipValidationResult.Invalid)
        assertEquals("Downloaded file is corrupt — retry", (mismatch as ZipValidationResult.Invalid).reason)

        val corruptFile = tempFolder.newFile("corrupt.zip").apply { writeBytes("not-a-zip".toByteArray()) }
        assertTrue(ZipArchiveValidator.validate(corruptFile, 0L) is ZipValidationResult.Invalid)

        val emptyZip = tempFolder.newFile("empty.zip").apply { writeBytes(createEmptyZipBytes()) }
        assertTrue(ZipArchiveValidator.validate(emptyZip, 0L) is ZipValidationResult.Invalid)
    }

    @Test
    fun `metadata store cleans stale part files and preserves fresh ones`() {
        val dlDir = tempFolder.newFolder("artifact_dl")
        val metaFile = File(dlDir, "resumable_downloads.json")
        val store = FileDownloadMetadataStore(metaFile)
        val now = 10_000_000_000L

        val oldPart = File(dlDir, "1.part").apply {
            writeBytes(ByteArray(32))
            setLastModified(now - (4L * 86_400_000L))
        }
        val freshPart = File(dlDir, "2.part").apply {
            writeBytes(ByteArray(64))
            setLastModified(now - 60_000L)
        }

        store.save(ResumableDownloadMetadata(1L, "o", "r", "old", oldPart.absolutePath, 32L, 100L, now - (4L * 86_400_000L)))
        store.save(ResumableDownloadMetadata(2L, "o", "r", "fresh", freshPart.absolutePath, 64L, 200L, now - 60_000L))

        val removed = store.cleanStale(dlDir, ResumableDownloadPolicy.STALE_PART_MAX_AGE_MILLIS, now)
        assertTrue(removed >= 1)
        assertFalse(oldPart.exists())
        assertTrue(freshPart.exists())
        assertNull(store.get(1L))
        assertNotNull(store.get(2L))
    }

    @Test
    fun `resumable download sends Range 206, strips auth on S3 redirect, validates, and cleans up`() = runTest {
        val cacheRoot = tempFolder.newFolder("cache_206")
        val dlDir = File(cacheRoot, "artifact_dl").apply { mkdirs() }
        val fullZip = createValidApkZipBytes(apkCount = 2)
        val split = fullZip.size / 2
        val partFile = File(dlDir, "101.part").apply { writeBytes(fullZip.copyOfRange(0, split)) }

        var apiAuthSeen: String? = null
        var s3AuthSeen: String? = "NOT_HIT"
        var s3RangeSeen: String? = null

        val client = buildClient { chain ->
            val req = chain.request()
            if (req.url.host == "api.github.com") {
                apiAuthSeen = req.header("Authorization")
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://signed-s3.example.com/artifact-101.zip?sig=abc")
                    .body("".toResponseBody(null))
                    .build()
            } else {
                s3AuthSeen = req.header("Authorization")
                s3RangeSeen = req.header("Range")
                val remainder = fullZip.copyOfRange(split, fullZip.size)
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                    .header("Accept-Ranges", "bytes")
                    .header("Content-Range", "bytes $split-${fullZip.size - 1}/${fullZip.size}")
                    .body(remainder.toResponseBody("application/zip".toMediaType()))
                    .build()
            }
        }

        val metaStore = InMemoryMetadataStore()
        val downloader = ArtifactDownloader(
            context = RuntimeEnvironment.getApplication(),
            downloadClient = client,
            tokenProvider = { "ghp_secret123456" },
            networkMonitor = FakeNetworkMonitor(),
            metadataStore = metaStore,
            retryDelayFn = {},
            cacheRootDir = cacheRoot
        )

        val outcome = downloader.downloadAndExtract(
            owner = "octo",
            repo = "repo",
            artifact = ArtifactDto(id = 101L, name = "app-apks", sizeInBytes = fullZip.size.toLong()),
            onProgress = {}
        )

        assertTrue("Expected MultipleApksFound (stops before MediaStore), got $outcome", outcome is ArtifactDownloadOutcome.MultipleApksFound)
        assertEquals("Bearer ghp_secret123456", apiAuthSeen)
        assertNull("Authorization MUST be stripped on S3 redirect!", s3AuthSeen)
        assertEquals("bytes=$split-", s3RangeSeen)
        assertFalse("Temp .part file must be deleted after completion", partFile.exists())
        assertFalse("Temp .zip file must be deleted after completion", File(dlDir, "101.zip").exists())
        assertNull(metaStore.get(101L))
        downloader.cleanupStaging((outcome as ArtifactDownloadOutcome.MultipleApksFound).stagingDirToClean)
    }

    @Test
    fun `server returning 200 restarts cleanly from zero`() = runTest {
        val cacheRoot = tempFolder.newFolder("cache_200")
        val dlDir = File(cacheRoot, "artifact_dl").apply { mkdirs() }
        val fullZip = createValidApkZipBytes(apkCount = 2)
        // Seed bogus partial bytes — server returning 200 must discard them cleanly
        File(dlDir, "102.part").writeBytes(ByteArray(20) { 0x55 })

        val client = buildClient { chain ->
            val req = chain.request()
            if (req.url.host == "api.github.com") {
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://signed-s3.example.com/artifact-102.zip")
                    .body("".toResponseBody(null))
                    .build()
            } else {
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(fullZip.toResponseBody("application/zip".toMediaType()))
                    .build()
            }
        }

        val downloader = ArtifactDownloader(
            context = RuntimeEnvironment.getApplication(),
            downloadClient = client,
            tokenProvider = { "ghp_secret" },
            networkMonitor = FakeNetworkMonitor(),
            metadataStore = InMemoryMetadataStore(),
            retryDelayFn = {},
            cacheRootDir = cacheRoot
        )

        val outcome = downloader.downloadAndExtract("octo", "repo", ArtifactDto(id = 102L, name = "pkg", sizeInBytes = fullZip.size.toLong())) {}
        assertTrue(outcome is ArtifactDownloadOutcome.MultipleApksFound)
        downloader.cleanupStaging((outcome as ArtifactDownloadOutcome.MultipleApksFound).stagingDirToClean)
    }

    @Test
    fun `transient failures retry with backoff and re-request fresh GitHub redirect URL`() = runTest {
        val cacheRoot = tempFolder.newFolder("cache_retry")
        val fullZip = createValidApkZipBytes(apkCount = 2)
        val redirectCount = AtomicInteger(0)
        val s3Attempts = AtomicInteger(0)
        val recordedBackoffs = mutableListOf<Long>()
        val progressStages = mutableListOf<DownloadProgress>()

        val client = buildClient { chain ->
            val req = chain.request()
            if (req.url.host == "api.github.com") {
                val n = redirectCount.incrementAndGet()
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://signed-s3.example.com/artifact-103-hop-$n.zip")
                    .body("".toResponseBody(null))
                    .build()
            } else {
                when (s3Attempts.incrementAndGet()) {
                    1 -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(503).message("Service Unavailable")
                        .body("".toResponseBody(null))
                        .build()
                    2 -> throw IOException("Connection reset by peer")
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(fullZip.toResponseBody("application/zip".toMediaType()))
                        .build()
                }
            }
        }

        val downloader = ArtifactDownloader(
            context = RuntimeEnvironment.getApplication(),
            downloadClient = client,
            tokenProvider = { "ghp_secret" },
            networkMonitor = FakeNetworkMonitor(),
            metadataStore = InMemoryMetadataStore(),
            retryDelayFn = { recordedBackoffs.add(it) },
            cacheRootDir = cacheRoot
        )

        val outcome = downloader.downloadAndExtract(
            "octo", "repo", ArtifactDto(id = 103L, name = "retry-pkg", sizeInBytes = fullZip.size.toLong())
        ) { progressStages.add(it) }

        assertTrue(outcome is ArtifactDownloadOutcome.MultipleApksFound)
        assertEquals("Every retry MUST re-fetch the redirect URL from GitHub", 3, redirectCount.get())
        assertEquals(listOf(1_000L, 2_000L), recordedBackoffs)
        assertTrue(progressStages.any { it.stage == DownloadStage.RETRYING && it.phaseLabel.contains("1/5") })
        assertTrue(progressStages.any { it.stage == DownloadStage.RETRYING && it.phaseLabel.contains("2/5") })
        downloader.cleanupStaging((outcome as ArtifactDownloadOutcome.MultipleApksFound).stagingDirToClean)
    }

    @Test
    fun `non retryable 401 403 404 fail immediately without retry and clean up part`() = runTest {
        val codes = listOf(401, 403, 404)
        for (code in codes) {
            val cacheRoot = tempFolder.newFolder("cache_$code")
            val dlDir = File(cacheRoot, "artifact_dl").apply { mkdirs() }
            val partFile = File(dlDir, "200.part").apply { writeBytes(ByteArray(12)) }
            val attempts = AtomicInteger(0)
            val backoffs = mutableListOf<Long>()

            val client = buildClient { chain ->
                attempts.incrementAndGet()
                Response.Builder()
                    .request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Err")
                    .body("".toResponseBody(null))
                    .build()
            }

            val downloader = ArtifactDownloader(
                context = RuntimeEnvironment.getApplication(),
                downloadClient = client,
                tokenProvider = { "ghp_secret" },
                networkMonitor = FakeNetworkMonitor(),
                metadataStore = InMemoryMetadataStore(),
                retryDelayFn = { backoffs.add(it) },
                cacheRootDir = cacheRoot
            )

            val outcome = downloader.downloadAndExtract("octo", "repo", ArtifactDto(id = 200L, name = "err")) {}
            assertTrue("Expected failure for HTTP $code", outcome is ArtifactDownloadOutcome.Failed)
            assertEquals("HTTP $code must NOT retry", 1, attempts.get())
            assertTrue(backoffs.isEmpty())
            assertFalse("Temp .part must be deleted on HTTP $code", partFile.exists())
        }
    }

    @Test
    fun `network drop pauses with waiting state and resumes when connected`() = runTest {
        val cacheRoot = tempFolder.newFolder("cache_net")
        val fullZip = createValidApkZipBytes(apkCount = 2)
        val net = FakeNetworkMonitor(connected = false, metered = true)
        val stages = mutableListOf<DownloadStage>()

        val client = buildClient { chain ->
            val req = chain.request()
            if (req.url.host == "api.github.com") {
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://signed-s3.example.com/net.zip")
                    .body("".toResponseBody(null))
                    .build()
            } else {
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(fullZip.toResponseBody("application/zip".toMediaType()))
                    .build()
            }
        }

        val downloader = ArtifactDownloader(
            context = RuntimeEnvironment.getApplication(),
            downloadClient = client,
            tokenProvider = { "ghp_secret" },
            networkMonitor = net,
            metadataStore = InMemoryMetadataStore(),
            retryDelayFn = {},
            cacheRootDir = cacheRoot
        )

        assertTrue(downloader.shouldWarnMetered(60L * 1024L * 1024L))
        assertFalse(downloader.shouldWarnMetered(10L * 1024L * 1024L))

        val outcome = downloader.downloadAndExtract("octo", "repo", ArtifactDto(id = 300L, name = "net", sizeInBytes = fullZip.size.toLong())) {
            stages.add(it.stage)
        }

        assertEquals(1, net.awaitCalls)
        assertTrue(stages.contains(DownloadStage.PAUSED_NETWORK))
        assertTrue(outcome is ArtifactDownloadOutcome.MultipleApksFound)
        downloader.cleanupStaging((outcome as ArtifactDownloadOutcome.MultipleApksFound).stagingDirToClean)
    }

    @Test
    fun `corrupt zip fails validation with clear message and deletes temp files`() = runTest {
        val cacheRoot = tempFolder.newFolder("cache_corrupt")
        val dlDir = File(cacheRoot, "artifact_dl").apply { mkdirs() }
        val metaStore = InMemoryMetadataStore()

        val client = buildClient { chain ->
            Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("definitely-not-a-valid-zip-archive".toResponseBody("application/zip".toMediaType()))
                .build()
        }

        val downloader = ArtifactDownloader(
            context = RuntimeEnvironment.getApplication(),
            downloadClient = client,
            tokenProvider = { "ghp_secret" },
            networkMonitor = FakeNetworkMonitor(),
            metadataStore = metaStore,
            retryDelayFn = {},
            cacheRootDir = cacheRoot
        )

        val outcome = downloader.downloadAndExtract("octo", "repo", ArtifactDto(id = 400L, name = "bad")) {}
        assertTrue(outcome is ArtifactDownloadOutcome.Failed)
        assertEquals("Downloaded file is corrupt — retry", (outcome as ArtifactDownloadOutcome.Failed).message)
        assertFalse(File(dlDir, "400.part").exists())
        assertFalse(File(dlDir, "400.zip").exists())
        assertNull(metaStore.get(400L))
    }
}
