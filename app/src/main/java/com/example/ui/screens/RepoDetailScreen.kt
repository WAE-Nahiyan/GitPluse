package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.api.ContentItemDto
import com.example.data.repository.GitHubRepository
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.EmptyStateGlassCard
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidTextField
import com.example.ui.components.ShimmerListPlaceholder
import com.example.ui.components.SpringGlassDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.RepoDetailUiState
import com.example.ui.theme.GitDeckRadii
import com.example.ui.theme.GitDeckTheme
import com.example.ui.theme.MonoCodeStyle

@Composable
fun RepoDetailScreen(
    owner: String,
    repoName: String,
    state: RepoDetailUiState,
    onBack: () -> Unit,
    onNavigatePath: (String) -> Unit,
    onOpenFile: (ContentItemDto) -> Unit,
    onCloseFile: () -> Unit,
    onSaveFile: (path: String, content: String, message: String, sha: String?, onDone: () -> Unit) -> Unit,
    onDeleteFile: (item: ContentItemDto, message: String, onDone: () -> Unit) -> Unit,
    onDeleteRepo: () -> Unit,
    onJumpToRuns: () -> Unit,
    onJumpToArtifacts: () -> Unit
) {
    val colors = GitDeckTheme.colors
    var showDeleteRepoConfirm by remember { mutableStateOf(false) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var fileToEdit by remember { mutableStateOf<ContentItemDto?>(null) }
    var fileToDelete by remember { mutableStateOf<ContentItemDto?>(null) }

    BackHandler {
        when {
            state.selectedFile != null -> onCloseFile()
            state.currentPath.isNotEmpty() -> {
                val parent = state.currentPath.substringBeforeLast('/', "")
                onNavigatePath(parent)
            }
            else -> onBack()
        }
    }

    if (state.selectedFile != null) {
        val file = state.selectedFile
        FileViewerOverlay(
            file = file,
            decodedText = state.decodedFileText,
            isLoading = state.isLoadingFile,
            onBack = onCloseFile,
            onEdit = { fileToEdit = file },
            onDelete = { fileToDelete = file }
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LiquidPillButton(
                        onClick = onBack,
                        leadingIcon = Icons.AutoMirrored.Filled.ArrowBack,
                        variant = LiquidPillVariant.IconCircle,
                        contentDescriptionText = stringResource(R.string.cd_back),
                        modifier = Modifier.testTag("repo_detail_back")
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = repoName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = owner,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted
                        )
                    }
                    LiquidPillButton(
                        onClick = { showDeleteRepoConfirm = true },
                        leadingIcon = Icons.Filled.Delete,
                        variant = LiquidPillVariant.Danger,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        contentDescriptionText = "Delete repository",
                        modifier = Modifier.testTag("delete_repo_button")
                    )
                }
            }

            // Repo overview card
            item {
                GlassCard(contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val repo = state.repo
                        if (repo != null) {
                            StatusPill(
                                label = if (repo.private) "PRIVATE" else "PUBLIC",
                                tone = if (repo.private) StatusTone.Gold else StatusTone.Info,
                                icon = if (repo.private) Icons.Filled.Lock else Icons.Filled.Public
                            )
                            StatusPill(
                                label = repo.defaultBranch,
                                tone = StatusTone.Violet,
                                icon = Icons.AutoMirrored.Filled.CallSplit
                            )
                        }
                        val runStatus = state.latestRunConclusion ?: state.latestRunStatus
                        if (!runStatus.isNullOrBlank()) {
                            StatusPill(
                                label = "CI: ${runStatus.uppercase()}",
                                tone = when (runStatus) {
                                    "success" -> StatusTone.Success
                                    "failure", "timed_out" -> StatusTone.Danger
                                    "in_progress", "queued" -> StatusTone.Warning
                                    else -> StatusTone.Neutral
                                },
                                pulse = runStatus == "in_progress"
                            )
                        }
                    }

                    if (!state.latestCommitMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${state.latestCommitSha ?: ""} · ${state.latestCommitMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiquidPillButton(
                            text = "CI Runs",
                            leadingIcon = Icons.Filled.PlayArrow,
                            variant = LiquidPillVariant.Primary,
                            onClick = onJumpToRuns,
                            modifier = Modifier.weight(1f).testTag("repo_open_runs")
                        )
                        LiquidPillButton(
                            text = "Artifacts",
                            leadingIcon = Icons.Filled.Archive,
                            variant = LiquidPillVariant.Secondary,
                            onClick = onJumpToArtifacts,
                            modifier = Modifier.weight(1f).testTag("repo_open_artifacts")
                        )
                    }
                }
            }

            // File browser header + breadcrumbs
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Repository Files",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    LiquidPillButton(
                        text = "New File",
                        leadingIcon = Icons.Filled.Add,
                        variant = LiquidPillVariant.Secondary,
                        onClick = { showCreateFileDialog = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("new_file_button")
                    )
                }
            }

            item {
                val segments = if (state.currentPath.isEmpty()) emptyList() else state.currentPath.split('/')
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        LiquidPillButton(
                            text = "root",
                            variant = LiquidPillVariant.Chip,
                            selected = segments.isEmpty(),
                            onClick = { onNavigatePath("") }
                        )
                    }
                    items(segments.indices.toList()) { idx ->
                        val builtPath = segments.take(idx + 1).joinToString("/")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            LiquidPillButton(
                                text = segments[idx],
                                variant = LiquidPillVariant.Chip,
                                selected = idx == segments.lastIndex,
                                onClick = { onNavigatePath(builtPath) }
                            )
                        }
                    }
                }
            }

            if (state.isLoadingContents) {
                item { ShimmerListPlaceholder(count = 4, cardHeight = 62.dp) }
            } else if (state.error != null) {
                item {
                    EmptyStateGlassCard(
                        icon = Icons.Filled.Folder,
                        title = "Unable to load files",
                        subtitle = state.error.userMessage,
                        actionLabel = "Retry",
                        onAction = { onNavigatePath(state.currentPath) }
                    )
                }
            } else if (state.contents.isEmpty()) {
                item {
                    EmptyStateGlassCard(
                        icon = Icons.Filled.Folder,
                        title = "Empty directory",
                        subtitle = "Create a new text file directly in this folder.",
                        actionLabel = "New File",
                        onAction = { showCreateFileDialog = true }
                    )
                }
            } else {
                items(state.contents, key = { it.path }) { item ->
                    val isDir = item.type == "dir"
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(GitDeckRadii.Md))
                            .clickable {
                                if (isDir) onNavigatePath(item.path) else onOpenFile(item)
                            }
                            .testTag("file_item_${item.name}"),
                        cornerRadius = GitDeckRadii.Md,
                        contentPadding = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isDir) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                contentDescription = if (isDir) stringResource(R.string.cd_folder) else stringResource(R.string.cd_file),
                                tint = if (isDir) colors.gold else colors.cyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!isDir) {
                                    Text(
                                        text = GitHubRepository.formatBytes(item.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textMuted
                                    )
                                }
                            }
                            if (isDir) {
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                LiquidPillButton(
                                    onClick = { fileToDelete = item },
                                    leadingIcon = Icons.Filled.Delete,
                                    variant = LiquidPillVariant.IconCircle,
                                    tintOverride = colors.danger,
                                    contentDescriptionText = "Delete ${item.name}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteRepoConfirm) {
        ConfirmDestructiveDialog(
            title = "Delete Repository?",
            message = "This permanently deletes $owner/$repoName on GitHub. This cannot be undone.",
            confirmLabel = "Delete Repo",
            requiredTypeText = repoName,
            isBusy = state.isMutating,
            onConfirm = {
                showDeleteRepoConfirm = false
                onDeleteRepo()
            },
            onDismiss = { showDeleteRepoConfirm = false }
        )
    }

    if (showCreateFileDialog) {
        EditFileDialog(
            title = "Create Text File",
            initialPath = if (state.currentPath.isEmpty()) "" else "${state.currentPath}/",
            initialContent = "",
            isNewFile = true,
            isBusy = state.isMutating,
            onDismiss = { showCreateFileDialog = false },
            onSave = { path, content, msg ->
                onSaveFile(path, content, msg, null) { showCreateFileDialog = false }
            }
        )
    }

    fileToEdit?.let { editing ->
        EditFileDialog(
            title = "Edit ${editing.name}",
            initialPath = editing.path,
            initialContent = state.decodedFileText,
            isNewFile = false,
            isBusy = state.isMutating,
            onDismiss = { fileToEdit = null },
            onSave = { path, content, msg ->
                onSaveFile(path, content, msg, editing.sha) { fileToEdit = null }
            }
        )
    }

    fileToDelete?.let { deleting ->
        var commitMsg by remember(deleting.path) { mutableStateOf("Delete ${deleting.name}") }
        SpringGlassDialog(
            onDismiss = { fileToDelete = null },
            title = "Delete ${deleting.name}?",
            subtitle = "Commits deletion of ${deleting.path} to the default branch."
        ) {
            LiquidTextField(
                value = commitMsg,
                onValueChange = { commitMsg = it },
                placeholder = "Delete file",
                label = "Commit message"
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidPillButton(
                    text = "Cancel",
                    variant = LiquidPillVariant.Ghost,
                    onClick = { fileToDelete = null },
                    modifier = Modifier.weight(1f)
                )
                LiquidPillButton(
                    text = if (state.isMutating) "Deleting..." else "Delete",
                    variant = LiquidPillVariant.Danger,
                    loading = state.isMutating,
                    onClick = {
                        onDeleteFile(deleting, commitMsg) { fileToDelete = null }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FileViewerOverlay(
    file: ContentItemDto,
    decodedText: String,
    isLoading: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = GitDeckTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiquidPillButton(
                onClick = onBack,
                leadingIcon = Icons.AutoMirrored.Filled.ArrowBack,
                variant = LiquidPillVariant.IconCircle,
                contentDescriptionText = stringResource(R.string.cd_back)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${file.path} · ${GitHubRepository.formatBytes(file.size)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LiquidPillButton(
                onClick = onEdit,
                leadingIcon = Icons.Filled.Edit,
                variant = LiquidPillVariant.IconCircle,
                contentDescriptionText = "Edit file"
            )
            LiquidPillButton(
                onClick = onDelete,
                leadingIcon = Icons.Filled.Delete,
                variant = LiquidPillVariant.IconCircle,
                tintOverride = colors.danger,
                contentDescriptionText = "Delete file"
            )
        }

        if (isLoading) {
            ShimmerListPlaceholder(count = 3, cardHeight = 96.dp)
        } else {
            val vScroll = rememberScrollState()
            val hScroll = rememberScrollState()
            GlassCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                backgroundColor = colors.bgBase.copy(alpha = 0.92f),
                borderColor = colors.borderStrong,
                contentPadding = 14.dp
            ) {
                Text(
                    text = decodedText.ifEmpty { "(Empty file or binary content)" },
                    style = MonoCodeStyle,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(vScroll)
                        .horizontalScroll(hScroll)
                )
            }
        }
    }
}

@Composable
private fun EditFileDialog(
    title: String,
    initialPath: String,
    initialContent: String,
    isNewFile: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (path: String, content: String, message: String) -> Unit
) {
    var path by remember { mutableStateOf(initialPath) }
    var content by remember { mutableStateOf(initialContent) }
    var commitMessage by remember { mutableStateOf(if (isNewFile) "Add file via GitDeck" else "Update file via GitDeck") }

    SpringGlassDialog(onDismiss = onDismiss, title = title) {
        if (isNewFile) {
            LiquidTextField(
                value = path,
                onValueChange = { path = it },
                placeholder = "docs/notes.md",
                label = "File path",
                monospace = true,
                testTag = "edit_file_path_input"
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        LiquidTextField(
            value = content,
            onValueChange = { content = it },
            placeholder = "Enter text content...",
            label = "Content",
            singleLine = false,
            minLines = 5,
            monospace = true,
            testTag = "edit_file_content_input"
        )
        Spacer(modifier = Modifier.height(10.dp))
        LiquidTextField(
            value = commitMessage,
            onValueChange = { commitMessage = it },
            placeholder = "Commit message",
            label = "Commit message"
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidPillButton(
                text = "Cancel",
                variant = LiquidPillVariant.Ghost,
                enabled = !isBusy,
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LiquidPillButton(
                text = if (isBusy) "Saving..." else "Commit",
                variant = LiquidPillVariant.Primary,
                enabled = path.trim().isNotEmpty(),
                loading = isBusy,
                onClick = { onSave(path.trim(), content, commitMessage) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
