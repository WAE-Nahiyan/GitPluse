package com.example.ui.state

import com.example.data.api.ArtifactDto
import com.example.data.api.ContentItemDto
import com.example.data.api.GitHubApiError
import com.example.data.api.GitHubUserDto
import com.example.data.api.JobDto
import com.example.data.api.ParsedWorkflowDispatch
import com.example.data.api.RepoDto
import com.example.data.api.WorkflowDto
import com.example.data.api.WorkflowRunDto
import com.example.data.download.DownloadProgress
import com.example.data.download.ExtractedApk
import com.example.data.download.ResumableDownloadMetadata
import com.example.data.repository.ArtifactExpiryFilter
import com.example.data.repository.BatchDeleteItemResult
import java.io.File

object Routes {
    const val AUTH = "auth"
    const val REPOS = "repos"
    const val RUNS = "runs"
    const val ARTIFACTS = "artifacts"
    const val SETTINGS = "settings"
    const val REPO_DETAIL = "repo_detail"
    const val RUN_DETAIL = "run_detail"
}

data class ActiveRepoRef(
    val owner: String,
    val name: String,
    val defaultBranch: String = "main"
) {
    val fullName: String get() = "$owner/$name"
}

data class AuthUiState(
    val isAuthenticated: Boolean = false,
    val user: GitHubUserDto? = null,
    val isValidating: Boolean = false,
    val errorMessage: String? = null
)

data class ReposUiState(
    val repos: List<RepoDto> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasNextPage: Boolean = false,
    val currentPage: Int = 1,
    val searchQuery: String = "",
    val visibilityFilter: String = "all", // all, public, private
    val error: GitHubApiError? = null,
    val fromCache: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val isCreating: Boolean = false
)

data class RepoDetailUiState(
    val repo: RepoDto? = null,
    val latestCommitMessage: String? = null,
    val latestCommitSha: String? = null,
    val latestCommitDate: String? = null,
    val latestRunStatus: String? = null,
    val latestRunConclusion: String? = null,
    val currentPath: String = "",
    val contents: List<ContentItemDto> = emptyList(),
    val selectedFile: ContentItemDto? = null,
    val decodedFileText: String = "",
    val isLoadingOverview: Boolean = false,
    val isLoadingContents: Boolean = false,
    val isLoadingFile: Boolean = false,
    val isMutating: Boolean = false,
    val error: GitHubApiError? = null
)

data class RunsUiState(
    val runs: List<WorkflowRunDto> = emptyList(),
    val branches: List<String> = emptyList(),
    val workflows: List<WorkflowDto> = emptyList(),
    val workflowSchemas: Map<Long, ParsedWorkflowDispatch> = emptyMap(),
    val loadingSchemaWorkflowId: Long? = null,
    val searchQuery: String = "",
    val selectedBranch: String? = null,
    val selectedStatus: String? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasNextPage: Boolean = false,
    val currentPage: Int = 1,
    val fromCache: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val hasCompletedInitialFetch: Boolean = false,
    val error: GitHubApiError? = null,
    val isDispatching: Boolean = false,
    val isAutoPolling: Boolean = false
) {
    val hasActiveRuns: Boolean
        get() = runs.any { it.status == "queued" || it.status == "in_progress" || it.status == "waiting" }
}

data class RunDetailUiState(
    val run: WorkflowRunDto? = null,
    val jobs: List<JobDto> = emptyList(),
    val isLoadingJobs: Boolean = false,
    val isMutating: Boolean = false,
    val isAutoPolling: Boolean = false,
    val hasCompletedInitialFetch: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val selectedJob: JobDto? = null,
    val jobLogCache: Map<Long, String> = emptyMap(),
    val loadingStepPreviewJobId: Long? = null,
    val logText: String = "",
    val logSearchQuery: String = "",
    val logTruncated: Boolean = false,
    val isLoadingLogs: Boolean = false,
    val error: GitHubApiError? = null
) {
    val hasActiveItems: Boolean
        get() = run?.status in ACTIVE_CI_STATUSES || jobs.any { it.status in ACTIVE_CI_STATUSES }

    companion object {
        val ACTIVE_CI_STATUSES = setOf("queued", "in_progress", "waiting")
    }
}

data class PendingMultipleApks(
    val apks: List<ExtractedApk>,
    val artifact: ArtifactDto,
    val stagingDir: File
)

data class PendingSafSave(
    val apkFile: File,
    val suggestedName: String,
    val sizeBytes: Long,
    val stagingDir: File
)

data class BatchDeleteState(
    val isRunning: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val results: List<BatchDeleteItemResult> = emptyList()
)

data class ArtifactsUiState(
    val artifacts: List<ArtifactDto> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasNextPage: Boolean = false,
    val currentPage: Int = 1,
    val searchQuery: String = "",
    val expiryFilter: ArtifactExpiryFilter = ArtifactExpiryFilter.ALL,
    val olderThanDays: Int? = null,
    val selectedIds: Set<Long> = emptySet(),
    val selectionMode: Boolean = false,
    val fromCache: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val error: GitHubApiError? = null,
    val downloadProgress: DownloadProgress? = null,
    val resumableDownloads: List<ResumableDownloadMetadata> = emptyList(),
    val pendingMeteredWarning: ArtifactDto? = null,
    val pendingMultipleApks: PendingMultipleApks? = null,
    val pendingSafSave: PendingSafSave? = null,
    val batchDelete: BatchDeleteState? = null,
    val inspectArtifact: ArtifactDto? = null
)
