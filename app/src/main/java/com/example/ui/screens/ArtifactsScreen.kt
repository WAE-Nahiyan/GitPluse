package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.api.ArtifactDto
import com.example.data.download.APK_MIME_TYPE
import com.example.data.download.DownloadStage
import com.example.data.download.ExtractedApk
import com.example.data.download.ResumableDownloadMetadata
import com.example.data.repository.ArtifactExpiryFilter
import com.example.data.repository.GitHubRepository
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.EmptyStateGlassCard
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidProgressPill
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.LiquidTextField
import com.example.ui.components.ShimmerListPlaceholder
import com.example.ui.components.SpringGlassDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.ActiveRepoRef
import com.example.ui.state.ArtifactsUiState
import com.example.ui.theme.GitDeckRadii
import com.example.ui.theme.GitDeckTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArtifactsScreen(
    activeRepo: ActiveRepoRef?,
    state: ArtifactsUiState,
    onEnsureLoaded: (owner: String, repo: String) -> Unit,
    onRefresh: (owner: String, repo: String) -> Unit,
    onLoadMore: (owner: String, repo: String) -> Unit,
    onSearchChange: (String) -> Unit,
    onExpiryFilterChange: (ArtifactExpiryFilter) -> Unit,
    onOlderThanChange: (Int?) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onSelectAll: (List<ArtifactDto>) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteArtifacts: (owner: String, repo: String, List<ArtifactDto>) -> Unit,
    onDismissBatchSummary: () -> Unit,
    onDownloadArtifact: (owner: String, repo: String, ArtifactDto) -> Unit,
    onConfirmMeteredDownload: (owner: String, repo: String) -> Unit = { _, _ -> },
    onDismissMeteredWarning: () -> Unit = {},
    onResumeDownload: (ResumableDownloadMetadata) -> Unit = {},
    onDiscardResumable: (owner: String, repo: String, artifactId: Long) -> Unit = { _, _, _ -> },
    onCancelDownload: () -> Unit,
    onChooseApk: (ExtractedApk) -> Unit,
    onCancelApkChooser: () -> Unit,
    onCompleteSafSave: (android.net.Uri?, android.content.ContentResolver) -> Unit,
    onInspectArtifact: (ArtifactDto?) -> Unit,
    onOpenRunById: (runId: Long, branchHint: String?) -> Unit,
    onPickRepoPrompt: () -> Unit
) {
    val colors = GitDeckTheme.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var showDeleteSelectedConfirm by remember { mutableStateOf(false) }
    var showOlderThanDialog by remember { mutableStateOf(false) }
    var olderThanTargets by remember { mutableStateOf<List<ArtifactDto>>(emptyList()) }
    var singleDeleteTarget by remember { mutableStateOf<ArtifactDto?>(null) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(APK_MIME_TYPE)
    ) { uri ->
        onCompleteSafSave(uri, context.contentResolver)
    }

    LaunchedEffect(state.pendingSafSave) {
        val pending = state.pendingSafSave
        if (pending != null) {
            safLauncher.launch(pending.suggestedName)
        }
    }

    if (activeRepo == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            EmptyStateGlassCard(
                icon = Icons.Filled.Archive,
                title = "No repository selected",
                subtitle = "Select a repository from Repos to browse and extract APK build artifacts.",
                actionLabel = "Browse Repos",
                onAction = onPickRepoPrompt
            )
        }
        return
    }

    LaunchedEffect(activeRepo.fullName) {
        onEnsureLoaded(activeRepo.owner, activeRepo.name)
    }

    val filteredArtifacts = remember(
        state.artifacts,
        state.searchQuery,
        state.expiryFilter,
        state.olderThanDays
    ) {
        GitHubRepository.filterArtifacts(
            artifacts = state.artifacts,
            query = state.searchQuery,
            expiryFilter = state.expiryFilter,
            olderThanDays = state.olderThanDays
        )
    }

    val olderThan7Count = remember(state.artifacts) {
        GitHubRepository.filterArtifacts(state.artifacts, "", ArtifactExpiryFilter.ALL, 7).size
    }

    val pullState = rememberPullToRefreshState()
    val isBusyDeleting = state.batchDelete?.isRunning == true
    val isDownloading = state.downloadProgress != null

    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { onRefresh(activeRepo.owner, activeRepo.name) },
            state = pullState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = state.isRefreshing,
                    containerColor = colors.bgSurface2,
                    color = colors.accent,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 164.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Artifacts",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "${activeRepo.fullName} · ${state.artifacts.size} total",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.cyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidPillButton(
                                onClick = { showOlderThanDialog = true },
                                leadingIcon = Icons.Filled.DeleteSweep,
                                variant = LiquidPillVariant.IconCircle,
                                enabled = !isBusyDeleting,
                                tintOverride = colors.warning,
                                contentDescriptionText = "Delete artifacts older than N days",
                                modifier = Modifier.testTag("older_than_rule_button")
                            )
                            LiquidPillButton(
                                text = if (state.selectionMode) "Done" else "Select",
                                leadingIcon = Icons.Filled.SelectAll,
                                variant = if (state.selectionMode) LiquidPillVariant.Primary else LiquidPillVariant.Secondary,
                                enabled = !isBusyDeleting && filteredArtifacts.isNotEmpty(),
                                onClick = {
                                    if (state.selectionMode) onClearSelection()
                                    else onSelectAll(filteredArtifacts)
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.testTag("toggle_select_mode_button")
                            )
                        }
                    }
                }

                // Active download liquid progress pill with stage tone & percentage
                state.downloadProgress?.let { progress ->
                    item {
                        val sizePart = if (progress.totalBytes > 0L) {
                            "${GitHubRepository.formatBytes(progress.bytesRead)} / ${GitHubRepository.formatBytes(progress.totalBytes)} · ${progress.percent}%"
                        } else {
                            GitHubRepository.formatBytes(progress.bytesRead)
                        }
                        val stageTone = when (progress.stage) {
                            DownloadStage.PAUSED_NETWORK, DownloadStage.RETRYING -> StatusTone.Warning
                            DownloadStage.VALIDATING, DownloadStage.EXTRACTING, DownloadStage.SAVING -> StatusTone.Info
                            DownloadStage.DONE -> StatusTone.Success
                            DownloadStage.FAILED -> StatusTone.Danger
                            else -> StatusTone.Accent
                        }
                        LiquidProgressPill(
                            label = progress.phaseLabel,
                            detail = sizePart,
                            progress = progress.fraction,
                            stageTone = stageTone,
                            onCancel = onCancelDownload,
                            modifier = Modifier.testTag("download_progress_pill")
                        )
                    }
                }

                // Incomplete downloads found across app restart -> offer Resume / Discard
                if (state.downloadProgress == null && state.resumableDownloads.isNotEmpty()) {
                    items(state.resumableDownloads, key = { "resume_${it.artifactId}" }) { meta ->
                        GlassCard(
                            borderColor = colors.warning.copy(alpha = 0.5f),
                            contentPadding = 14.dp,
                            modifier = Modifier.testTag("resumable_download_${meta.artifactId}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "Incomplete download: ${meta.artifactName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sizeLabel = if (meta.expectedSizeBytes > 0L) {
                                        "${GitHubRepository.formatBytes(meta.bytesDownloaded)} / ${GitHubRepository.formatBytes(meta.expectedSizeBytes)}"
                                    } else {
                                        "${GitHubRepository.formatBytes(meta.bytesDownloaded)} downloaded"
                                    }
                                    Text(
                                        text = "$sizeLabel · saved locally",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.warning
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LiquidPillButton(
                                        text = "Discard",
                                        variant = LiquidPillVariant.Ghost,
                                        onClick = { onDiscardResumable(meta.owner, meta.repo, meta.artifactId) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                    LiquidPillButton(
                                        text = "Resume",
                                        leadingIcon = Icons.Filled.Download,
                                        variant = LiquidPillVariant.Primary,
                                        onClick = { onResumeDownload(meta) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("resume_download_button_${meta.artifactId}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Batch deletion progress pill
                state.batchDelete?.takeIf { it.isRunning }?.let { batch ->
                    item {
                        LiquidProgressPill(
                            label = "Deleting artifacts...",
                            detail = "${batch.done} / ${batch.total}",
                            progress = if (batch.total > 0) batch.done.toFloat() / batch.total else 0f
                        )
                    }
                }

                item {
                    LiquidSearchBar(
                        query = state.searchQuery,
                        onQueryChange = onSearchChange,
                        placeholder = "Filter artifact names (e.g. app-debug)...",
                        testTag = "artifacts_search_input"
                    )
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ArtifactExpiryFilter.entries, key = { it.name }) { filter ->
                            LiquidPillButton(
                                text = filter.label,
                                variant = LiquidPillVariant.Chip,
                                selected = state.expiryFilter == filter,
                                onClick = { onExpiryFilterChange(filter) },
                                modifier = Modifier.testTag("artifact_filter_${filter.name.lowercase()}")
                            )
                        }
                        items(listOf(7, 14, 30), key = { "age_$it" }) { days ->
                            val selected = state.olderThanDays == days
                            LiquidPillButton(
                                text = "> ${days}d",
                                variant = LiquidPillVariant.Chip,
                                selected = selected,
                                onClick = { onOlderThanChange(if (selected) null else days) }
                            )
                        }
                        if (olderThan7Count > 0) {
                            item {
                                LiquidPillButton(
                                    text = "Delete > 7d ($olderThan7Count)",
                                    leadingIcon = Icons.Filled.DeleteSweep,
                                    variant = LiquidPillVariant.Danger,
                                    enabled = !isBusyDeleting,
                                    onClick = {
                                        olderThanTargets = GitHubRepository.filterArtifacts(
                                            state.artifacts, "", ArtifactExpiryFilter.ALL, 7
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.testTag("quick_delete_7d_pill")
                                )
                            }
                        }
                    }
                }

                if (state.isLoading && state.artifacts.isEmpty()) {
                    item { ShimmerListPlaceholder(count = 5, cardHeight = 110.dp) }
                } else if (state.error != null && state.artifacts.isEmpty()) {
                    item {
                        EmptyStateGlassCard(
                            icon = Icons.Filled.Archive,
                            title = "Could not load artifacts",
                            subtitle = state.error.userMessage,
                            actionLabel = "Retry",
                            onAction = { onRefresh(activeRepo.owner, activeRepo.name) }
                        )
                    }
                } else if (filteredArtifacts.isEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ShimmerListPlaceholder(count = 2, cardHeight = 76.dp)
                            EmptyStateGlassCard(
                                icon = Icons.Filled.Android,
                                title = "No artifacts match",
                                subtitle = if (state.artifacts.isEmpty()) {
                                    "Run a CI workflow that uploads an APK artifact to download it directly here."
                                } else {
                                    "Adjust your search or age filters to view all artifacts."
                                },
                                actionLabel = if (state.artifacts.isNotEmpty()) "Clear Filters" else "Refresh",
                                onAction = {
                                    if (state.artifacts.isNotEmpty()) {
                                        onSearchChange("")
                                        onExpiryFilterChange(ArtifactExpiryFilter.ALL)
                                        onOlderThanChange(null)
                                    } else {
                                        onRefresh(activeRepo.owner, activeRepo.name)
                                    }
                                }
                            )
                        }
                    }
                } else {
                    items(filteredArtifacts, key = { it.id }) { artifact ->
                        val isSelected = artifact.id in state.selectedIds
                        ArtifactCard(
                            artifact = artifact,
                            selectionMode = state.selectionMode,
                            isSelected = isSelected,
                            disableActions = isBusyDeleting || isDownloading,
                            onTap = {
                                if (state.selectionMode) onToggleSelect(artifact.id)
                                else onInspectArtifact(artifact)
                            },
                            onLongPress = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSelect(artifact.id)
                            },
                            onOpenRun = { runId, branch -> onOpenRunById(runId, branch) },
                            onDownload = { onDownloadArtifact(activeRepo.owner, activeRepo.name, artifact) },
                            onDelete = { singleDeleteTarget = artifact },
                            modifier = Modifier.animateItem()
                        )
                    }
                    if (state.hasNextPage) {
                        item {
                            LiquidPillButton(
                                text = if (state.isLoadingMore) "Loading..." else "Load more artifacts",
                                variant = LiquidPillVariant.Secondary,
                                loading = state.isLoadingMore,
                                onClick = { onLoadMore(activeRepo.owner, activeRepo.name) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Floating batch action pill
        AnimatedVisibility(
            visible = state.selectionMode && state.selectedIds.isNotEmpty(),
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 92.dp)
        ) {
            GlassCard(
                backgroundColor = colors.bgSurface2,
                borderColor = colors.accent.copy(alpha = 0.65f),
                cornerRadius = GitDeckRadii.Pill,
                contentPadding = 8.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.selectedIds.size} selected",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(start = 12.dp).weight(1f)
                    )
                    LiquidPillButton(
                        text = if (state.selectedIds.size == filteredArtifacts.size) "None" else "All",
                        variant = LiquidPillVariant.Ghost,
                        enabled = !isBusyDeleting,
                        onClick = { onSelectAll(filteredArtifacts) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                    LiquidPillButton(
                        text = "Delete (${state.selectedIds.size})",
                        leadingIcon = Icons.Filled.Delete,
                        variant = LiquidPillVariant.Danger,
                        enabled = !isBusyDeleting,
                        onClick = { showDeleteSelectedConfirm = true },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("batch_delete_button")
                    )
                }
            }
        }
    }

    // Metadata inspection dialog
    state.inspectArtifact?.let { artifact ->
        SpringGlassDialog(
            onDismiss = { onInspectArtifact(null) },
            title = artifact.name,
            subtitle = "Artifact metadata & safe APK extraction"
        ) {
            MetaRow("Artifact ID", artifact.id.toString())
            MetaRow("Archive Size", GitHubRepository.formatBytes(artifact.sizeInBytes))
            MetaRow("Created", "${GitHubRepository.formatRelativeTime(artifact.createdAt)} (${GitHubRepository.formatAbsoluteDate(artifact.createdAt)})")
            MetaRow(
                "Expires",
                if (artifact.expired) "Expired (${GitHubRepository.formatAbsoluteDate(artifact.expiresAt)})"
                else "${GitHubRepository.formatRelativeTime(artifact.expiresAt)} (${GitHubRepository.formatAbsoluteDate(artifact.expiresAt)})"
            )
            artifact.workflowRun?.let { run ->
                MetaRow("Workflow Run", "#${run.id} (${run.headBranch ?: "—"})")
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidPillButton(
                    text = "Delete",
                    leadingIcon = Icons.Filled.Delete,
                    variant = LiquidPillVariant.Danger,
                    enabled = !isBusyDeleting,
                    onClick = {
                        onInspectArtifact(null)
                        singleDeleteTarget = artifact
                    },
                    modifier = Modifier.weight(1f)
                )
                LiquidPillButton(
                    text = "Get APK",
                    leadingIcon = Icons.Filled.Download,
                    variant = LiquidPillVariant.Primary,
                    enabled = !artifact.expired && !isDownloading,
                    onClick = {
                        onInspectArtifact(null)
                        onDownloadArtifact(activeRepo.owner, activeRepo.name, artifact)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    singleDeleteTarget?.let { target ->
        ConfirmDestructiveDialog(
            title = "Delete Artifact?",
            message = "Permanently deletes '${target.name}' (${GitHubRepository.formatBytes(target.sizeInBytes)}) from GitHub.",
            confirmLabel = "Delete",
            isBusy = isBusyDeleting,
            onConfirm = {
                singleDeleteTarget = null
                onDeleteArtifacts(activeRepo.owner, activeRepo.name, listOf(target))
            },
            onDismiss = { singleDeleteTarget = null }
        )
    }

    if (showDeleteSelectedConfirm) {
        val selectedList = state.artifacts.filter { it.id in state.selectedIds }
        ConfirmDestructiveDialog(
            title = "Delete ${selectedList.size} Artifacts?",
            message = "This removes all selected artifacts from GitHub Actions storage.",
            confirmLabel = "Delete All",
            isBusy = isBusyDeleting,
            onConfirm = {
                showDeleteSelectedConfirm = false
                onDeleteArtifacts(activeRepo.owner, activeRepo.name, selectedList)
            },
            onDismiss = { showDeleteSelectedConfirm = false }
        )
    }

    if (showOlderThanDialog) {
        var daysText by remember { mutableStateOf("7") }
        val days = daysText.toIntOrNull()?.takeIf { it > 0 }
        val matching = remember(state.artifacts, days) {
            if (days == null) emptyList()
            else GitHubRepository.filterArtifacts(state.artifacts, "", ArtifactExpiryFilter.ALL, days)
        }
        SpringGlassDialog(
            onDismiss = { showOlderThanDialog = false },
            title = "Delete Older Than N Days",
            subtitle = "Quickly prune stale CI artifacts to reclaim GitHub Actions storage."
        ) {
            LiquidTextField(
                value = daysText,
                onValueChange = { daysText = it.filter(Char::isDigit).take(4) },
                placeholder = "7",
                label = "Age threshold (days)",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                testTag = "older_than_days_input"
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (days == null) "Enter a valid number of days."
                else "${matching.size} artifact(s) match (older than $days days).",
                style = MaterialTheme.typography.bodySmall,
                color = if (matching.isNotEmpty()) colors.warning else colors.textMuted
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidPillButton(
                    text = "Cancel",
                    variant = LiquidPillVariant.Ghost,
                    onClick = { showOlderThanDialog = false },
                    modifier = Modifier.weight(1f)
                )
                LiquidPillButton(
                    text = "Delete (${matching.size})",
                    variant = LiquidPillVariant.Danger,
                    enabled = matching.isNotEmpty(),
                    onClick = {
                        showOlderThanDialog = false
                        olderThanTargets = matching
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (olderThanTargets.isNotEmpty()) {
        val targets = olderThanTargets
        ConfirmDestructiveDialog(
            title = "Confirm Bulk Cleanup",
            message = "Delete ${targets.size} artifact(s) older than the selected threshold?",
            confirmLabel = "Delete ${targets.size}",
            isBusy = isBusyDeleting,
            onConfirm = {
                olderThanTargets = emptyList()
                onDeleteArtifacts(activeRepo.owner, activeRepo.name, targets)
            },
            onDismiss = { olderThanTargets = emptyList() }
        )
    }

    state.pendingMultipleApks?.let { pending ->
        SpringGlassDialog(
            onDismiss = onCancelApkChooser,
            title = "Choose APK to Keep",
            subtitle = "Multiple .apk files were found inside '${pending.artifact.name}'."
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pending.apks.forEach { apk ->
                    LiquidPillButton(
                        text = "${apk.fileName} (${GitHubRepository.formatBytes(apk.sizeBytes)})",
                        leadingIcon = Icons.Filled.Android,
                        variant = LiquidPillVariant.Secondary,
                        onClick = { onChooseApk(apk) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            LiquidPillButton(
                text = "Cancel & Clean Up",
                variant = LiquidPillVariant.Ghost,
                onClick = onCancelApkChooser,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    state.batchDelete?.takeIf { !it.isRunning && it.results.isNotEmpty() }?.let { summary ->
        val ok = summary.results.count { it.deleted }
        val failed = summary.results.filterNot { it.deleted }
        SpringGlassDialog(
            onDismiss = onDismissBatchSummary,
            title = "Batch Delete Complete",
            subtitle = "$ok deleted · ${failed.size} failed"
        ) {
            if (failed.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    failed.take(6).forEach { f ->
                        Text(
                            text = "• ${f.name}: ${f.errorMessage ?: "failed"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.danger
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
            LiquidPillButton(
                text = "Done",
                variant = LiquidPillVariant.Primary,
                onClick = onDismissBatchSummary,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    state.pendingMeteredWarning?.let { largeArtifact ->
        SpringGlassDialog(
            onDismiss = onDismissMeteredWarning,
            title = "Large Download on Metered Network",
            subtitle = "'${largeArtifact.name}' is ${GitHubRepository.formatBytes(largeArtifact.sizeInBytes)}."
        ) {
            Text(
                text = "You're currently on a metered connection (mobile data or hotspot). Download anyway? GitDeck supports pause and resume if the connection drops.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidPillButton(
                    text = "Cancel",
                    variant = LiquidPillVariant.Ghost,
                    onClick = onDismissMeteredWarning,
                    modifier = Modifier.weight(1f)
                )
                LiquidPillButton(
                    text = "Download Anyway",
                    leadingIcon = Icons.Filled.Download,
                    variant = LiquidPillVariant.Primary,
                    onClick = { onConfirmMeteredDownload(activeRepo.owner, activeRepo.name) },
                    modifier = Modifier.weight(1f).testTag("confirm_metered_download_button")
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtifactCard(
    artifact: ArtifactDto,
    selectionMode: Boolean,
    isSelected: Boolean,
    disableActions: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onOpenRun: (runId: Long, branch: String?) -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GitDeckRadii.Lg))
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .testTag("artifact_card_${artifact.id}"),
        borderColor = when {
            isSelected -> colors.accent
            artifact.expired -> colors.borderSubtle.copy(alpha = 0.5f)
            else -> colors.borderSubtle
        },
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) colors.accent else colors.bgSurface2)
                        .border(1.dp, if (isSelected) colors.accent else colors.borderStrong, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (artifact.expired) colors.bgSurface2 else colors.violetSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Android,
                        contentDescription = null,
                        tint = if (artifact.expired) colors.textMuted else colors.violet,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artifact.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (artifact.expired) colors.textSecondary else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = GitHubRepository.formatBytes(artifact.sizeInBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.cyan
                    )
                    Text(
                        text = GitHubRepository.formatRelativeTime(artifact.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                    StatusPill(
                        label = if (artifact.expired) "EXPIRED" else "ACTIVE",
                        tone = if (artifact.expired) StatusTone.Danger else StatusTone.Success
                    )
                }
            }

            if (!selectionMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LiquidPillButton(
                        onClick = onDelete,
                        leadingIcon = Icons.Filled.Delete,
                        variant = LiquidPillVariant.IconCircle,
                        enabled = !disableActions,
                        tintOverride = colors.danger,
                        contentDescriptionText = "Delete ${artifact.name}"
                    )
                    LiquidPillButton(
                        onClick = onDownload,
                        leadingIcon = Icons.Filled.Download,
                        variant = LiquidPillVariant.Primary,
                        enabled = !artifact.expired && !disableActions,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        text = "APK",
                        contentDescriptionText = "Download and extract APK from ${artifact.name}",
                        modifier = Modifier.testTag("download_apk_${artifact.id}")
                    )
                }
            }
        }

        // Expiry (relative + absolute) and clickable run link chip
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (artifact.expired) {
                    "Expired ${GitHubRepository.formatAbsoluteDate(artifact.expiresAt)}"
                } else {
                    "Expires ${GitHubRepository.formatRelativeTime(artifact.expiresAt)} · ${GitHubRepository.formatAbsoluteDate(artifact.expiresAt)}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (artifact.expired) colors.danger.copy(alpha = 0.8f) else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            artifact.workflowRun?.let { runRef ->
                if (runRef.id > 0L) {
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill(
                        label = "Run #${runRef.id.toString().takeLast(4)}",
                        tone = StatusTone.Violet,
                        icon = Icons.Filled.PlayArrow,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable { onOpenRun(runRef.id, runRef.headBranch) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    val colors = GitDeckTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        Text(text = value, style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
    }
}
