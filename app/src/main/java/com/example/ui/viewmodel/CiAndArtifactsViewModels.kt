package com.example.ui.viewmodel

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.api.ArtifactDto
import com.example.data.api.JobDto
import com.example.data.api.WorkflowDto
import com.example.data.api.WorkflowRunDto
import com.example.data.download.ApkSaver
import com.example.data.download.ArtifactDownloadOutcome
import com.example.data.download.ArtifactDownloader
import com.example.data.download.ExtractedApk
import com.example.data.download.ResumableDownloadMetadata
import com.example.data.polling.SmartPollingController
import com.example.data.polling.SmartPollingPolicy
import com.example.data.repository.ApiResult
import com.example.data.repository.ArtifactExpiryFilter
import com.example.data.repository.GitHubRepository
import com.example.ui.components.SnackTone
import com.example.ui.state.ArtifactsUiState
import com.example.ui.state.BatchDeleteState
import com.example.ui.state.PendingMultipleApks
import com.example.ui.state.PendingSafSave
import com.example.ui.state.RunDetailUiState
import com.example.ui.state.RunsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class RunsViewModel(
    private val repository: GitHubRepository,
    private val session: MainSessionViewModel
) : ViewModel() {

    private val _state = MutableStateFlow(RunsUiState())
    val state: StateFlow<RunsUiState> = _state.asStateFlow()

    private val pollingController = SmartPollingController("Runs", viewModelScope)
    private var loadedRepoKey: String? = null
    private var activeOwner: String? = null
    private var activeRepo: String? = null
    private var isScreenActive: Boolean = false
    private var isAppForeground: Boolean = false

    fun ensureLoaded(owner: String, repo: String) {
        val key = "$owner/$repo"
        activeOwner = owner
        activeRepo = repo
        if (loadedRepoKey == key && _state.value.hasCompletedInitialFetch) {
            syncPolling(owner, repo)
            return
        }
        val switchingRepo = loadedRepoKey != null && loadedRepoKey != key
        loadedRepoKey = key
        if (switchingRepo) {
            pollingController.stop("repo_switched")
            _state.value = RunsUiState()
        }
        viewModelScope.launch {
            val cached = repository.loadCachedRuns(owner, repo)
            if (cached != null && _state.value.runs.isEmpty()) {
                _state.update {
                    it.copy(
                        runs = cached.data,
                        fromCache = true,
                        lastUpdatedMillis = cached.updatedAtMillis,
                        hasCompletedInitialFetch = false
                    )
                }
            }
            loadRuns(owner, repo, refresh = false)
            loadBranchesAndWorkflows(owner, repo)
        }
    }

    fun loadRuns(owner: String, repo: String, refresh: Boolean = true) {
        loadedRepoKey = "$owner/$repo"
        activeOwner = owner
        activeRepo = repo
        val current = _state.value
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = !refresh && it.runs.isEmpty(),
                    isRefreshing = refresh,
                    error = null
                )
            }
            when (
                val res = repository.fetchWorkflowRuns(
                    owner = owner,
                    repo = repo,
                    branch = current.selectedBranch,
                    status = current.selectedStatus,
                    page = 1,
                    useEtag = false
                )
            ) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            runs = res.data,
                            isLoading = false,
                            isRefreshing = false,
                            hasNextPage = res.hasNextPage,
                            currentPage = 1,
                            fromCache = false,
                            lastUpdatedMillis = res.updatedAtMillis,
                            hasCompletedInitialFetch = true,
                            error = null
                        )
                    }
                    syncPolling(owner, repo, forceResetTimer = refresh)
                }
                is ApiResult.NotModified -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            lastUpdatedMillis = res.checkedAtMillis,
                            hasCompletedInitialFetch = true
                        )
                    }
                    syncPolling(owner, repo, forceResetTimer = refresh)
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoading = false, isRefreshing = false, error = res.error) }
                    session.handleUnauthorizedError(res.error)
                    syncPolling(owner, repo)
                }
            }
        }
    }

    fun loadMore(owner: String, repo: String) {
        val current = _state.value
        if (current.isLoadingMore || !current.hasNextPage) return
        val nextPage = current.currentPage + 1
        viewModelScope.launch {
            _state.update { it.copy(isLoadingMore = true) }
            when (
                val res = repository.fetchWorkflowRuns(
                    owner = owner,
                    repo = repo,
                    branch = current.selectedBranch,
                    status = current.selectedStatus,
                    page = nextPage
                )
            ) {
                is ApiResult.Success -> {
                    val merged = (current.runs + res.data).distinctBy { it.id }
                    _state.update {
                        it.copy(
                            runs = merged,
                            isLoadingMore = false,
                            hasNextPage = res.hasNextPage,
                            currentPage = nextPage
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoadingMore = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isLoadingMore = false) }
            }
        }
    }

    fun loadBranchesAndWorkflows(owner: String, repo: String) {
        viewModelScope.launch {
            when (val branches = repository.fetchBranches(owner, repo)) {
                is ApiResult.Success -> _state.update { it.copy(branches = branches.data.map { b -> b.name }) }
                is ApiResult.Failure, is ApiResult.NotModified -> Unit
            }
            when (val wfs = repository.fetchWorkflows(owner, repo)) {
                is ApiResult.Success -> _state.update { it.copy(workflows = wfs.data) }
                is ApiResult.Failure, is ApiResult.NotModified -> Unit
            }
        }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun loadWorkflowSchema(owner: String, repo: String, workflow: WorkflowDto, ref: String?) {
        if (_state.value.workflowSchemas.containsKey(workflow.id)) return
        viewModelScope.launch {
            _state.update { it.copy(loadingSchemaWorkflowId = workflow.id) }
            val schema = repository.fetchWorkflowDispatchSchema(owner, repo, workflow.path, ref)
            _state.update {
                it.copy(
                    workflowSchemas = it.workflowSchemas + (workflow.id to schema),
                    loadingSchemaWorkflowId = if (it.loadingSchemaWorkflowId == workflow.id) null else it.loadingSchemaWorkflowId
                )
            }
        }
    }

    fun setBranchFilter(owner: String, repo: String, branch: String?) {
        _state.update { it.copy(selectedBranch = branch) }
        loadRuns(owner, repo, refresh = true)
    }

    fun setStatusFilter(owner: String, repo: String, status: String?) {
        _state.update { it.copy(selectedStatus = status) }
        loadRuns(owner, repo, refresh = true)
    }

    fun onVisibilityChanged(owner: String, repo: String, screenActive: Boolean, appForeground: Boolean) {
        activeOwner = owner
        activeRepo = repo
        isScreenActive = screenActive
        isAppForeground = appForeground
        syncPolling(owner, repo)
    }

    fun onAutoRefreshPreferenceChanged() {
        val o = activeOwner
        val r = activeRepo
        if (o != null && r != null) {
            syncPolling(o, r, forceResetTimer = true)
        } else {
            stopAutoPolling("preference_changed")
        }
    }

    private fun buildPolicyInputs(): SmartPollingPolicy.Inputs {
        val s = _state.value
        val rl = repository.rateLimit.value
        return SmartPollingPolicy.Inputs(
            isScreenActive = isScreenActive,
            isAppForeground = isAppForeground,
            isAutoRefreshEnabled = repository.tokenStorage.isAutoRefreshEnabled(),
            hasCompletedInitialFetch = s.hasCompletedInitialFetch,
            hasActiveItems = s.hasActiveRuns,
            baseIntervalSeconds = repository.tokenStorage.getRefreshIntervalSeconds(),
            rateLimitRemaining = rl.remaining,
            rateLimitResetEpochSec = rl.resetEpochSeconds
        )
    }

    private fun syncPolling(owner: String, repo: String, forceResetTimer: Boolean = false) {
        val s = _state.value
        val key = "$owner/$repo:${s.selectedBranch.orEmpty()}:${s.selectedStatus.orEmpty()}"
        pollingController.update(
            key = key,
            policyInputs = ::buildPolicyInputs,
            forceResetTimer = forceResetTimer,
            pollAction = { pollRunsOnce(owner, repo) }
        )
        _state.update { it.copy(isAutoPolling = pollingController.isRunning) }
    }

    private suspend fun pollRunsOnce(owner: String, repo: String) {
        val s = _state.value
        when (
            val res = repository.fetchWorkflowRuns(
                owner = owner,
                repo = repo,
                branch = s.selectedBranch,
                status = s.selectedStatus,
                page = 1,
                useEtag = true
            )
        ) {
            is ApiResult.Success -> {
                _state.update {
                    it.copy(
                        runs = res.data,
                        hasNextPage = res.hasNextPage,
                        fromCache = false,
                        lastUpdatedMillis = res.updatedAtMillis,
                        hasCompletedInitialFetch = true
                    )
                }
            }
            is ApiResult.NotModified -> {
                _state.update { it.copy(lastUpdatedMillis = res.checkedAtMillis) }
            }
            is ApiResult.Failure -> {
                session.handleUnauthorizedError(res.error)
            }
        }
        // Re-evaluate immediately so polling stops as soon as all runs finish
        syncPolling(owner, repo)
    }

    fun stopAutoPolling(reason: String = "screen_left") {
        isScreenActive = false
        pollingController.stop(reason)
        _state.update { it.copy(isAutoPolling = false) }
    }

    fun dispatchWorkflow(
        owner: String,
        repo: String,
        workflow: WorkflowDto,
        ref: String,
        inputs: Map<String, String>,
        onDispatched: () -> Unit
    ) {
        viewModelScope.launch {
            _state.update { it.copy(isDispatching = true) }
            when (val res = repository.dispatchWorkflow(owner, repo, workflow.id, ref, inputs)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isDispatching = false) }
                    session.showSnack("Dispatched '${workflow.name}' on $ref", SnackTone.Success)
                    onDispatched()
                    // Immediate refresh & timer reset after dispatch
                    loadRuns(owner, repo, refresh = true)
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isDispatching = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isDispatching = false) }
            }
        }
    }

    override fun onCleared() {
        stopAutoPolling("viewmodel_cleared")
        super.onCleared()
    }
}

