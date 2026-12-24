package com.example.data.repository

import android.util.Base64
import com.example.data.api.ArtifactDto
import com.example.data.api.BranchDto
import com.example.data.api.CommitDto
import com.example.data.api.ContentItemDto
import com.example.data.api.CreateRepoRequest
import com.example.data.api.DeleteContentRequest
import com.example.data.api.DispatchWorkflowRequest
import com.example.data.api.GitHubApiClient
import com.example.data.api.GitHubApiError
import com.example.data.api.GitHubApiService
import com.example.data.api.GitHubErrorMapper
import com.example.data.api.GitHubUserDto
import com.example.data.api.JobDto
import com.example.data.api.PutContentRequest
import com.example.data.api.RateLimitBucketDto
import com.example.data.api.RepoDto
import com.example.data.api.WorkflowDto
import com.example.data.api.WorkflowRunDto
import com.example.data.api.WorkflowYamlParser
import com.example.data.api.ParsedWorkflowDispatch
import com.example.data.local.CacheDao
import com.example.data.local.CachedJsonEntity
import com.example.data.local.RecentRepoEntity
import com.example.data.security.TokenRedactor
import com.example.data.security.TokenStorage
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import retrofit2.Response
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

sealed class ApiResult<out T> {
    data class Success<T>(
        val data: T,
        val hasNextPage: Boolean = false,
        val fromCache: Boolean = false,
        val updatedAtMillis: Long = System.currentTimeMillis()
    ) : ApiResult<T>()

    data class NotModified(val checkedAtMillis: Long = System.currentTimeMillis()) : ApiResult<Nothing>()
    data class Failure(val error: GitHubApiError) : ApiResult<Nothing>()
}

data class BatchDeleteItemResult(
    val artifactId: Long,
    val name: String,
    val deleted: Boolean,
    val errorMessage: String? = null
)

data class RateLimitSnapshot(
    val remaining: Int = 5000,
    val limit: Int = 5000,
    val resetEpochSeconds: Long = 0L,
    val updatedAtMillis: Long = 0L
)

