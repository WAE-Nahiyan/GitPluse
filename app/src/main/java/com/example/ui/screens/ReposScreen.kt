package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.api.RepoDto
import com.example.data.local.RecentRepoEntity
import com.example.data.repository.GitHubRepository
import com.example.ui.components.EmptyStateGlassCard
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.LiquidTextField
import com.example.ui.components.ShimmerListPlaceholder
import com.example.ui.components.SpringGlassDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.ActiveRepoRef
import com.example.ui.state.ReposUiState
import com.example.ui.theme.GitDeckRadii
import com.example.ui.theme.GitDeckTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReposScreen(
    state: ReposUiState,
    recentRepos: List<RecentRepoEntity>,
    activeRepo: ActiveRepoRef?,
    userLogin: String?,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSearchChange: (String) -> Unit,
    onVisibilityFilterChange: (String) -> Unit,
    onOpenRepo: (String, String, String) -> Unit,
    onOpenManualRepo: (String) -> Unit,
    onCreateRepo: (name: String, description: String, isPrivate: Boolean, autoInit: Boolean, onDone: () -> Unit) -> Unit
) {
    val colors = GitDeckTheme.colors
    var showCreateDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }

    val filteredRepos = remember(state.repos, state.searchQuery, state.visibilityFilter) {
        val q = state.searchQuery.trim().lowercase()
        state.repos.filter { repo ->
            val matchQ = q.isEmpty() ||
                repo.fullName.lowercase().contains(q) ||
                repo.description.orEmpty().lowercase().contains(q)
            val matchVis = when (state.visibilityFilter) {
                "public" -> !repo.private
                "private" -> repo.private
                else -> true
            }
            matchQ && matchVis
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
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
                            text = "Repositories",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.textPrimary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!userLogin.isNullOrBlank()) {
                                Text(
                                    text = "@$userLogin",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.cyan
                                )
                            }
                            if (state.lastUpdatedMillis > 0L) {
                                Text(
                                    text = "${if (state.fromCache) "Cached · " else ""}${GitHubRepository.formatRelativeTimeMillis(state.lastUpdatedMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textMuted
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidPillButton(
                            onClick = { showManualDialog = true },
                            leadingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                            variant = LiquidPillVariant.IconCircle,
                            contentDescriptionText = "Open repository by owner/repo",
                            modifier = Modifier.testTag("manual_repo_button")
                        )
                        LiquidPillButton(
                            text = "New",
                            leadingIcon = Icons.Filled.Add,
                            onClick = { showCreateDialog = true },
                            variant = LiquidPillVariant.Primary,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("create_repo_button")
                        )
                    }
                }
            }

            item {
                LiquidSearchBar(
                    query = state.searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = "Search repos or descriptions...",
                    testTag = "repos_search_input"
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("all" to "All", "public" to "Public", "private" to "Private").forEach { (key, label) ->
                        LiquidPillButton(
                            text = label,
                            variant = LiquidPillVariant.Chip,
                            selected = state.visibilityFilter == key,
                            onClick = { onVisibilityFilterChange(key) },
                            modifier = Modifier.testTag("repo_filter_$key")
                        )
                    }
                }
            }

            if (recentRepos.isNotEmpty() && state.searchQuery.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.History,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Recently Opened",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textSecondary
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(recentRepos, key = { "recent_${it.fullName}" }) { recent ->
                                LiquidPillButton(
                                    text = recent.name,
                                    leadingIcon = if (recent.isPrivate) Icons.Filled.Lock else Icons.Filled.Public,
                                    variant = LiquidPillVariant.Secondary,
                                    selected = activeRepo?.fullName == recent.fullName,
                                    onClick = { onOpenRepo(recent.owner, recent.name, recent.defaultBranch) },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (state.error != null) {
                item {
                    GlassCard(borderColor = colors.danger.copy(alpha = 0.5f), contentPadding = 14.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.error.userMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.danger,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            LiquidPillButton(
                                text = "Retry",
                                leadingIcon = Icons.Filled.Refresh,
                                variant = LiquidPillVariant.Ghost,
                                onClick = onRefresh
                            )
                        }
                    }
                }
            }

            if (state.isLoading && state.repos.isEmpty()) {
                item { ShimmerListPlaceholder(count = 5, cardHeight = 102.dp) }
            } else if (filteredRepos.isEmpty()) {
                item {
                    EmptyStateGlassCard(
                        icon = Icons.Filled.FolderOpen,
                        title = if (state.searchQuery.isNotBlank()) "No matching repositories" else "No repositories found",
                        subtitle = if (state.searchQuery.isNotBlank()) {
                            "Try clearing the filter or opening a repo manually via owner/repo."
                        } else {
                            "Create a new repository or verify your PAT has repo scope."
                        },
                        actionLabel = if (state.searchQuery.isNotBlank()) "Clear Search" else "Create Repository",
                        onAction = {
                            if (state.searchQuery.isNotBlank()) onSearchChange("")
                            else showCreateDialog = true
                        }
                    )
                }
            } else {
                items(filteredRepos, key = { it.id }) { repo ->
                    RepoListCard(
                        repo = repo,
                        isActive = activeRepo?.fullName == repo.fullName,
                        onClick = {
                            val owner = repo.owner.login.ifBlank { repo.fullName.substringBefore('/') }
                            onOpenRepo(owner, repo.name, repo.defaultBranch)
                        },
                        modifier = Modifier.animateItem()
                    )
                }

                if (state.hasNextPage) {
                    item {
                        LiquidPillButton(
                            text = if (state.isLoadingMore) "Loading more..." else "Load more repositories",
                            variant = LiquidPillVariant.Secondary,
                            loading = state.isLoadingMore,
                            onClick = onLoadMore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("repos_load_more")
                        )
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        ManualRepoDialog(
            onDismiss = { showManualDialog = false },
            onOpen = { full ->
                showManualDialog = false
                onOpenManualRepo(full)
            }
        )
    }

    if (showCreateDialog) {
        CreateRepoDialog(
            isBusy = state.isCreating,
            onDismiss = { showCreateDialog = false },
            onCreate = { name, desc, isPriv, autoInit ->
                onCreateRepo(name, desc, isPriv, autoInit) { showCreateDialog = false }
            }
        )
    }
}

@Composable
private fun RepoListCard(
    repo: RepoDto,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    val shape = RoundedCornerShape(GitDeckRadii.Lg)
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("repo_card_${repo.name}"),
        borderColor = if (isActive) colors.accent.copy(alpha = 0.65f) else colors.borderSubtle,
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = repo.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = repo.owner.login,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted
                )
            }
            StatusPill(
                label = if (repo.private) "PRIVATE" else "PUBLIC",
                tone = if (repo.private) StatusTone.Gold else StatusTone.Info,
                icon = if (repo.private) Icons.Filled.Lock else Icons.Filled.Public
            )
        }
        if (!repo.description.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = repo.description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.CallSplit,
                    contentDescription = null,
                    tint = colors.violet,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = repo.defaultBranch,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            if (!repo.language.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.cyan)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = repo.language,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = colors.gold,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = repo.stargazersCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = GitHubRepository.formatRelativeTime(repo.pushedAt ?: repo.updatedAt),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted
            )
        }
        AnimatedVisibility(visible = isActive, enter = fadeIn(), exit = fadeOut()) {
            Row(
                modifier = Modifier.padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Active CI & Artifacts target",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent
                )
            }
        }
    }
}