class RunDetailViewModel(
    private val repository: GitHubRepository,
    private val session: MainSessionViewModel
) : ViewModel() {

    private val _state = MutableStateFlow(RunDetailUiState())
    val state: StateFlow<RunDetailUiState> = _state.asStateFlow()

    private val pollingController = SmartPollingController("RunDetail", viewModelScope)
    private var logJob: Job? = null
    private var activeOwner: String? = null
    private var activeRepo: String? = null
    private var isScreenActive: Boolean = false
    private var isAppForeground: Boolean = false

    fun openRun(owner: String, repo: String, run: WorkflowRunDto) {
        logJob?.cancel()
        pollingController.stop("open_run")
        activeOwner = owner
        activeRepo = repo
        _state.value = RunDetailUiState(run = run, isLoadingJobs = true)
        refreshJobs(owner, repo, run.id, forceResetTimer = true)
    }

    fun openRunById(owner: String, repo: String, runId: Long, branchHint: String? = null) {
        logJob?.cancel()
        pollingController.stop("open_run_by_id")
        activeOwner = owner
        activeRepo = repo
        val placeholder = WorkflowRunDto(id = runId, name = "Run #$runId", headBranch = branchHint, status = "in_progress")
        _state.value = RunDetailUiState(run = placeholder, isLoadingJobs = true)
        refreshJobs(owner, repo, runId, forceResetTimer = true)
    }

    fun refreshJobs(owner: String, repo: String, runId: Long, forceResetTimer: Boolean = true) {
        viewModelScope.launch {
            when (val res = repository.fetchRunJobs(owner, repo, runId, useEtag = false)) {
                is ApiResult.Success -> {
                    applyJobsUpdate(res.data, res.updatedAtMillis)
                    syncPolling(owner, repo, runId, forceResetTimer = forceResetTimer)
                }
                is ApiResult.NotModified -> {
                    _state.update {
                        it.copy(
                            isLoadingJobs = false,
                            hasCompletedInitialFetch = true,
                            lastUpdatedMillis = res.checkedAtMillis
                        )
                    }
                    syncPolling(owner, repo, runId, forceResetTimer = forceResetTimer)
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoadingJobs = false, error = res.error) }
                    syncPolling(owner, repo, runId)
                }
            }
        }
    }

    private fun applyJobsUpdate(jobs: List<JobDto>, updatedAtMillis: Long) {
        _state.update { current ->
            val currentRun = current.run
            val updatedRun = if (currentRun != null && jobs.isNotEmpty() && jobs.all { it.status == "completed" }) {
                val derivedConclusion = when {
                    jobs.any { it.conclusion == "failure" || it.conclusion == "timed_out" } -> "failure"
                    jobs.any { it.conclusion == "cancelled" } -> "cancelled"
                    jobs.all { it.conclusion == "skipped" } -> "skipped"
                    else -> currentRun.conclusion ?: "success"
                }
                currentRun.copy(status = "completed", conclusion = derivedConclusion)
            } else if (currentRun != null && jobs.any { it.status == "in_progress" }) {
                currentRun.copy(status = "in_progress")
            } else {
                currentRun
            }
            current.copy(
                run = updatedRun,
                jobs = jobs,
                isLoadingJobs = false,
                hasCompletedInitialFetch = true,
                lastUpdatedMillis = updatedAtMillis,
                error = null
            )
        }
    }

    fun onVisibilityChanged(owner: String, repo: String, runId: Long, screenActive: Boolean, appForeground: Boolean) {
        activeOwner = owner
        activeRepo = repo
        isScreenActive = screenActive
        isAppForeground = appForeground
        syncPolling(owner, repo, runId)
    }

    fun onAutoRefreshPreferenceChanged() {
        val o = activeOwner
        val r = activeRepo
        val runId = _state.value.run?.id
        if (o != null && r != null && runId != null) {
            syncPolling(o, r, runId, forceResetTimer = true)
        } else {
            stopAutoPolling("preference_changed")
        }
    }

    private fun buildPolicyInputs(): SmartPollingPolicy.Inputs {
        val s = _state.value
        val rl = repository.rateLimit.value
        return SmartPollingPolicy.Inputs(
            isScreenActive = isScreenActive,
            isAppForeground = isAppForeground,
            isAutoRefreshEnabled = repository.tokenStorage.isAutoRefreshEnabled(),
            hasCompletedInitialFetch = s.hasCompletedInitialFetch,
            hasActiveItems = s.hasActiveItems,
            baseIntervalSeconds = repository.tokenStorage.getRefreshIntervalSeconds(),
            rateLimitRemaining = rl.remaining,
            rateLimitResetEpochSec = rl.resetEpochSeconds
        )
    }

    private fun syncPolling(owner: String, repo: String, runId: Long, forceResetTimer: Boolean = false) {
        pollingController.update(
            key = "$owner/$repo:$runId",
            policyInputs = ::buildPolicyInputs,
            forceResetTimer = forceResetTimer,
            pollAction = { pollJobsOnce(owner, repo, runId) }
        )
        _state.update { it.copy(isAutoPolling = pollingController.isRunning) }
    }

    private suspend fun pollJobsOnce(owner: String, repo: String, runId: Long) {
        when (val res = repository.fetchRunJobs(owner, repo, runId, useEtag = true)) {
            is ApiResult.Success -> applyJobsUpdate(res.data, res.updatedAtMillis)
            is ApiResult.NotModified -> _state.update { it.copy(lastUpdatedMillis = res.checkedAtMillis) }
            is ApiResult.Failure -> session.handleUnauthorizedError(res.error)
        }
        syncPolling(owner, repo, runId)
    }

    fun stopAutoPolling(reason: String = "screen_left") {
        isScreenActive = false
        pollingController.stop(reason)
        _state.update { it.copy(isAutoPolling = false) }
    }

    fun ensureJobLogLoadedForPreview(owner: String, repo: String, jobId: Long) {
        if (_state.value.jobLogCache.containsKey(jobId) || _state.value.loadingStepPreviewJobId == jobId) return
        viewModelScope.launch {
            _state.update { it.copy(loadingStepPreviewJobId = jobId) }
            when (val res = repository.fetchJobLogsPreview(owner, repo, jobId, maxChars = 120_000)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            jobLogCache = it.jobLogCache + (jobId to res.data.text),
                            loadingStepPreviewJobId = if (it.loadingStepPreviewJobId == jobId) null else it.loadingStepPreviewJobId
                        )
                    }
                }
                is ApiResult.Failure, is ApiResult.NotModified -> {
                    _state.update {
                        it.copy(
                            loadingStepPreviewJobId = if (it.loadingStepPreviewJobId == jobId) null else it.loadingStepPreviewJobId
                        )
                    }
                }
            }
        }
    }

    fun loadJobLogs(owner: String, repo: String, job: JobDto) {
        logJob?.cancel()
        val cached = _state.value.jobLogCache[job.id]
        if (cached != null && cached.isNotBlank()) {
            _state.update {
                it.copy(selectedJob = job, isLoadingLogs = false, logText = cached, logSearchQuery = "", logTruncated = false)
            }
            return
        }
        _state.update {
            it.copy(selectedJob = job, isLoadingLogs = true, logText = "", logSearchQuery = "", logTruncated = false)
        }
        logJob = viewModelScope.launch {
            when (val res = repository.fetchJobLogsPreview(owner, repo, job.id)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            isLoadingLogs = false,
                            logText = res.data.text,
                            jobLogCache = it.jobLogCache + (job.id to res.data.text),
                            logTruncated = res.data.isTruncated
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoadingLogs = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isLoadingLogs = false) }
            }
        }
    }

    fun setLogSearchQuery(query: String) {
        _state.update { it.copy(logSearchQuery = query) }
    }

    fun closeLogViewer() {
        logJob?.cancel()
        _state.update { it.copy(selectedJob = null, logText = "", logSearchQuery = "", logTruncated = false) }
    }

    fun rerunFailedJobs(owner: String, repo: String, runId: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _state.update { it.copy(isMutating = true) }
            when (val res = repository.rerunFailedJobs(owner, repo, runId)) {
                is ApiResult.Success -> {
                    _state.update { s ->
                        s.copy(
                            isMutating = false,
                            run = s.run?.copy(status = "queued")
                        )
                    }
                    session.showSnack("Triggered re-run of failed jobs.", SnackTone.Success)
                    refreshJobs(owner, repo, runId, forceResetTimer = true)
                    onDone()
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isMutating = false) }
            }
        }
    }

    fun cancelRun(owner: String, repo: String, runId: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _state.update { it.copy(isMutating = true) }
            when (val res = repository.cancelRun(owner, repo, runId)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack("Cancel requested for run.", SnackTone.Info)
                    refreshJobs(owner, repo, runId, forceResetTimer = true)
                    onDone()
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isMutating = false) }
            }
        }
    }

    fun deleteRun(owner: String, repo: String, runId: Long, onDeleted: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isMutating = true) }
            when (val res = repository.deleteRun(owner, repo, runId)) {
                is ApiResult.Success -> {
                    stopAutoPolling("run_deleted")
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack("Workflow run deleted.", SnackTone.Success)
                    onDeleted()
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isMutating = false) }
            }
        }
    }

    override fun onCleared() {
        logJob?.cancel()
        stopAutoPolling("viewmodel_cleared")
        super.onCleared()
    }
}

