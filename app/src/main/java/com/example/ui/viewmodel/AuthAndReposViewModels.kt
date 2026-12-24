package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.api.ContentItemDto
import com.example.data.api.GitHubApiError
import com.example.data.api.RepoDto
import com.example.data.local.RecentRepoEntity
import com.example.data.repository.ApiResult
import com.example.data.repository.GitHubRepository
import com.example.data.repository.RateLimitSnapshot
import com.example.ui.components.LiquidSnackMessage
import com.example.ui.components.SnackTone
import com.example.ui.state.ActiveRepoRef
import com.example.ui.state.AuthUiState
import com.example.ui.state.RepoDetailUiState
import com.example.ui.state.ReposUiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Shared app-level controller holding authentication, active repository,
 * snackbar queue, and rate limit state.
 */
class MainSessionViewModel(
    val repository: GitHubRepository
) : ViewModel() {

    private val _authState = MutableStateFlow(
        AuthUiState(isAuthenticated = !repository.tokenStorage.getToken().isNullOrBlank())
    )
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    private val _activeRepo = MutableStateFlow(
        repository.tokenStorage.getDefaultRepo()?.let { full ->
            GitHubRepository.parseOwnerRepo(full)?.let { (o, n) -> ActiveRepoRef(o, n) }
        }
    )
    val activeRepo: StateFlow<ActiveRepoRef?> = _activeRepo.asStateFlow()

    val recentRepos: StateFlow<List<RecentRepoEntity>> = repository.recentRepos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rateLimit: StateFlow<RateLimitSnapshot> = repository.rateLimit

    private val _snacks = MutableSharedFlow<LiquidSnackMessage>(extraBufferCapacity = 8)
    val snacks = _snacks.asSharedFlow()

    init {
        if (_authState.value.isAuthenticated) {
            refreshUser()
            refreshRateLimit()
        }
    }

    fun showSnack(
        text: String,
        tone: SnackTone = SnackTone.Info,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        _snacks.tryEmit(LiquidSnackMessage(text = text, tone = tone, actionLabel = actionLabel, onAction = onAction))
    }

    fun validateAndSignIn(token: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _authState.update { it.copy(isValidating = true, errorMessage = null) }
            when (val res = repository.validateAndSaveToken(token)) {
                is ApiResult.Success -> {
                    _authState.value = AuthUiState(
                        isAuthenticated = true,
                        user = res.data,
                        isValidating = false,
                        errorMessage = null
                    )
                    refreshRateLimit()
                    showSnack("Signed in as @${res.data.login}", SnackTone.Success)
                    onSuccess()
                }
                is ApiResult.Failure -> {
                    _authState.update {
                        it.copy(isValidating = false, errorMessage = res.error.userMessage)
                    }
                }
                is ApiResult.NotModified -> _authState.update { it.copy(isValidating = false) }
            }
        }
    }

    fun clearAuthError() {
        _authState.update { it.copy(errorMessage = null) }
    }

    fun refreshUser() {
        viewModelScope.launch {
            when (val res = repository.fetchAuthenticatedUser()) {
                is ApiResult.Success -> {
                    _authState.update { it.copy(isAuthenticated = true, user = res.data, errorMessage = null) }
                }
                is ApiResult.Failure -> {
                    if (res.error is GitHubApiError.Unauthorized) {
                        _authState.update { it.copy(errorMessage = res.error.userMessage) }
                        showSnack(res.error.userMessage, SnackTone.Error)
                    }
                }
                is ApiResult.NotModified -> Unit
            }
        }
    }

    fun refreshRateLimit() {
        viewModelScope.launch {
            repository.fetchRateLimit()
        }
    }

    fun selectActiveRepo(repo: ActiveRepoRef) {
        _activeRepo.value = repo
    }

    fun selectActiveRepoFromDto(repo: RepoDto) {
        val owner = repo.owner.login.ifBlank { repo.fullName.substringBefore('/') }
        _activeRepo.value = ActiveRepoRef(owner, repo.name, repo.defaultBranch)
        viewModelScope.launch { repository.recordRecentRepo(repo) }
    }

    fun signOut() {
        repository.tokenStorage.clearToken()
        _authState.value = AuthUiState(isAuthenticated = false)
        _activeRepo.value = null
        showSnack("Token cleared from encrypted storage.", SnackTone.Info)
    }

    fun handleUnauthorizedError(error: GitHubApiError) {
        if (error is GitHubApiError.Unauthorized) {
            showSnack("Token rejected (401). Update your PAT in Settings.", SnackTone.Error)
        } else if (error is GitHubApiError.Forbidden) {
            showSnack(error.missingScopeHint, SnackTone.Warning)
        }
    }
}

