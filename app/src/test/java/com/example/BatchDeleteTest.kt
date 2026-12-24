package com.example

import com.example.data.api.ArtifactDto
import com.example.data.api.GitHubApiService
import com.example.data.local.CacheDao
import com.example.data.local.CachedJsonEntity
import com.example.data.local.RecentRepoEntity
import com.example.data.repository.GitHubRepository
import com.example.data.security.TokenStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.lang.reflect.Proxy

class BatchDeleteTest {

    private class FakeTokenStorage : TokenStorage {
        override val tokenFlow: StateFlow<String?> = MutableStateFlow("ghp_testtoken1234567890")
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

    private class FakeCacheDao : CacheDao {
        override suspend fun getCached(key: String): CachedJsonEntity? = null
        override suspend fun putCached(entity: CachedJsonEntity) {}
        override suspend fun clearAllCache() {}
        override fun observeRecentRepos(): Flow<List<RecentRepoEntity>> = flowOf(emptyList())
        override suspend fun upsertRecentRepo(entity: RecentRepoEntity) {}
        override suspend fun deleteRecentRepo(fullName: String) {}
        override suspend fun clearRecentRepos() {}
    }

    @Test
    fun `batch delete reports per item success and failure`() = runTest {
        val fakeApi = Proxy.newProxyInstance(
            GitHubApiService::class.java.classLoader,
            arrayOf(GitHubApiService::class.java)
        ) { _, method, args ->
            if (method.name == "deleteArtifact") {
                val id = args[2] as Long
                if (id == 2L) {
                    Response.error<Unit>(403, """{"message":"Forbidden"}""".toResponseBody(null))
                } else {
                    Response.success(Unit)
                }
            } else {
                throw UnsupportedOperationException("Unexpected call: ${method.name}")
            }
        } as GitHubApiService

        val repo = GitHubRepository(fakeApi, FakeCacheDao(), FakeTokenStorage())
        val items = listOf(
            ArtifactDto(id = 1L, name = "ok-1"),
            ArtifactDto(id = 2L, name = "fail-2"),
            ArtifactDto(id = 3L, name = "ok-3")
        )
        val callbacks = mutableListOf<Pair<Int, Int>>()
        val results = repo.batchDeleteArtifacts("octo", "repo", items) { done, total, _ ->
            callbacks.add(done to total)
        }

        assertEquals(3, results.size)
        assertTrue(results[0].deleted)
        assertFalse(results[1].deleted)
        assertTrue(results[1].errorMessage.orEmpty().contains("403"))
        assertTrue(results[2].deleted)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), callbacks)
    }
}