@Composable
private fun ManualRepoDialog(
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    SpringGlassDialog(
        onDismiss = onDismiss,
        title = "Open Repository",
        subtitle = "Enter owner/repo or paste a GitHub repository URL."
    ) {
        LiquidTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = "octocat/hello-world",
            label = "Repository",
            monospace = true,
            testTag = "manual_repo_input"
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidPillButton(
                text = "Cancel",
                variant = LiquidPillVariant.Ghost,
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LiquidPillButton(
                text = "Open",
                variant = LiquidPillVariant.Primary,
                enabled = input.contains("/"),
                onClick = { onOpen(input) },
                modifier = Modifier.weight(1f).testTag("manual_repo_open_confirm")
            )
        }
    }
}

@Composable
private fun CreateRepoDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, desc: String, isPrivate: Boolean, autoInit: Boolean) -> Unit
) {
    val colors = GitDeckTheme.colors
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(true) }
    var autoInit by remember { mutableStateOf(true) }

    SpringGlassDialog(
        onDismiss = onDismiss,
        title = "Create Repository",
        subtitle = "Requires repo scope (classic) or Administration read+write (fine-grained)."
    ) {
        LiquidTextField(
            value = name,
            onValueChange = { name = it },
            placeholder = "my-android-app",
            label = "Repository name",
            testTag = "create_repo_name_input"
        )
        Spacer(modifier = Modifier.height(12.dp))
        LiquidTextField(
            value = description,
            onValueChange = { description = it },
            placeholder = "Optional description",
            label = "Description",
            testTag = "create_repo_desc_input"
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GitDeckRadii.Md))
                .background(colors.bgSurface2)
                .border(1.dp, colors.borderSubtle, RoundedCornerShape(GitDeckRadii.Md))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Private repository", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Switch(
                checked = isPrivate,
                onCheckedChange = { isPrivate = it },
                colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GitDeckRadii.Md))
                .background(colors.bgSurface2)
                .border(1.dp, colors.borderSubtle, RoundedCornerShape(GitDeckRadii.Md))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Initialize with README", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Switch(
                checked = autoInit,
                onCheckedChange = { autoInit = it },
                colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
            )
        }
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
                text = if (isBusy) "Creating..." else "Create",
                variant = LiquidPillVariant.Primary,
                enabled = name.isNotBlank(),
                loading = isBusy,
                onClick = { onCreate(name, description, isPrivate, autoInit) },
                modifier = Modifier.weight(1f).testTag("create_repo_confirm")
            )
        }
    }
}
