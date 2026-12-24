package com.example.data.api

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GitHubUserDto(
    val id: Long = 0,
    val login: String = "",
    val name: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "public_repos") val publicRepos: Int = 0,
    @Json(name = "total_private_repos") val totalPrivateRepos: Int? = null,
    val email: String? = null
)

@JsonClass(generateAdapter = true)
data class RepoOwnerDto(
    val login: String = "",
    @Json(name = "avatar_url") val avatarUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class RepoDto(
    val id: Long = 0,
    val name: String = "",
    @Json(name = "full_name") val fullName: String = "",
    val owner: RepoOwnerDto = RepoOwnerDto(),
    val private: Boolean = false,
    val description: String? = null,
    @Json(name = "default_branch") val defaultBranch: String = "main",
    val language: String? = null,
    @Json(name = "stargazers_count") val stargazersCount: Int = 0,
    @Json(name = "forks_count") val forksCount: Int = 0,
    @Json(name = "open_issues_count") val openIssuesCount: Int = 0,
    @Json(name = "updated_at") val updatedAt: String? = null,
    @Json(name = "pushed_at") val pushedAt: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    val size: Long = 0,
    val archived: Boolean = false,
    val fork: Boolean = false
)

@JsonClass(generateAdapter = true)
data class CommitDetailDto(
    val message: String = "",
    val author: CommitAuthorDto? = null
)

@JsonClass(generateAdapter = true)
data class CommitAuthorDto(
    val name: String = "",
    val date: String? = null
)

@JsonClass(generateAdapter = true)
data class CommitDto(
    val sha: String = "",
    val commit: CommitDetailDto = CommitDetailDto()
)

@JsonClass(generateAdapter = true)
data class ContentItemDto(
    val name: String = "",
    val path: String = "",
    val sha: String = "",
    val size: Long = 0,
    val type: String = "file", // "file" or "dir" or "symlink"
    val content: String? = null,
    val encoding: String? = null,
    @Json(name = "download_url") val downloadUrl: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class WorkflowRunsResponseDto(
    @Json(name = "total_count") val totalCount: Int = 0,
    @Json(name = "workflow_runs") val workflowRuns: List<WorkflowRunDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class WorkflowRunActorDto(
    val login: String = "",
    @Json(name = "avatar_url") val avatarUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class WorkflowRunDto(
    val id: Long = 0,
    val name: String? = null,
    @Json(name = "display_title") val displayTitle: String? = null,
    @Json(name = "head_branch") val headBranch: String? = null,
    @Json(name = "head_sha") val headSha: String? = null,
    @Json(name = "run_number") val runNumber: Int = 0,
    @Json(name = "run_attempt") val runAttempt: Int = 1,
    val event: String = "",
    val status: String = "", // queued, in_progress, completed, waiting
    val conclusion: String? = null, // success, failure, cancelled, skipped, timed_out
    @Json(name = "workflow_id") val workflowId: Long = 0,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null,
    @Json(name = "run_started_at") val runStartedAt: String? = null,
    val actor: WorkflowRunActorDto? = null,
    @Json(name = "html_url") val htmlUrl: String = ""
)

@JsonClass(generateAdapter = true)
data class JobsResponseDto(
    @Json(name = "total_count") val totalCount: Int = 0,
    val jobs: List<JobDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class JobDto(
    val id: Long = 0,
    @Json(name = "run_id") val runId: Long = 0,
    val name: String = "",
    val status: String = "",
    val conclusion: String? = null,
    @Json(name = "started_at") val startedAt: String? = null,
    @Json(name = "completed_at") val completedAt: String? = null,
    val steps: List<JobStepDto> = emptyList(),
    @Json(name = "html_url") val htmlUrl: String = ""
)

@JsonClass(generateAdapter = true)
data class JobStepDto(
    val name: String = "",
    val status: String = "",
    val conclusion: String? = null,
    val number: Int = 0,
    @Json(name = "started_at") val startedAt: String? = null,
    @Json(name = "completed_at") val completedAt: String? = null
)

@JsonClass(generateAdapter = true)
data class ArtifactsResponseDto(
    @Json(name = "total_count") val totalCount: Int = 0,
    val artifacts: List<ArtifactDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ArtifactWorkflowRunRefDto(
    val id: Long = 0,
    @Json(name = "head_branch") val headBranch: String? = null,
    @Json(name = "head_sha") val headSha: String? = null
)

@JsonClass(generateAdapter = true)
data class ArtifactDto(
    val id: Long = 0,
    val name: String = "",
    @Json(name = "size_in_bytes") val sizeInBytes: Long = 0,
    val expired: Boolean = false,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "archive_download_url") val archiveDownloadUrl: String = "",
    @Json(name = "workflow_run") val workflowRun: ArtifactWorkflowRunRefDto? = null
)

@JsonClass(generateAdapter = true)
data class WorkflowsResponseDto(
    @Json(name = "total_count") val totalCount: Int = 0,
    val workflows: List<WorkflowDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class WorkflowDto(
    val id: Long = 0,
    val name: String = "",
    val path: String = "",
    val state: String = ""
)

@JsonClass(generateAdapter = true)
data class RateLimitResponseDto(
    val resources: RateLimitResourcesDto = RateLimitResourcesDto()
)

@JsonClass(generateAdapter = true)
data class RateLimitResourcesDto(
    val core: RateLimitBucketDto = RateLimitBucketDto(),
    val search: RateLimitBucketDto? = null
)

@JsonClass(generateAdapter = true)
data class RateLimitBucketDto(
    val limit: Int = 5000,
    val remaining: Int = 5000,
    val reset: Long = 0,
    val used: Int = 0
)

@JsonClass(generateAdapter = true)
data class BranchDto(
    val name: String = ""
)

// Request DTOs
@JsonClass(generateAdapter = true)
data class CreateRepoRequest(
    val name: String,
    val description: String? = null,
    val private: Boolean = false,
    @Json(name = "auto_init") val autoInit: Boolean = true
)

@JsonClass(generateAdapter = true)
data class PutContentRequest(
    val message: String,
    val content: String, // Base64 encoded
    val sha: String? = null,
    val branch: String? = null
)

@JsonClass(generateAdapter = true)
data class DeleteContentRequest(
    val message: String,
    val sha: String,
    val branch: String? = null
)

@JsonClass(generateAdapter = true)
data class DispatchWorkflowRequest(
    val ref: String,
    val inputs: Map<String, String> = emptyMap()
)

@JsonClass(generateAdapter = true)
data class ContentMutationResponseDto(
    val content: ContentItemDto? = null
)

@JsonClass(generateAdapter = true)
data class GitHubErrorBodyDto(
    val message: String? = null,
    @Json(name = "documentation_url") val documentationUrl: String? = null
)
