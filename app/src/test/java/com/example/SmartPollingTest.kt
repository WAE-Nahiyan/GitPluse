package com.example

import com.example.data.api.GitHubApiService
import com.example.data.api.JobsResponseDto
import com.example.data.api.WorkflowRunDto
import com.example.data.api.WorkflowRunsResponseDto
import com.example.data.local.CacheDao
import com.example.data.local.CachedJsonEntity
import com.example.data.local.RecentRepoEntity
import com.example.data.polling.SmartPollingController
import com.example.data.polling.SmartPollingPolicy
import com.example.data.repository.ApiResult
import com.example.data.repository.GitHubRepository
import com.example.data.security.TokenStorage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Headers
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class SmartPollingTest {

    private fun baseInputs(
        isScreenActive: Boolean = true,
        isAppForeground: Boolean = true,
        isAutoRefreshEnabled: Boolean = true,
        hasCompletedInitialFetch: Boolean = true,
        hasActiveItems: Boolean = true,
        baseIntervalSeconds: Int = 5,
        rateLimitRemaining: Int = 4500,
        rateLimitResetEpochSec: Long = 10_000L,
        nowEpochSec: Long = 9_900L
    ) = SmartPollingPolicy.Inputs(
        isScreenActive = isScreenActive,
        isAppForeground = isAppForeground,
        isAutoRefreshEnabled = isAutoRefreshEnabled,
        hasCompletedInitialFetch = hasCompletedInitialFetch,
        hasActiveItems = hasActiveItems,
        baseIntervalSeconds = baseIntervalSeconds,
        rateLimitRemaining = rateLimitRemaining,
        rateLimitResetEpochSec = rateLimitResetEpochSec,
        nowEpochSec = nowEpochSec
    )

    @Test
    fun `policy stops when any required precondition is false`() {
        assertEquals(SmartPollingPolicy.Decision.Stop, SmartPollingPolicy.evaluate(baseInputs(isScreenActive = false)))
        assertEquals(SmartPollingPolicy.Decision.Stop, SmartPollingPolicy.evaluate(baseInputs(isAppForeground = false)))
        assertEquals(SmartPollingPolicy.Decision.Stop, SmartPollingPolicy.evaluate(baseInputs(isAutoRefreshEnabled = false)))
        assertEquals(SmartPollingPolicy.Decision.Stop, SmartPollingPolicy.evaluate(baseInputs(hasCompletedInitialFetch = false)))
        assertEquals(SmartPollingPolicy.Decision.Stop, SmartPollingPolicy.evaluate(baseInputs(hasActiveItems = false)))
    }

    @Test
    fun `policy returns 5s normally and backs off on low critical and exhausted rate limits`() {
        val normal = SmartPollingPolicy.evaluate(baseInputs()) as SmartPollingPolicy.Decision.PollAfterMillis
        assertEquals(5_000L, normal.delayMillis)
        assertEquals("active_runs_normal", normal.reason)

        val low = SmartPollingPolicy.evaluate(baseInputs(rateLimitRemaining = 80)) as SmartPollingPolicy.Decision.PollAfterMillis
        assertEquals(15_000L, low.delayMillis)
        assertEquals("rate_limit_low_backoff", low.reason)

        val critical = SmartPollingPolicy.evaluate(baseInputs(rateLimitRemaining = 15)) as SmartPollingPolicy.Decision.PollAfterMillis
        assertEquals(30_000L, critical.delayMillis)
        assertEquals("rate_limit_critical_backoff", critical.reason)

        val exhausted = SmartPollingPolicy.evaluate(
            baseInputs(rateLimitRemaining = 0, rateLimitResetEpochSec = 9_945L, nowEpochSec = 9_900L)
        ) as SmartPollingPolicy.Decision.PollAfterMillis
        assertEquals(45_000L, exhausted.delayMillis)
        assertEquals("rate_limit_exhausted", exhausted.reason)
    }

    @Test
    fun `navigate away stops polling immediately and return resumes`() = runTest {
        var screenActive = true
        var appForeground = true
        var calls = 0
        val logs = mutableListOf<String>()
        val controller = SmartPollingController("RunsTest", this, onLog = { logs.add(it) })

        val inputs = {
            baseInputs(isScreenActive = screenActive, isAppForeground = appForeground)
        }

        controller.update("repoA", inputs) { calls++ }
        assertTrue(controller.isRunning)

        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, calls)

        // Navigate away during active run -> no further API calls
        screenActive = false
        controller.update("repoA", inputs) { calls++ }
        assertFalse(controller.isRunning)

        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(1, calls)

        // Return to screen -> polling resumes
        screenActive = true
        controller.update("repoA", inputs) { calls++ }
        assertTrue(controller.isRunning)

        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(2, calls)

        controller.stop("test_done")
        assertTrue(logs.any { it.startsWith("START ") })
        assertTrue(logs.any { it.startsWith("CANCEL ") })
    }

    @Test
    fun `backgrounding stops polling and completion stops immediately`() = runTest {
        var appForeground = true
        var hasActiveRuns = true
        var calls = 0
        val controller = SmartPollingController("RunsLifecycle", this, onLog = {})

        val inputs = {
            baseInputs(isAppForeground = appForeground, hasActiveItems = hasActiveRuns)
        }

        controller.update("repoB", inputs) {
            calls++
            if (calls == 2) {
                hasActiveRuns = false
            }
        }

        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, calls)

        // App goes to background -> stops immediately
        appForeground = false
        controller.update("repoB", inputs) { calls++ }
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(1, calls)

        // App returns to foreground -> resumes, second poll completes the run and stops
        appForeground = true
        controller.update("repoB", inputs) {
            calls++
            if (calls == 2) hasActiveRuns = false
        }
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(2, calls)

        // Wait longer -> no further polls because all runs are completed
        advanceTimeBy(25_000L)
        runCurrent()
        assertEquals(2, calls)
        assertFalse(controller.isRunning)
    }

    @Test
    fun `recomposition does not duplicate timers and manual refresh resets timer`() = runTest {
        var calls = 0
        val controller = SmartPollingController("DedupTest", this, onLog = {})
        val inputs = { baseInputs() }

        controller.update("repoC", inputs) { calls++ }
        advanceTimeBy(3_000L)
        runCurrent()

        // Simulate recomposition at t=3s without forceResetTimer -> keeps existing timer (fires at t=5s)
        controller.update("repoC", inputs, forceResetTimer = false) { calls++ }
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(1, calls)

        // Advance 3s into next cycle, then simulate manual pull-to-refresh resetting the timer
        advanceTimeBy(3_000L)
        runCurrent()
        controller.update("repoC", inputs, forceResetTimer = true) { calls++ }

        // Only 2s later: timer was reset, so poll should NOT have fired yet
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(1, calls)

        // Remaining 3s completes the fresh 5s window -> fires once
        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(2, calls)

        controller.stop("test_done")
    }

    @Test
    fun `repository sends If-None-Match ETag and maps 304 to NotModified while updating rate limit`() = runTest {
        val seenIfNoneMatch = mutableListOf<String?>()
        var callCount = 0

        val fakeApi = Proxy.newProxyInstance(
            GitHubApiService::class.java.classLoader,
            arrayOf(GitHubApiService::class.java)
        ) { _, method, args ->
            when (method.name) {
                "listWorkflowRuns" -> {
                    callCount++
                    val headerArg = args[6] as? String
                    seenIfNoneMatch.add(headerArg)
                    if (callCount == 1) {
                        val body = WorkflowRunsResponseDto(
                            totalCount = 1,
                            workflowRuns = listOf(WorkflowRunDto(id = 77L, name = "CI", status = "in_progress"))
                        )
                        val headers = Headers.headersOf(
                            "ETag", "\"etag-runs-1\"",
                            "X-RateLimit-Remaining", "4990",
                            "X-RateLimit-Limit", "5000",
                            "X-RateLimit-Reset", "1799999999"
                        )
                        Response.success(body, headers)
                    } else if (headerArg == "\"etag-runs-1\"") {
                        val raw = okhttp3.Response.Builder()
                            .code(304)
                            .message("Not Modified")
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .request(okhttp3.Request.Builder().url("https://api.github.com/repos/o/r/actions/runs").build())
                            .header("X-RateLimit-Remaining", "4990")
                            .header("X-RateLimit-Limit", "5000")
                            .header("X-RateLimit-Reset", "1799999999")
                            .build()
                        Response.error<WorkflowRunsResponseDto>("".toResponseBody(null), raw)
                    } else {
                        val body = WorkflowRunsResponseDto(totalCount = 0, workflowRuns = emptyList())
                        Response.success(body)
                    }
                }
                "listRunJobs" -> {
                    val headerArg = args[4] as? String
                    seenIfNoneMatch.add(headerArg)
                    if (headerArg == null) {
                        Response.success(
                            JobsResponseDto(totalCount = 0, jobs = emptyList()),
                            Headers.headersOf("ETag", "\"etag-jobs-1\"")
                        )
                    } else {
                        val raw = okhttp3.Response.Builder()
                            .code(304)
                            .message("Not Modified")
                            .protocol(okhttp3.Protocol.HTTP_1_1)
                            .request(okhttp3.Request.Builder().url("https://api.github.com/repos/o/r/actions/runs/77/jobs").build())
                            .build()
                        Response.error<JobsResponseDto>("".toResponseBody(null), raw)
                    }
                }
                else -> throw UnsupportedOperationException("Unexpected call: ${method.name}")
            }
        } as GitHubApiService

        val repo = GitHubRepository(fakeApi, NoOpCacheDao(), SimpleTokenStorage())

        // 1. Initial fetch stores ETag and returns Success
        val first = repo.fetchWorkflowRuns("o", "r", useEtag = false)
        assertTrue(first is ApiResult.Success)
        assertEquals(4990, repo.rateLimit.value.remaining)

        // 2. Poll sends If-None-Match and receives 304 -> NotModified
        val second = repo.fetchWorkflowRuns("o", "r", useEtag = true)
        assertTrue(second is ApiResult.NotModified)
        assertEquals("\"etag-runs-1\"", seenIfNoneMatch[1])

        // 3. Manual refresh omits If-None-Match
        val third = repo.fetchWorkflowRuns("o", "r", useEtag = false)
        assertTrue(third is ApiResult.Success)
        assertNull(seenIfNoneMatch[2])

        // 4. Jobs ETag flow
        val j1 = repo.fetchRunJobs("o", "r", 77L, useEtag = false)
        assertTrue(j1 is ApiResult.Success)
        val j2 = repo.fetchRunJobs("o", "r", 77L, useEtag = true)
        assertTrue(j2 is ApiResult.NotModified)
        assertEquals("\"etag-jobs-1\"", seenIfNoneMatch[4])
    }

    private class SimpleTokenStorage : TokenStorage {
        override val tokenFlow: StateFlow<String?> = MutableStateFlow("ghp_test")
        override fun getToken(): String? = tokenFlow.value
        override fun saveToken(token: String) {}
        override fun clearToken() {}
        override fun getDefaultRepo(): String? = null
        override fun setDefaultRepo(repoFullName: String?) {}
        override fun getRefreshIntervalSeconds(): Int = 5
        override fun setRefreshIntervalSeconds(seconds: Int) {}
        override fun isAutoRefreshEnabled(): Boolean = true
        override fun setAutoRefreshEnabled(enabled: Boolean) {}
        override fun isOfflineCacheEnabled(): Boolean = false
        override fun setOfflineCacheEnabled(enabled: Boolean) {}
    }

    private class NoOpCacheDao : CacheDao {
        override suspend fun getCached(key: String): CachedJsonEntity? = null
        override suspend fun putCached(entity: CachedJsonEntity) {}
        override suspend fun clearAllCache() {}
        override fun observeRecentRepos(): Flow<List<RecentRepoEntity>> = flowOf(emptyList())
        override suspend fun upsertRecentRepo(entity: RecentRepoEntity) {}
        override suspend fun deleteRecentRepo(fullName: String) {}
        override suspend fun clearRecentRepos() {}
    }
}