class ArtifactsViewModel(
    private val repository: GitHubRepository,
    private val downloader: ArtifactDownloader,
    private val session: MainSessionViewModel
) : ViewModel() {

    private val _state = MutableStateFlow(ArtifactsUiState())
    val state: StateFlow<ArtifactsUiState> = _state.asStateFlow()

    private var downloadJob: Job? = null
    private var loadedRepoKey: String? = null
    var onOpenApkRequested: ((File) -> Unit)? = null

    fun ensureLoaded(owner: String, repo: String) {
        val key = "$owner/$repo"
        if (loadedRepoKey == key && _state.value.artifacts.isNotEmpty()) {
            refreshResumableDownloads(owner, repo)
            return
        }
        loadedRepoKey = key
        viewModelScope.launch {
            val cached = repository.loadCachedArtifacts(owner, repo)
            if (cached != null) {
                _state.update {
                    it.copy(artifacts = cached.data, fromCache = true, lastUpdatedMillis = cached.updatedAtMillis)
                }
            }
            refreshResumableDownloads(owner, repo)
            loadArtifacts(owner, repo, refresh = false)
        }
    }

    fun refreshResumableDownloads(owner: String, repo: String) {
        viewModelScope.launch {
            val resumables = withContext(Dispatchers.IO) {
                downloader.getResumableDownloads().filter { it.owner == owner && it.repo == repo }
            }
            _state.update { it.copy(resumableDownloads = resumables) }
        }
    }

    fun loadArtifacts(owner: String, repo: String, refresh: Boolean = true) {
        loadedRepoKey = "$owner/$repo"
        viewModelScope.launch {
            _state.update {
                it.copy(isLoading = !refresh && it.artifacts.isEmpty(), isRefreshing = refresh, error = null)
            }
            when (val res = repository.fetchArtifacts(owner, repo, page = 1)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            artifacts = res.data,
                            isLoading = false,
                            isRefreshing = false,
                            hasNextPage = res.hasNextPage,
                            currentPage = 1,
                            fromCache = false,
                            lastUpdatedMillis = res.updatedAtMillis,
                            selectedIds = emptySet(),
                            selectionMode = false,
                            error = null
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoading = false, isRefreshing = false, error = res.error) }
                    session.handleUnauthorizedError(res.error)
                }
                is ApiResult.NotModified -> {
                    _state.update { it.copy(isLoading = false, isRefreshing = false, lastUpdatedMillis = res.checkedAtMillis) }
                }
            }
        }
    }

    fun loadMore(owner: String, repo: String) {
        val current = _state.value
        if (current.isLoadingMore || !current.hasNextPage) return
        val nextPage = current.currentPage + 1
        viewModelScope.launch {
            _state.update { it.copy(isLoadingMore = true) }
            when (val res = repository.fetchArtifacts(owner, repo, page = nextPage)) {
                is ApiResult.Success -> {
                    val merged = (current.artifacts + res.data).distinctBy { it.id }
                    _state.update {
                        it.copy(artifacts = merged, isLoadingMore = false, hasNextPage = res.hasNextPage, currentPage = nextPage)
                    }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoadingMore = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isLoadingMore = false) }
            }
        }
    }

    fun setSearchQuery(q: String) = _state.update { it.copy(searchQuery = q) }
    fun setExpiryFilter(f: ArtifactExpiryFilter) = _state.update { it.copy(expiryFilter = f) }
    fun setOlderThanDays(days: Int?) = _state.update { it.copy(olderThanDays = days) }
    fun setInspectArtifact(artifact: ArtifactDto?) = _state.update { it.copy(inspectArtifact = artifact) }

    fun toggleSelect(artifactId: Long) {
        _state.update { s ->
            val next = if (artifactId in s.selectedIds) s.selectedIds - artifactId else s.selectedIds + artifactId
            s.copy(selectedIds = next, selectionMode = next.isNotEmpty())
        }
    }

    fun selectAll(filtered: List<ArtifactDto>) {
        _state.update { s ->
            val allIds = filtered.map { it.id }.toSet()
            val shouldClear = s.selectedIds.size == allIds.size && allIds.isNotEmpty()
            if (shouldClear) s.copy(selectedIds = emptySet(), selectionMode = false)
            else s.copy(selectedIds = allIds, selectionMode = allIds.isNotEmpty())
        }
    }

    fun clearSelection() = _state.update { it.copy(selectedIds = emptySet(), selectionMode = false) }

    fun deleteArtifacts(owner: String, repo: String, targets: List<ArtifactDto>) {
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _state.update {
                it.copy(batchDelete = BatchDeleteState(isRunning = true, done = 0, total = targets.size))
            }
            val results = repository.batchDeleteArtifacts(owner, repo, targets) { done, total, _ ->
                _state.update { it.copy(batchDelete = BatchDeleteState(isRunning = true, done = done, total = total)) }
            }
            val deletedIds = results.filter { it.deleted }.map { it.artifactId }.toSet()
            val failedCount = results.count { !it.deleted }
            _state.update { s ->
                s.copy(
                    artifacts = s.artifacts.filterNot { it.id in deletedIds },
                    selectedIds = emptySet(),
                    selectionMode = false,
                    batchDelete = BatchDeleteState(
                        isRunning = false,
                        done = results.size,
                        total = results.size,
                        results = results
                    )
                )
            }
            val msg = if (failedCount == 0) {
                "Deleted ${deletedIds.size} artifact(s)."
            } else {
                "Deleted ${deletedIds.size}, failed $failedCount artifact(s)."
            }
            session.showSnack(msg, if (failedCount == 0) SnackTone.Success else SnackTone.Warning)
        }
    }

    fun dismissBatchDeleteSummary() = _state.update { it.copy(batchDelete = null) }

    fun requestArtifactDownload(owner: String, repo: String, artifact: ArtifactDto) {
        if (downloadJob?.isActive == true) {
            session.showSnack("Another download is already in progress.", SnackTone.Warning)
            return
        }
        if (downloader.shouldWarnMetered(artifact.sizeInBytes)) {
            _state.update { it.copy(pendingMeteredWarning = artifact) }
            return
        }
        startArtifactDownload(owner, repo, artifact)
    }

    fun confirmMeteredDownload(owner: String, repo: String) {
        val artifact = _state.value.pendingMeteredWarning ?: return
        _state.update { it.copy(pendingMeteredWarning = null) }
        startArtifactDownload(owner, repo, artifact)
    }

    fun dismissMeteredWarning() {
        _state.update { it.copy(pendingMeteredWarning = null) }
    }

    fun resumeSavedDownload(meta: ResumableDownloadMetadata) {
        val stub = _state.value.artifacts.firstOrNull { it.id == meta.artifactId }
            ?: ArtifactDto(id = meta.artifactId, name = meta.artifactName, sizeInBytes = meta.expectedSizeBytes)
        startArtifactDownload(meta.owner, meta.repo, stub)
    }

    fun discardResumable(owner: String, repo: String, artifactId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            downloader.discardResumable(artifactId)
            val remaining = downloader.getResumableDownloads().filter { it.owner == owner && it.repo == repo }
            _state.update { it.copy(resumableDownloads = remaining) }
        }
    }

    fun startArtifactDownload(owner: String, repo: String, artifact: ArtifactDto) {
        if (downloadJob?.isActive == true) {
            session.showSnack("Another download is already in progress.", SnackTone.Warning)
            return
        }
        downloadJob = viewModelScope.launch {
            val outcome = downloader.downloadAndExtract(owner, repo, artifact) { progress ->
                _state.update { it.copy(downloadProgress = progress) }
            }
            handleDownloadOutcome(artifact, outcome)
            refreshResumableDownloads(owner, repo)
        }
    }

    fun chooseApkFromMultiple(apk: ExtractedApk) {
        val pending = _state.value.pendingMultipleApks ?: return
        _state.update { it.copy(pendingMultipleApks = null) }
        viewModelScope.launch {
            val outcome = downloader.finalizeSelectedApk(apk, pending.artifact, pending.stagingDir) { progress ->
                _state.update { it.copy(downloadProgress = progress) }
            }
            handleDownloadOutcome(pending.artifact, outcome)
        }
    }

    fun cancelMultipleApkChooser() {
        val pending = _state.value.pendingMultipleApks ?: return
        downloader.cleanupStaging(pending.stagingDir)
        _state.update { it.copy(pendingMultipleApks = null, downloadProgress = null) }
    }

    fun completeSafSave(destinationUri: Uri?, contentResolver: ContentResolver) {
        val pending = _state.value.pendingSafSave ?: return
        _state.update { it.copy(pendingSafSave = null, downloadProgress = null) }
        viewModelScope.launch {
            try {
                if (destinationUri == null) {
                    session.showSnack("Save cancelled. Temp files removed.", SnackTone.Info)
                    return@launch
                }
                val result = withContext(Dispatchers.IO) {
                    ApkSaver.saveToSafUri(
                        sourceApk = pending.apkFile,
                        destinationUri = destinationUri,
                        contentResolver = contentResolver,
                        displayName = pending.suggestedName
                    )
                }
                result.fold(
                    onSuccess = { saved ->
                        session.showSnack(
                            "Saved ${saved.displayName} (${GitHubRepository.formatBytes(saved.sizeBytes)})",
                            SnackTone.Success
                        )
                    },
                    onFailure = {
                        session.showSnack(it.message ?: "Failed saving APK.", SnackTone.Error)
                    }
                )
            } finally {
                withContext(Dispatchers.IO) {
                    downloader.cleanupStaging(pending.stagingDir)
                }
            }
        }
    }

    fun cancelDownload() {
        downloader.cancelActiveDownload()
        downloadJob?.cancel()
        _state.update { it.copy(downloadProgress = null) }
        session.showSnack("Download cancelled. Temporary files removed.", SnackTone.Info)
    }

    private fun handleDownloadOutcome(artifact: ArtifactDto, outcome: ArtifactDownloadOutcome) {
        when (outcome) {
            is ArtifactDownloadOutcome.SavedToDownloads -> {
                _state.update { it.copy(downloadProgress = null) }
                val sizeLabel = GitHubRepository.formatBytes(outcome.saved.sizeBytes)
                val shareApk = outcome.shareableCacheApk
                session.showSnack(
                    text = "Saved ${outcome.saved.displayName} ($sizeLabel) → ${outcome.saved.locationLabel}",
                    tone = SnackTone.Success,
                    actionLabel = if (shareApk != null) "Open" else null,
                    onAction = if (shareApk != null) {
                        { onOpenApkRequested?.invoke(shareApk) }
                    } else null
                )
            }

            is ArtifactDownloadOutcome.MultipleApksFound -> {
                _state.update {
                    it.copy(
                        downloadProgress = null,
                        pendingMultipleApks = PendingMultipleApks(outcome.apks, artifact, outcome.stagingDirToClean)
                    )
                }
            }

            is ArtifactDownloadOutcome.NeedsSafDestination -> {
                _state.update {
                    it.copy(
                        downloadProgress = null,
                        pendingSafSave = PendingSafSave(
                            apkFile = outcome.apkFile,
                            suggestedName = outcome.suggestedName,
                            sizeBytes = outcome.sizeBytes,
                            stagingDir = outcome.stagingDirToClean
                        )
                    )
                }
            }

            is ArtifactDownloadOutcome.Failed -> {
                _state.update { it.copy(downloadProgress = null) }
                session.showSnack(outcome.message, SnackTone.Error)
            }

            ArtifactDownloadOutcome.Cancelled -> {
                _state.update { it.copy(downloadProgress = null) }
            }
        }
    }
}