class GitHubRepository(
    private val api: GitHubApiService,
    private val cacheDao: CacheDao,
    val tokenStorage: TokenStorage,
    private val moshi: Moshi = GitHubApiClient.createMoshi(),
    private val downloadClient: OkHttpClient = GitHubApiClient.createRedirectSafeDownloadClient()
) {
    private val _rateLimit = MutableStateFlow(RateLimitSnapshot())
    val rateLimit: StateFlow<RateLimitSnapshot> = _rateLimit.asStateFlow()

    private val etagStore = ConcurrentHashMap<String, String>()

    val recentRepos: Flow<List<RecentRepoEntity>> = cacheDao.observeRecentRepos()

    private val repoListAdapter = moshi.adapter<List<RepoDto>>(
        Types.newParameterizedType(List::class.java, RepoDto::class.java)
    )
    private val runListAdapter = moshi.adapter<List<WorkflowRunDto>>(
        Types.newParameterizedType(List::class.java, WorkflowRunDto::class.java)
    )
    private val artifactListAdapter = moshi.adapter<List<ArtifactDto>>(
        Types.newParameterizedType(List::class.java, ArtifactDto::class.java)
    )

    fun updateRateLimitFromHeaders(remaining: Int, limit: Int, resetEpochSec: Long) {
        _rateLimit.value = RateLimitSnapshot(
            remaining = remaining,
            limit = limit,
            resetEpochSeconds = resetEpochSec,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun validateAndSaveToken(token: String): ApiResult<GitHubUserDto> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            return@withContext ApiResult.Failure(GitHubApiError.ValidationError("Please enter a GitHub Personal Access Token."))
        }
        // Validate candidate PAT via explicit header WITHOUT writing unverified token to EncryptedSharedPreferences
        val result = safeCall { api.getAuthenticatedUser(authHeaderOverride = "Bearer $clean") }
        if (result is ApiResult.Success) {
            tokenStorage.saveToken(clean)
        }
        result
    }

    suspend fun fetchAuthenticatedUser(): ApiResult<GitHubUserDto> = withContext(Dispatchers.IO) {
        safeCall { api.getAuthenticatedUser() }
    }

    suspend fun fetchRateLimit(): ApiResult<RateLimitBucketDto> = withContext(Dispatchers.IO) {
        when (val res = safeCall { api.getRateLimit() }) {
            is ApiResult.Success -> {
                val core = res.data.resources.core
                updateRateLimitFromHeaders(core.remaining, core.limit, core.reset)
                ApiResult.Success(core, updatedAtMillis = System.currentTimeMillis())
            }
            is ApiResult.Failure -> res
            is ApiResult.NotModified -> ApiResult.Failure(GitHubApiError.Unexpected("Unexpected 304 response."))
        }
    }

    suspend fun loadCachedRepos(): ApiResult.Success<List<RepoDto>>? = withContext(Dispatchers.IO) {
        if (!tokenStorage.isOfflineCacheEnabled()) return@withContext null
        val cached = cacheDao.getCached(CACHE_KEY_REPOS) ?: return@withContext null
        val parsed = runCatching { repoListAdapter.fromJson(cached.json) }.getOrNull() ?: return@withContext null
        ApiResult.Success(parsed, fromCache = true, updatedAtMillis = cached.updatedAtMillis)
    }

    suspend fun fetchRepos(page: Int = 1): ApiResult<List<RepoDto>> = withContext(Dispatchers.IO) {
        val result = safeCall { api.listUserRepos(sort = "updated", perPage = 100, page = page) }
        if (result is ApiResult.Success && page == 1 && tokenStorage.isOfflineCacheEnabled()) {
            runCatching {
                cacheDao.putCached(
                    CachedJsonEntity(
                        cacheKey = CACHE_KEY_REPOS,
                        json = repoListAdapter.toJson(result.data),
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
        result
    }

    suspend fun fetchRepo(owner: String, repo: String): ApiResult<RepoDto> = withContext(Dispatchers.IO) {
        val result = safeCall { api.getRepo(owner, repo) }
        if (result is ApiResult.Success) {
            recordRecentRepo(result.data)
        }
        result
    }

    suspend fun recordRecentRepo(repo: RepoDto) = withContext(Dispatchers.IO) {
        cacheDao.upsertRecentRepo(
            RecentRepoEntity(
                fullName = repo.fullName,
                owner = repo.owner.login.ifBlank { repo.fullName.substringBefore('/') },
                name = repo.name,
                defaultBranch = repo.defaultBranch,
                isPrivate = repo.private,
                lastOpenedMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun createRepo(
        name: String,
        description: String?,
        isPrivate: Boolean,
        autoInit: Boolean
    ): ApiResult<RepoDto> = withContext(Dispatchers.IO) {
        safeCall {
            api.createRepo(
                CreateRepoRequest(
                    name = name.trim(),
                    description = description?.trim()?.takeIf { it.isNotEmpty() },
                    private = isPrivate,
                    autoInit = autoInit
                )
            )
        }
    }

    suspend fun deleteRepo(owner: String, repo: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val res = safeCall { api.deleteRepo(owner, repo) }
        if (res is ApiResult.Success) {
            cacheDao.deleteRecentRepo("$owner/$repo")
        }
        res
    }

    suspend fun fetchBranches(owner: String, repo: String): ApiResult<List<BranchDto>> = withContext(Dispatchers.IO) {
        safeCall { api.listBranches(owner, repo) }
    }

    suspend fun fetchLatestCommit(owner: String, repo: String): ApiResult<CommitDto?> = withContext(Dispatchers.IO) {
        when (val res = safeCall { api.listCommits(owner, repo, perPage = 1) }) {
            is ApiResult.Success -> ApiResult.Success(res.data.firstOrNull())
            is ApiResult.Failure -> res
            is ApiResult.NotModified -> res
        }
    }

    suspend fun listContents(owner: String, repo: String, path: String, ref: String?): ApiResult<List<ContentItemDto>> =
        withContext(Dispatchers.IO) {
            val encodedPath = encodeGitHubPath(path)
            val res = if (encodedPath.isEmpty()) {
                safeCall { api.listRootContents(owner, repo, ref) }
            } else {
                safeCall { api.listContents(owner, repo, encodedPath, ref) }
            }
            if (res is ApiResult.Success) {
                ApiResult.Success(
                    res.data.sortedWith(compareBy<ContentItemDto> { it.type != "dir" }.thenBy { it.name.lowercase() })
                )
            } else res
        }

    suspend fun getFileContent(owner: String, repo: String, path: String, ref: String?): ApiResult<ContentItemDto> =
        withContext(Dispatchers.IO) {
            safeCall { api.getFileContent(owner, repo, encodeGitHubPath(path), ref) }
        }

    suspend fun putTextFile(
        owner: String,
        repo: String,
        path: String,
        textContent: String,
        commitMessage: String,
        sha: String? = null,
        branch: String? = null
    ): ApiResult<ContentItemDto?> = withContext(Dispatchers.IO) {
        val request = buildCreateOrUpdateFileRequest(textContent, commitMessage, sha, branch)
        when (val res = safeCall { api.putFileContent(owner, repo, encodeGitHubPath(path), request) }) {
            is ApiResult.Success -> ApiResult.Success(res.data.content)
            is ApiResult.Failure -> res
            is ApiResult.NotModified -> res
        }
    }

    suspend fun deleteFile(
        owner: String,
        repo: String,
        path: String,
        sha: String,
        commitMessage: String,
        branch: String? = null
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val request = buildDeleteFileRequest(commitMessage, sha, branch)
        safeCall { api.deleteFileContent(owner, repo, encodeGitHubPath(path), request) }
    }

    suspend fun loadCachedRuns(owner: String, repo: String): ApiResult.Success<List<WorkflowRunDto>>? =
        withContext(Dispatchers.IO) {
            if (!tokenStorage.isOfflineCacheEnabled()) return@withContext null
            val cached = cacheDao.getCached("runs:$owner/$repo") ?: return@withContext null
            val parsed = runCatching { runListAdapter.fromJson(cached.json) }.getOrNull() ?: return@withContext null
            ApiResult.Success(parsed, fromCache = true, updatedAtMillis = cached.updatedAtMillis)
        }

    suspend fun fetchWorkflowRuns(
        owner: String,
        repo: String,
        branch: String? = null,
        status: String? = null,
        page: Int = 1,
        useEtag: Boolean = false
    ): ApiResult<List<WorkflowRunDto>> = withContext(Dispatchers.IO) {
        val etagKey = "runs:$owner/$repo:${branch.orEmpty()}:${status.orEmpty()}:$page"
        val ifNoneMatch = if (useEtag) etagStore[etagKey] else null
        try {
            val response = api.listWorkflowRuns(
                owner = owner,
                repo = repo,
                branch = branch?.takeIf { it.isNotBlank() },
                status = status?.takeIf { it.isNotBlank() },
                perPage = 30,
                page = page,
                ifNoneMatch = ifNoneMatch
            )
            response.headers()["X-RateLimit-Remaining"]?.toIntOrNull()?.let { rem ->
                val lim = response.headers()["X-RateLimit-Limit"]?.toIntOrNull() ?: _rateLimit.value.limit
                val rst = response.headers()["X-RateLimit-Reset"]?.toLongOrNull() ?: _rateLimit.value.resetEpochSeconds
                updateRateLimitFromHeaders(rem, lim, rst)
            }
            if (response.code() == 304) {
                return@withContext ApiResult.NotModified(System.currentTimeMillis())
            }
            if (!response.isSuccessful) {
                return@withContext ApiResult.Failure(
                    GitHubErrorMapper.mapHttpError(
                        code = response.code(),
                        errorBody = response.errorBody(),
                        rateLimitRemaining = response.headers()["X-RateLimit-Remaining"],
                        rateLimitReset = response.headers()["X-RateLimit-Reset"]
                    )
                )
            }
            response.headers()["ETag"]?.takeIf { it.isNotBlank() }?.let { etagStore[etagKey] = it }
            val runs = response.body()?.workflowRuns.orEmpty()
            val hasNext = GitHubApiClient.hasNextPage(response.headers()["Link"])
            if (page == 1 && branch.isNullOrBlank() && status.isNullOrBlank() && tokenStorage.isOfflineCacheEnabled()) {
                runCatching {
                    cacheDao.putCached(
                        CachedJsonEntity(
                            cacheKey = "runs:$owner/$repo",
                            json = runListAdapter.toJson(runs),
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
            ApiResult.Success(runs, hasNextPage = hasNext, updatedAtMillis = System.currentTimeMillis())
        } catch (t: Throwable) {
            ApiResult.Failure(GitHubErrorMapper.mapThrowable(t))
        }
    }

    suspend fun fetchRunJobs(
        owner: String,
        repo: String,
        runId: Long,
        useEtag: Boolean = false
    ): ApiResult<List<JobDto>> = withContext(Dispatchers.IO) {
        val etagKey = "jobs:$owner/$repo:$runId"
        val ifNoneMatch = if (useEtag) etagStore[etagKey] else null
        try {
            val response = api.listRunJobs(owner, repo, runId, ifNoneMatch = ifNoneMatch)
            response.headers()["X-RateLimit-Remaining"]?.toIntOrNull()?.let { rem ->
                val lim = response.headers()["X-RateLimit-Limit"]?.toIntOrNull() ?: _rateLimit.value.limit
                val rst = response.headers()["X-RateLimit-Reset"]?.toLongOrNull() ?: _rateLimit.value.resetEpochSeconds
                updateRateLimitFromHeaders(rem, lim, rst)
            }
            if (response.code() == 304) {
                return@withContext ApiResult.NotModified(System.currentTimeMillis())
            }
            if (!response.isSuccessful) {
                return@withContext ApiResult.Failure(
                    GitHubErrorMapper.mapHttpError(
                        code = response.code(),
                        errorBody = response.errorBody(),
                        rateLimitRemaining = response.headers()["X-RateLimit-Remaining"],
                        rateLimitReset = response.headers()["X-RateLimit-Reset"]
                    )
                )
            }
            response.headers()["ETag"]?.takeIf { it.isNotBlank() }?.let { etagStore[etagKey] = it }
            ApiResult.Success(response.body()?.jobs.orEmpty(), updatedAtMillis = System.currentTimeMillis())
        } catch (t: Throwable) {
            ApiResult.Failure(GitHubErrorMapper.mapThrowable(t))
        }
    }

    suspend fun rerunFailedJobs(owner: String, repo: String, runId: Long): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            safeCall { api.rerunFailedJobs(owner, repo, runId) }
        }

    suspend fun cancelRun(owner: String, repo: String, runId: Long): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            safeCall { api.cancelRun(owner, repo, runId) }
        }

    suspend fun deleteRun(owner: String, repo: String, runId: Long): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            safeCall { api.deleteRun(owner, repo, runId) }
        }

    suspend fun fetchWorkflows(owner: String, repo: String): ApiResult<List<WorkflowDto>> =
        withContext(Dispatchers.IO) {
            when (val res = safeCall { api.listWorkflows(owner, repo) }) {
                is ApiResult.Success -> ApiResult.Success(res.data.workflows.filter { it.state == "active" })
                is ApiResult.Failure -> res
                is ApiResult.NotModified -> res
            }
        }

    suspend fun fetchWorkflowDispatchSchema(
        owner: String,
        repo: String,
        workflowPath: String,
        ref: String? = null
    ): ParsedWorkflowDispatch = withContext(Dispatchers.IO) {
        if (workflowPath.isBlank()) return@withContext ParsedWorkflowDispatch(false, emptyList())
        when (val res = getFileContent(owner, repo, workflowPath, ref)) {
            is ApiResult.Success -> {
                val yaml = decodeBase64Content(res.data.content)
                WorkflowYamlParser.parseDispatchInputs(yaml)
            }
            is ApiResult.Failure -> ParsedWorkflowDispatch(false, emptyList())
            is ApiResult.NotModified -> ParsedWorkflowDispatch(false, emptyList())
        }
    }

    suspend fun dispatchWorkflow(
        owner: String,
        repo: String,
        workflowId: Long,
        ref: String,
        inputs: Map<String, String>
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val cleaned = inputs.filterValues { it.isNotBlank() }
        safeCall { api.dispatchWorkflow(owner, repo, workflowId, DispatchWorkflowRequest(ref.trim(), cleaned)) }
    }

    suspend fun loadCachedArtifacts(owner: String, repo: String): ApiResult.Success<List<ArtifactDto>>? =
        withContext(Dispatchers.IO) {
            if (!tokenStorage.isOfflineCacheEnabled()) return@withContext null
            val cached = cacheDao.getCached("artifacts:$owner/$repo") ?: return@withContext null
            val parsed = runCatching { artifactListAdapter.fromJson(cached.json) }.getOrNull() ?: return@withContext null
            ApiResult.Success(parsed, fromCache = true, updatedAtMillis = cached.updatedAtMillis)
        }

    suspend fun fetchArtifacts(owner: String, repo: String, page: Int = 1): ApiResult<List<ArtifactDto>> =
        withContext(Dispatchers.IO) {
            when (val res = safeCall { api.listArtifacts(owner, repo, perPage = 100, page = page) }) {
                is ApiResult.Success -> {
                    val items = res.data.artifacts
                    if (page == 1 && tokenStorage.isOfflineCacheEnabled()) {
                        runCatching {
                            cacheDao.putCached(
                                CachedJsonEntity(
                                    cacheKey = "artifacts:$owner/$repo",
                                    json = artifactListAdapter.toJson(items),
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                    ApiResult.Success(items, hasNextPage = res.hasNextPage, updatedAtMillis = System.currentTimeMillis())
                }
                is ApiResult.Failure -> res
                is ApiResult.NotModified -> res
            }
        }

    suspend fun deleteArtifact(owner: String, repo: String, artifactId: Long): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            safeCall { api.deleteArtifact(owner, repo, artifactId) }
        }

    suspend fun batchDeleteArtifacts(
        owner: String,
        repo: String,
        artifacts: List<ArtifactDto>,
        onItemComplete: (done: Int, total: Int, result: BatchDeleteItemResult) -> Unit = { _, _, _ -> }
    ): List<BatchDeleteItemResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<BatchDeleteItemResult>()
        val total = artifacts.size
        artifacts.forEachIndexed { idx, item ->
            val outcome = when (val res = deleteArtifact(owner, repo, item.id)) {
                is ApiResult.Success -> BatchDeleteItemResult(item.id, item.name, deleted = true)
                is ApiResult.Failure -> BatchDeleteItemResult(
                    item.id,
                    item.name,
                    deleted = false,
                    errorMessage = res.error.userMessage
                )
                is ApiResult.NotModified -> BatchDeleteItemResult(
                    item.id,
                    item.name,
                    deleted = false,
                    errorMessage = "Unexpected 304 Not Modified response."
                )
            }
            results.add(outcome)
            onItemComplete(idx + 1, total, outcome)
        }
        results
    }

    suspend fun fetchJobLogsPreview(
        owner: String,
        repo: String,
        jobId: Long,
        maxChars: Int = 180_000
    ): ApiResult<JobLogPayload> = withContext(Dispatchers.IO) {
        try {
            val token = tokenStorage.getToken()?.trim()
                ?: return@withContext ApiResult.Failure(GitHubApiError.Unauthorized())
            val client = downloadClient
            var currentUrl = "https://api.github.com/repos/$owner/$repo/actions/jobs/$jobId/logs"
            var redirects = 0

            while (redirects <= 5) {
                val url = currentUrl.toHttpUrlOrNull()
                    ?: return@withContext ApiResult.Failure(GitHubApiError.Unexpected("Invalid log URL."))
                val reqBuilder = okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", "GitDeck-Android/1.0")
                if (url.host.equals(GitHubApiClient.API_HOST, ignoreCase = true)) {
                    reqBuilder.header("Authorization", "Bearer $token")
                    reqBuilder.header("Accept", "application/vnd.github+json")
                    reqBuilder.header("X-GitHub-Api-Version", "2022-11-28")
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code in listOf(301, 302, 303, 307, 308)) {
                        val loc = resp.header("Location")
                            ?: return@withContext ApiResult.Failure(GitHubApiError.Unexpected("Redirect missing Location."))
                        currentUrl = resp.request.url.resolve(loc)?.toString()
                            ?: return@withContext ApiResult.Failure(GitHubApiError.Unexpected("Invalid redirect URL."))
                        redirects++
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        return@withContext ApiResult.Failure(
                            GitHubErrorMapper.mapHttpError(resp.code, resp.body)
                        )
                    }
                    val body = resp.body ?: return@withContext ApiResult.Success(JobLogPayload("", false, 0L))
                    val totalBytes = body.contentLength().coerceAtLeast(0L)
                    val sb = StringBuilder()
                    var truncated = false
                    body.charStream().buffered().use { reader ->
                        val buf = CharArray(8192)
                        while (true) {
                            val read = reader.read(buf)
                            if (read == -1) break
                            val remaining = maxChars - sb.length
                            if (remaining <= 0) {
                                truncated = true
                                break
                            }
                            if (read > remaining) {
                                sb.append(buf, 0, remaining)
                                truncated = true
                                break
                            } else {
                                sb.append(buf, 0, read)
                            }
                        }
                    }
                    return@withContext ApiResult.Success(
                        JobLogPayload(
                            text = TokenRedactor.redact(sb.toString()),
                            isTruncated = truncated,
                            totalContentBytes = totalBytes
                        )
                    )
                }
            }
            ApiResult.Failure(GitHubApiError.Unexpected("Too many redirects while loading job logs."))
        } catch (t: Throwable) {
            ApiResult.Failure(GitHubErrorMapper.mapThrowable(t))
        }
    }

    suspend fun clearAllCaches() = withContext(Dispatchers.IO) {
        cacheDao.clearAllCache()
    }

    private suspend fun <T> safeCall(block: suspend () -> Response<T>): ApiResult<T> {
        return try {
            val response = block()
            if (response.isSuccessful) {
                val body = response.body()
                val hasNext = GitHubApiClient.hasNextPage(response.headers()["Link"])
                @Suppress("UNCHECKED_CAST")
                ApiResult.Success(
                    data = (body ?: Unit) as T,
                    hasNextPage = hasNext,
                    updatedAtMillis = System.currentTimeMillis()
                )
            } else {
                val err = GitHubErrorMapper.mapHttpError(
                    code = response.code(),
                    errorBody = response.errorBody(),
                    rateLimitRemaining = response.headers()["X-RateLimit-Remaining"],
                    rateLimitReset = response.headers()["X-RateLimit-Reset"]
                )
                ApiResult.Failure(err)
            }
        } catch (t: Throwable) {
            ApiResult.Failure(GitHubErrorMapper.mapThrowable(t))
        }
    }

    companion object {
        private const val CACHE_KEY_REPOS = "user_repos_page_1"

        fun buildCreateOrUpdateFileRequest(
            textContent: String,
            commitMessage: String,
            sha: String? = null,
            branch: String? = null,
            encoder: (ByteArray) -> String = { bytes ->
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
        ): PutContentRequest {
            val encoded = encoder(textContent.toByteArray(StandardCharsets.UTF_8))
            return PutContentRequest(
                message = commitMessage.trim().ifEmpty { if (sha == null) "Create file via GitDeck" else "Update file via GitDeck" },
                content = encoded,
                sha = sha?.takeIf { it.isNotBlank() },
                branch = branch?.takeIf { it.isNotBlank() }
            )
        }

        fun buildDeleteFileRequest(
            commitMessage: String,
            sha: String,
            branch: String? = null
        ): DeleteContentRequest = DeleteContentRequest(
            message = commitMessage.trim().ifEmpty { "Delete file via GitDeck" },
            sha = sha.trim(),
            branch = branch?.takeIf { it.isNotBlank() }
        )

        fun decodeBase64Content(encoded: String?): String {
            if (encoded.isNullOrBlank()) return ""
            val cleaned = encoded.replace("\n", "").replace("\r", "").trim()
            return runCatching {
                val bytes = Base64.decode(cleaned, Base64.DEFAULT)
                String(bytes, StandardCharsets.UTF_8)
            }.getOrDefault("")
        }

        fun parseOwnerRepo(input: String): Pair<String, String>? {
            val cleaned = input.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removeSuffix(".git")
                .trim('/')
            val parts = cleaned.split('/').filter { it.isNotBlank() }
            if (parts.size != 2) return null
            return parts[0] to parts[1]
        }

        fun filterArtifacts(
            artifacts: List<ArtifactDto>,
            query: String,
            expiryFilter: ArtifactExpiryFilter,
            olderThanDays: Int?,
            nowMillis: Long = System.currentTimeMillis()
        ): List<ArtifactDto> {
            val q = query.trim().lowercase()
            return artifacts.filter { artifact ->
                val matchesQuery = q.isEmpty() || artifact.name.lowercase().contains(q)
                val matchesExpiry = when (expiryFilter) {
                    ArtifactExpiryFilter.ALL -> true
                    ArtifactExpiryFilter.ACTIVE -> !artifact.expired
                    ArtifactExpiryFilter.EXPIRED -> artifact.expired
                }
                val matchesAge = if (olderThanDays == null || olderThanDays <= 0) {
                    true
                } else {
                    val createdMs = parseIsoTimestampMillis(artifact.createdAt)
                    createdMs != null && (nowMillis - createdMs) >= olderThanDays * 86_400_000L
                }
                matchesQuery && matchesExpiry && matchesAge
            }
        }

        fun parseIsoTimestampMillis(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
            )
            for (pattern in patterns) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(iso)?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB")
            var value = bytes.toDouble()
            var idx = 0
            while (value >= 1024.0 && idx < units.lastIndex) {
                value /= 1024.0
                idx++
            }
            val fmt = if (idx == 0) DecimalFormat("0") else DecimalFormat("0.#")
            return "${fmt.format(value)} ${units[idx]}"
        }

        fun formatRelativeTime(iso: String?, nowMillis: Long = System.currentTimeMillis()): String {
            val ms = parseIsoTimestampMillis(iso) ?: return "—"
            return formatRelativeTimeMillis(ms, nowMillis)
        }

        fun formatRelativeTimeMillis(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
            if (timestampMillis <= 0L) return "—"
            val diffSec = (nowMillis - timestampMillis) / 1000L
            val absSec = abs(diffSec)
            val suffix = if (diffSec >= 0) "ago" else "left"
            return when {
                absSec < 60 -> "just now"
                absSec < 3600 -> "${absSec / 60}m $suffix"
                absSec < 86400 -> "${absSec / 3600}h $suffix"
                absSec < 2_592_000 -> "${absSec / 86400}d $suffix"
                else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMillis))
            }
        }

        fun formatDuration(
            startIso: String?,
            endIso: String?,
            nowMillis: Long = System.currentTimeMillis()
        ): String {
            val start = parseIsoTimestampMillis(startIso) ?: return "—"
            val end = parseIsoTimestampMillis(endIso) ?: nowMillis
            val sec = ((end - start) / 1000L).coerceAtLeast(0L)
            return when {
                sec < 60 -> "${sec}s"
                sec < 3600 -> "${sec / 60}m ${sec % 60}s"
                else -> "${sec / 3600}h ${(sec % 3600) / 60}m"
            }
        }

        fun formatAbsoluteDate(iso: String?): String {
            val ms = parseIsoTimestampMillis(iso) ?: return "—"
            return SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(ms))
        }

        fun encodeGitHubPath(rawPath: String): String {
            val trimmed = rawPath.trim('/')
            if (trimmed.isEmpty()) return ""
            return trimmed.split('/')
                .filter { it.isNotEmpty() }
                .joinToString("/") { segment ->
                    URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
                }
        }

        /**
         * Extracts a focused log snippet for a single step from a GitHub Actions job log.
         * GitHub logs wrap steps using `##[group]Run <step>` ... `##[endgroup]` or matching step headings.
         */
        fun extractStepLogSlice(fullLog: String, stepName: String, maxLines: Int = 80): String {
            if (fullLog.isBlank() || stepName.isBlank()) return ""
            val lines = fullLog.lineSequence().toList()
            val needle = stepName.trim().lowercase()
            val startIdx = lines.indexOfFirst { line ->
                val lower = line.lowercase()
                lower.contains("##[group]") && lower.contains(needle)
            }.takeIf { it >= 0 } ?: lines.indexOfFirst { it.lowercase().contains(needle) }

            if (startIdx < 0) return ""
            val collected = mutableListOf<String>()
            for (i in startIdx until lines.size) {
                val line = lines[i]
                if (i > startIdx && line.contains("##[group]")) break
                collected.add(line)
                if (collected.size >= maxLines) {
                    collected.add("… (truncated preview — tap Logs for full output)")
                    break
                }
            }
            return collected.joinToString("\n")
        }
    }
}

enum class ArtifactExpiryFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    EXPIRED("Expired")
}

data class JobLogPayload(
    val text: String,
    val isTruncated: Boolean,
    val totalContentBytes: Long
)