class ReposViewModel(
    private val repository: GitHubRepository,
    private val session: MainSessionViewModel
) : ViewModel() {

    private val _state = MutableStateFlow(ReposUiState())
    val state: StateFlow<ReposUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val cached = repository.loadCachedRepos()
            if (cached != null && _state.value.repos.isEmpty()) {
                _state.update {
                    it.copy(
                        repos = cached.data,
                        fromCache = true,
                        lastUpdatedMillis = cached.updatedAtMillis
                    )
                }
            }
            loadRepos(refresh = false)
        }
    }

    fun loadRepos(refresh: Boolean = false) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = !refresh && it.repos.isEmpty(),
                    isRefreshing = refresh,
                    error = null
                )
            }
            when (val res = repository.fetchRepos(page = 1)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            repos = res.data,
                            isLoading = false,
                            isRefreshing = false,
                            hasNextPage = res.hasNextPage,
                            currentPage = 1,
                            fromCache = false,
                            lastUpdatedMillis = res.updatedAtMillis,
                            error = null
                        )
                    }
                    // Pick first repo if none active yet
                    if (session.activeRepo.value == null && res.data.isNotEmpty()) {
                        val first = res.data.first()
                        session.selectActiveRepo(
                            ActiveRepoRef(
                                owner = first.owner.login.ifBlank { first.fullName.substringBefore('/') },
                                name = first.name,
                                defaultBranch = first.defaultBranch
                            )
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

    fun loadMore() {
        val current = _state.value
        if (current.isLoadingMore || !current.hasNextPage) return
        val nextPage = current.currentPage + 1
        viewModelScope.launch {
            _state.update { it.copy(isLoadingMore = true) }
            when (val res = repository.fetchRepos(page = nextPage)) {
                is ApiResult.Success -> {
                    val merged = (current.repos + res.data).distinctBy { it.id }
                    _state.update {
                        it.copy(
                            repos = merged,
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

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setVisibilityFilter(filter: String) {
        _state.update { it.copy(visibilityFilter = filter) }
    }

    fun openManualRepo(input: String, onOpened: (ActiveRepoRef) -> Unit) {
        val parsed = GitHubRepository.parseOwnerRepo(input)
        if (parsed == null) {
            session.showSnack("Enter repository as owner/repo", SnackTone.Warning)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true) }
            when (val res = repository.fetchRepo(parsed.first, parsed.second)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isRefreshing = false) }
                    session.selectActiveRepoFromDto(res.data)
                    onOpened(ActiveRepoRef(res.data.owner.login, res.data.name, res.data.defaultBranch))
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isRefreshing = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun createRepo(
        name: String,
        description: String,
        isPrivate: Boolean,
        autoInit: Boolean,
        onCreated: (RepoDto) -> Unit
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            session.showSnack("Repository name is required.", SnackTone.Warning)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isCreating = true) }
            when (val res = repository.createRepo(cleanName, description, isPrivate, autoInit)) {
                is ApiResult.Success -> {
                    _state.update {
                        it.copy(
                            isCreating = false,
                            repos = listOf(res.data) + it.repos
                        )
                    }
                    session.selectActiveRepoFromDto(res.data)
                    session.showSnack("Created ${res.data.fullName}", SnackTone.Success)
                    onCreated(res.data)
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isCreating = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isCreating = false) }
            }
        }
    }

    fun removeRepoFromList(fullName: String) {
        _state.update { it.copy(repos = it.repos.filterNot { r -> r.fullName == fullName }) }
    }
}

class RepoDetailViewModel(
    private val repository: GitHubRepository,
    private val session: MainSessionViewModel
) : ViewModel() {

    private val _state = MutableStateFlow(RepoDetailUiState())
    val state: StateFlow<RepoDetailUiState> = _state.asStateFlow()

    fun loadRepo(owner: String, repoName: String) {
        viewModelScope.launch {
            _state.value = RepoDetailUiState(isLoadingOverview = true, isLoadingContents = true)
            when (val res = repository.fetchRepo(owner, repoName)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(repo = res.data, isLoadingOverview = false) }
                    session.selectActiveRepoFromDto(res.data)
                    loadContents(owner, repoName, "", res.data.defaultBranch)
                    loadLatestMeta(owner, repoName)
                }
                is ApiResult.Failure -> {
                    _state.update {
                        it.copy(isLoadingOverview = false, isLoadingContents = false, error = res.error)
                    }
                }
                is ApiResult.NotModified -> {
                    _state.update { it.copy(isLoadingOverview = false, isLoadingContents = false) }
                }
            }
        }
    }

    private fun loadLatestMeta(owner: String, repoName: String) {
        viewModelScope.launch {
            when (val commitRes = repository.fetchLatestCommit(owner, repoName)) {
                is ApiResult.Success -> {
                    val c = commitRes.data
                    _state.update {
                        it.copy(
                            latestCommitMessage = c?.commit?.message?.lineSequence()?.firstOrNull(),
                            latestCommitSha = c?.sha?.take(7),
                            latestCommitDate = c?.commit?.author?.date
                        )
                    }
                }
                is ApiResult.Failure, is ApiResult.NotModified -> Unit
            }
            when (val runsRes = repository.fetchWorkflowRuns(owner, repoName, page = 1)) {
                is ApiResult.Success -> {
                    val first = runsRes.data.firstOrNull()
                    _state.update {
                        it.copy(
                            latestRunStatus = first?.status,
                            latestRunConclusion = first?.conclusion
                        )
                    }
                }
                is ApiResult.Failure, is ApiResult.NotModified -> Unit
            }
        }
    }

    fun loadContents(owner: String, repoName: String, path: String, ref: String? = _state.value.repo?.defaultBranch) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingContents = true, currentPath = path.trim('/'), selectedFile = null, error = null) }
            when (val res = repository.listContents(owner, repoName, path, ref)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(contents = res.data, isLoadingContents = false) }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoadingContents = false, error = res.error) }
                }
                is ApiResult.NotModified -> _state.update { it.copy(isLoadingContents = false) }
            }
        }
    }

    fun openFile(owner: String, repoName: String, item: ContentItemDto) {
        val branch = _state.value.repo?.defaultBranch
        viewModelScope.launch {
            _state.update { it.copy(isLoadingFile = true, selectedFile = item, decodedFileText = "") }
            when (val res = repository.getFileContent(owner, repoName, item.path, branch)) {
                is ApiResult.Success -> {
                    val decoded = GitHubRepository.decodeBase64Content(res.data.content)
                    _state.update {
                        it.copy(
                            isLoadingFile = false,
                            selectedFile = res.data,
                            decodedFileText = decoded
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isLoadingFile = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isLoadingFile = false) }
            }
        }
    }

    fun closeFileViewer() {
        _state.update { it.copy(selectedFile = null, decodedFileText = "") }
    }

    fun saveTextFile(
        owner: String,
        repoName: String,
        path: String,
        content: String,
        commitMessage: String,
        existingSha: String?,
        onSaved: () -> Unit = {}
    ) {
        val branch = _state.value.repo?.defaultBranch
        viewModelScope.launch {
            _state.update { it.copy(isMutating = true) }
            when (val res = repository.putTextFile(owner, repoName, path, content, commitMessage, existingSha, branch)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isMutating = false, decodedFileText = content, selectedFile = res.data ?: it.selectedFile) }
                    session.showSnack("Committed $path", SnackTone.Success)
                    loadContents(owner, repoName, _state.value.currentPath, branch)
                    onSaved()
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isMutating = false) }
            }
        }
    }

    fun deleteFile(
        owner: String,
        repoName: String,
        item: ContentItemDto,
        commitMessage: String,
        onDeleted: () -> Unit = {}
    ) {
        val branch = _state.value.repo?.defaultBranch
        viewModelScope.launch {
            _state.update { it.copy(isMutating = true) }
            when (val res = repository.deleteFile(owner, repoName, item.path, item.sha, commitMessage, branch)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isMutating = false, selectedFile = null) }
                    session.showSnack("Deleted ${item.name}", SnackTone.Success)
                    loadContents(owner, repoName, _state.value.currentPath, branch)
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

    fun deleteRepository(owner: String, repoName: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isMutating = true) }
            when (val res = repository.deleteRepo(owner, repoName)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack("Deleted $owner/$repoName", SnackTone.Success)
                    onDeleted()
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(isMutating = false) }
                    session.showSnack(res.error.userMessage, SnackTone.Error)
                    session.handleUnauthorizedError(res.error)
                }
                is ApiResult.NotModified -> _state.update { it.copy(isMutating = false) }
            }
        }
    }
}
