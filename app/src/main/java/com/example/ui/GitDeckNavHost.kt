package com.example.ui

import android.content.Intent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppContainer
import com.example.R
import com.example.data.download.APK_MIME_TYPE
import com.example.data.security.TokenRedactor
import com.example.ui.components.AmbientBackdrop
import com.example.ui.components.BottomNavItem
import com.example.ui.components.LiquidBottomNavBar
import com.example.ui.components.LiquidSnackMessage
import com.example.ui.components.LiquidSnackbarBanner
import com.example.ui.components.SnackTone
import com.example.ui.screens.ArtifactsScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.RepoDetailScreen
import com.example.ui.screens.ReposScreen
import com.example.ui.screens.RunDetailScreen
import com.example.ui.screens.RunsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.state.ActiveRepoRef
import com.example.ui.state.Routes
import com.example.ui.viewmodel.ArtifactsViewModel
import com.example.ui.viewmodel.MainSessionViewModel
import com.example.ui.viewmodel.RepoDetailViewModel
import com.example.ui.viewmodel.ReposViewModel
import com.example.ui.viewmodel.RunDetailViewModel
import com.example.ui.viewmodel.RunsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun GitDeckRoot(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val sessionVm: MainSessionViewModel = viewModel(
        factory = viewModelFactory {
            initializer { MainSessionViewModel(container.repository) }
        }
    )

    val authState by sessionVm.authState.collectAsStateWithLifecycle()
    val activeRepo by sessionVm.activeRepo.collectAsStateWithLifecycle()
    val recentRepos by sessionVm.recentRepos.collectAsStateWithLifecycle()
    val rateLimit by sessionVm.rateLimit.collectAsStateWithLifecycle()

    var currentSnack by remember { mutableStateOf<LiquidSnackMessage?>(null) }

    LaunchedEffect(sessionVm) {
        sessionVm.snacks.collect { msg ->
            currentSnack = msg
            delay(4200L)
            if (currentSnack?.id == msg.id) {
                currentSnack = null
            }
        }
    }

    if (!authState.isAuthenticated) {
        Box(modifier = Modifier.fillMaxSize()) {
            AuthScreen(
                authState = authState,
                onSignIn = { token -> sessionVm.validateAndSignIn(token) }
            )
            LiquidSnackbarBanner(
                message = currentSnack,
                onDismiss = { currentSnack = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
            )
        }
        return
    }

    val reposVm: ReposViewModel = viewModel(
        factory = viewModelFactory { initializer { ReposViewModel(container.repository, sessionVm) } }
    )
    val repoDetailVm: RepoDetailViewModel = viewModel(
        factory = viewModelFactory { initializer { RepoDetailViewModel(container.repository, sessionVm) } }
    )
    val runsVm: RunsViewModel = viewModel(
        factory = viewModelFactory { initializer { RunsViewModel(container.repository, sessionVm) } }
    )
    val runDetailVm: RunDetailViewModel = viewModel(
        factory = viewModelFactory { initializer { RunDetailViewModel(container.repository, sessionVm) } }
    )
    val artifactsVm: ArtifactsViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ArtifactsViewModel(container.repository, container.artifactDownloader, sessionVm) }
        }
    )

    DisposableEffect(artifactsVm, context) {
        artifactsVm.onOpenApkRequested = { file ->
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val openIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, APK_MIME_TYPE)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(openIntent)
            }.onFailure {
                sessionVm.showSnack("APK saved in Downloads. Open with your Files app to install.", SnackTone.Info)
            }
        }
        onDispose { artifactsVm.onOpenApkRequested = null }
    }

    val reposState by reposVm.state.collectAsStateWithLifecycle()
    val repoDetailState by repoDetailVm.state.collectAsStateWithLifecycle()
    val runsState by runsVm.state.collectAsStateWithLifecycle()
    val runDetailState by runDetailVm.state.collectAsStateWithLifecycle()
    val artifactsState by artifactsVm.state.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(Routes.REPOS) }
    var subRoute by rememberSaveable { mutableStateOf<String?>(null) }

    val navItems = listOf(
        BottomNavItem(Routes.REPOS, stringResource(R.string.nav_repos), Icons.Filled.Folder, Icons.Outlined.Folder),
        BottomNavItem(Routes.RUNS, stringResource(R.string.nav_runs), Icons.Filled.PlayArrow, Icons.Outlined.PlayArrow),
        BottomNavItem(Routes.ARTIFACTS, stringResource(R.string.nav_artifacts), Icons.Filled.Archive, Icons.Outlined.Archive),
        BottomNavItem(Routes.SETTINGS, stringResource(R.string.nav_settings), Icons.Filled.Settings, Icons.Outlined.Settings)
    )

    var refreshIntervalState by remember { mutableStateOf(container.tokenStorage.getRefreshIntervalSeconds()) }
    var autoRefreshEnabledState by remember { mutableStateOf(container.tokenStorage.isAutoRefreshEnabled()) }
    var offlineCacheState by remember { mutableStateOf(container.tokenStorage.isOfflineCacheEnabled()) }
    var defaultRepoState by remember { mutableStateOf(container.tokenStorage.getDefaultRepo().orEmpty()) }

    val activeScreenKey = subRoute ?: currentTab

    AmbientBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Crossfade(
                targetState = activeScreenKey,
                animationSpec = tween(220),
                label = "screen_crossfade",
                modifier = Modifier.fillMaxSize()
            ) { screen ->
                when (screen) {
                    Routes.REPOS -> ReposScreen(
                        state = reposState,
                        recentRepos = recentRepos,
                        activeRepo = activeRepo,
                        userLogin = authState.user?.login,
                        onRefresh = { reposVm.loadRepos(refresh = true) },
                        onLoadMore = { reposVm.loadMore() },
                        onSearchChange = reposVm::setSearchQuery,
                        onVisibilityFilterChange = reposVm::setVisibilityFilter,
                        onOpenRepo = { owner, name, branch ->
                            sessionVm.selectActiveRepo(ActiveRepoRef(owner, name, branch))
                            repoDetailVm.loadRepo(owner, name)
                            subRoute = Routes.REPO_DETAIL
                        },
                        onOpenManualRepo = { input ->
                            reposVm.openManualRepo(input) { ref ->
                                repoDetailVm.loadRepo(ref.owner, ref.name)
                                subRoute = Routes.REPO_DETAIL
                            }
                        },
                        onCreateRepo = { name, desc, isPriv, autoInit, onDone ->
                            reposVm.createRepo(name, desc, isPriv, autoInit) { created ->
                                onDone()
                                repoDetailVm.loadRepo(created.owner.login, created.name)
                                subRoute = Routes.REPO_DETAIL
                            }
                        }
                    )

                    Routes.REPO_DETAIL -> {
                        val ref = activeRepo
                        if (ref != null) {
                            RepoDetailScreen(
                                owner = ref.owner,
                                repoName = ref.name,
                                state = repoDetailState,
                                onBack = { subRoute = null },
                                onNavigatePath = { path -> repoDetailVm.loadContents(ref.owner, ref.name, path) },
                                onOpenFile = { item -> repoDetailVm.openFile(ref.owner, ref.name, item) },
                                onCloseFile = repoDetailVm::closeFileViewer,
                                onSaveFile = { path, content, msg, sha, onDone ->
                                    repoDetailVm.saveTextFile(ref.owner, ref.name, path, content, msg, sha, onDone)
                                },
                                onDeleteFile = { item, msg, onDone ->
                                    repoDetailVm.deleteFile(ref.owner, ref.name, item, msg, onDone)
                                },
                                onDeleteRepo = {
                                    repoDetailVm.deleteRepository(ref.owner, ref.name) {
                                        reposVm.removeRepoFromList(ref.fullName)
                                        subRoute = null
                                    }
                                },
                                onJumpToRuns = {
                                    subRoute = null
                                    currentTab = Routes.RUNS
                                    runsVm.loadRuns(ref.owner, ref.name, refresh = true)
                                },
                                onJumpToArtifacts = {
                                    subRoute = null
                                    currentTab = Routes.ARTIFACTS
                                    artifactsVm.loadArtifacts(ref.owner, ref.name, refresh = true)
                                }
                            )
                        } else {
                            subRoute = null
                        }
                    }

                    Routes.RUNS -> RunsScreen(
                        activeRepo = activeRepo,
                        state = runsState,
                        onEnsureLoaded = runsVm::ensureLoaded,
                        onRefresh = { o, r -> runsVm.loadRuns(o, r, refresh = true) },
                        onLoadMore = runsVm::loadMore,
                        onSearchChange = runsVm::setSearchQuery,
                        onSelectBranch = runsVm::setBranchFilter,
                        onSelectStatus = runsVm::setStatusFilter,
                        onVisibilityChanged = runsVm::onVisibilityChanged,
                        onStopPolling = { runsVm.stopAutoPolling("runs_screen_disposed") },
                        autoRefreshEnabled = autoRefreshEnabledState,
                        rateLimit = rateLimit,
                        onOpenRun = { run ->
                            val ref = activeRepo ?: return@RunsScreen
                            runDetailVm.openRun(ref.owner, ref.name, run)
                            subRoute = Routes.RUN_DETAIL
                        },
                        onLoadWorkflowSchema = runsVm::loadWorkflowSchema,
                        onDispatchWorkflow = { wf, refBranch, inputs, onDone ->
                            val ref = activeRepo ?: return@RunsScreen
                            runsVm.dispatchWorkflow(ref.owner, ref.name, wf, refBranch, inputs, onDone)
                        },
                        onPickRepoPrompt = {
                            subRoute = null
                            currentTab = Routes.REPOS
                        }
                    )

                    Routes.RUN_DETAIL -> {
                        val ref = activeRepo
                        if (ref != null) {
                            RunDetailScreen(
                                owner = ref.owner,
                                repo = ref.name,
                                state = runDetailState,
                                onBack = { subRoute = null },
                                onOpenLogs = { job -> runDetailVm.loadJobLogs(ref.owner, ref.name, job) },
                                onLoadStepPreview = { jobId ->
                                    runDetailVm.ensureJobLogLoadedForPreview(ref.owner, ref.name, jobId)
                                },
                                onLogSearchChange = runDetailVm::setLogSearchQuery,
                                onCloseLogs = runDetailVm::closeLogViewer,
                                onRerunFailed = {
                                    val runId = runDetailState.run?.id ?: return@RunDetailScreen
                                    runDetailVm.rerunFailedJobs(ref.owner, ref.name, runId) {
                                        runsVm.loadRuns(ref.owner, ref.name, refresh = true)
                                    }
                                },
                                onCancelRun = {
                                    val runId = runDetailState.run?.id ?: return@RunDetailScreen
                                    runDetailVm.cancelRun(ref.owner, ref.name, runId) {
                                        runsVm.loadRuns(ref.owner, ref.name, refresh = true)
                                    }
                                },
                                onDeleteRun = {
                                    val runId = runDetailState.run?.id ?: return@RunDetailScreen
                                    runDetailVm.deleteRun(ref.owner, ref.name, runId) {
                                        runsVm.loadRuns(ref.owner, ref.name, refresh = true)
                                        subRoute = null
                                    }
                                },
                                onVisibilityChanged = { runId, active, fg ->
                                    runDetailVm.onVisibilityChanged(ref.owner, ref.name, runId, active, fg)
                                },
                                onStopPolling = { runDetailVm.stopAutoPolling("run_detail_disposed") },
                                autoRefreshEnabled = autoRefreshEnabledState,
                                rateLimit = rateLimit,
                                onNotify = { text, ok ->
                                    sessionVm.showSnack(text, if (ok) SnackTone.Success else SnackTone.Error)
                                }
                            )
                        } else {
                            subRoute = null
                        }
                    }

                    Routes.ARTIFACTS -> ArtifactsScreen(
                        activeRepo = activeRepo,
                        state = artifactsState,
                        onEnsureLoaded = artifactsVm::ensureLoaded,
                        onRefresh = { o, r -> artifactsVm.loadArtifacts(o, r, refresh = true) },
                        onLoadMore = artifactsVm::loadMore,
                        onSearchChange = artifactsVm::setSearchQuery,
                        onExpiryFilterChange = artifactsVm::setExpiryFilter,
                        onOlderThanChange = artifactsVm::setOlderThanDays,
                        onToggleSelect = artifactsVm::toggleSelect,
                        onSelectAll = artifactsVm::selectAll,
                        onClearSelection = artifactsVm::clearSelection,
                        onDeleteArtifacts = artifactsVm::deleteArtifacts,
                        onDismissBatchSummary = artifactsVm::dismissBatchDeleteSummary,
                        onDownloadArtifact = artifactsVm::requestArtifactDownload,
                        onConfirmMeteredDownload = artifactsVm::confirmMeteredDownload,
                        onDismissMeteredWarning = artifactsVm::dismissMeteredWarning,
                        onResumeDownload = artifactsVm::resumeSavedDownload,
                        onDiscardResumable = artifactsVm::discardResumable,
                        onCancelDownload = artifactsVm::cancelDownload,
                        onChooseApk = artifactsVm::chooseApkFromMultiple,
                        onCancelApkChooser = artifactsVm::cancelMultipleApkChooser,
                        onCompleteSafSave = artifactsVm::completeSafSave,
                        onInspectArtifact = artifactsVm::setInspectArtifact,
                        onOpenRunById = { runId, branchHint ->
                            val ref = activeRepo ?: return@ArtifactsScreen
                            runDetailVm.openRunById(ref.owner, ref.name, runId, branchHint)
                            subRoute = Routes.RUN_DETAIL
                        },
                        onPickRepoPrompt = {
                            subRoute = null
                            currentTab = Routes.REPOS
                        }
                    )

                    Routes.SETTINGS -> SettingsScreen(
                        authState = authState,
                        maskedToken = TokenRedactor.maskToken(container.tokenStorage.getToken()),
                        defaultRepo = defaultRepoState,
                        refreshIntervalSec = refreshIntervalState,
                        autoRefreshEnabled = autoRefreshEnabledState,
                        offlineCacheEnabled = offlineCacheState,
                        rateLimit = rateLimit,
                        onReplaceToken = { newPat, onDone ->
                            sessionVm.validateAndSignIn(newPat) { onDone() }
                        },
                        onClearAuthError = sessionVm::clearAuthError,
                        onSignOut = {
                            sessionVm.signOut()
                            subRoute = null
                            currentTab = Routes.REPOS
                        },
                        onSaveDefaultRepo = { value ->
                            container.tokenStorage.setDefaultRepo(value)
                            defaultRepoState = container.tokenStorage.getDefaultRepo().orEmpty()
                            sessionVm.showSnack(
                                if (defaultRepoState.isNotEmpty()) "Default repo saved: $defaultRepoState"
                                else "Default repo cleared",
                                SnackTone.Success
                            )
                        },
                        onChangeRefreshInterval = { sec ->
                            container.tokenStorage.setRefreshIntervalSeconds(sec)
                            refreshIntervalState = sec
                            runsVm.onAutoRefreshPreferenceChanged()
                            runDetailVm.onAutoRefreshPreferenceChanged()
                            sessionVm.showSnack("Polling interval set to ${sec}s", SnackTone.Info)
                        },
                        onToggleAutoRefresh = { enabled ->
                            container.tokenStorage.setAutoRefreshEnabled(enabled)
                            autoRefreshEnabledState = enabled
                            runsVm.onAutoRefreshPreferenceChanged()
                            runDetailVm.onAutoRefreshPreferenceChanged()
                            sessionVm.showSnack(
                                if (enabled) "On-demand auto-refresh enabled" else "Auto-refresh disabled",
                                SnackTone.Info
                            )
                        },
                        onToggleOfflineCache = { enabled ->
                            container.tokenStorage.setOfflineCacheEnabled(enabled)
                            offlineCacheState = enabled
                        },
                        onClearCache = {
                            scope.launch {
                                container.repository.clearAllCaches()
                                sessionVm.showSnack("Offline cache cleared.", SnackTone.Success)
                            }
                        },
                        onRefreshRateLimit = sessionVm::refreshRateLimit
                    )
                }
            }

            // Floating liquid snackbar banner positioned cleanly above bottom nav
            LiquidSnackbarBanner(
                message = currentSnack,
                onDismiss = { currentSnack = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 86.dp)
            )

            // Floating Liquid Glass bottom navigation bar
            LiquidBottomNavBar(
                items = navItems,
                selectedRoute = currentTab,
                onSelect = { route ->
                    subRoute = null
                    currentTab = route
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
