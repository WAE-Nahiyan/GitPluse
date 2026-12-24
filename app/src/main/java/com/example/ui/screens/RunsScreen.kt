package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.data.api.GitHubErrorMapper
import com.example.data.api.ParsedWorkflowDispatch
import com.example.data.api.WorkflowDto
import com.example.data.api.WorkflowRunDto
import com.example.data.polling.SmartPollingPolicy
import com.example.data.repository.GitHubRepository
import com.example.data.repository.RateLimitSnapshot
import com.example.ui.components.EmptyStateGlassCard
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidIndeterminateBar
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.LiquidTextField
import com.example.ui.components.PressableGlassCard
import com.example.ui.components.ShimmerListPlaceholder
import com.example.ui.components.SpringGlassDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.ActiveRepoRef
import com.example.ui.state.RunsUiState
import com.example.ui.theme.GitDeckTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunsScreen(
    activeRepo: ActiveRepoRef?,
    state: RunsUiState,
    onEnsureLoaded: (owner: String, repo: String) -> Unit,
    onRefresh: (owner: String, repo: String) -> Unit,
    onLoadMore: (owner: String, repo: String) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectBranch: (owner: String, repo: String, branch: String?) -> Unit,
    onSelectStatus: (owner: String, repo: String, status: String?) -> Unit,
    onVisibilityChanged: (owner: String, repo: String, screenActive: Boolean, appForeground: Boolean) -> Unit,
    onStopPolling: () -> Unit,
    autoRefreshEnabled: Boolean = true,
    rateLimit: RateLimitSnapshot = RateLimitSnapshot(),
    onOpenRun: (WorkflowRunDto) -> Unit,
    onLoadWorkflowSchema: (owner: String, repo: String, WorkflowDto, String?) -> Unit,
    onDispatchWorkflow: (WorkflowDto, ref: String, inputs: Map<String, String>, onDone: () -> Unit) -> Unit,
    onPickRepoPrompt: () -> Unit
) {
    val colors = GitDeckTheme.colors
    var showDispatchDialog by remember { mutableStateOf(false) }

    if (activeRepo == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            EmptyStateGlassCard(
                icon = Icons.Filled.PlayArrow,
                title = "No repository selected",
                subtitle = "Select a repository from the Repos tab to monitor its GitHub Actions runs.",
                actionLabel = "Browse Repos",
                onAction = onPickRepoPrompt
            )
        }
        return
    }

    LaunchedEffect(activeRepo.fullName) {
        onEnsureLoaded(activeRepo.owner, activeRepo.name)
    }

    // Lifecycle-aware smart polling (5s default, ETag 304, active runs only, stops on ON_PAUSE/ON_STOP/dispose)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activeRepo.fullName) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    onVisibilityChanged(activeRepo.owner, activeRepo.name, true, true)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    onVisibilityChanged(activeRepo.owner, activeRepo.name, true, false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val initialForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onVisibilityChanged(activeRepo.owner, activeRepo.name, true, initialForeground)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onStopPolling()
        }
    }

    // Client-side 1s duration ticker while visible and at least one run is active
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeRepo.fullName, state.hasActiveRuns) {
        if (state.hasActiveRuns) {
            while (isActive) {
                nowMillis = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val filteredRuns = remember(state.runs, state.searchQuery) {
        val q = state.searchQuery.trim().lowercase()
        if (q.isEmpty()) state.runs
        else state.runs.filter { run ->
            run.name.orEmpty().lowercase().contains(q) ||
                run.displayTitle.orEmpty().lowercase().contains(q) ||
                run.headBranch.orEmpty().lowercase().contains(q) ||
                run.actor?.login.orEmpty().lowercase().contains(q) ||
                "#${run.runNumber}".contains(q)
        }
    }

    val pullState = rememberPullToRefreshState()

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
                            text = "Actions Runs",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.textPrimary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = activeRepo.fullName,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.cyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            AnimatedVisibility(visible = state.hasActiveRuns, enter = fadeIn(), exit = fadeOut()) {
                                StatusPill(label = "LIVE", tone = StatusTone.Warning, pulse = true)
                            }
                        }
                    }
                    LiquidPillButton(
                        text = "Dispatch",
                        leadingIcon = Icons.Filled.RocketLaunch,
                        variant = LiquidPillVariant.Primary,
                        enabled = state.workflows.isNotEmpty() && !state.isDispatching,
                        onClick = { showDispatchDialog = true },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("dispatch_workflow_button")
                    )
                }
            }

            // Pill search bar
            item {
                LiquidSearchBar(
                    query = state.searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = "Search workflow, branch, #run, actor...",
                    testTag = "runs_search_input"
                )
            }

            // Status filter chips
            item {
                val statuses = listOf(
                    null to "All",
                    "in_progress" to "Running",
                    "queued" to "Queued",
                    "completed" to "Completed"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(statuses, key = { it.first ?: "all" }) { (key, label) ->
                        LiquidPillButton(
                            text = label,
                            variant = LiquidPillVariant.Chip,
                            selected = state.selectedStatus == key,
                            onClick = { onSelectStatus(activeRepo.owner, activeRepo.name, key) },
                            modifier = Modifier.testTag("run_status_${key ?: "all"}")
                        )
                    }
                }
            }

            // Branch filter chips
            if (state.branches.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            LiquidPillButton(
                                text = "All branches",
                                leadingIcon = Icons.AutoMirrored.Filled.CallSplit,
                                variant = LiquidPillVariant.Chip,
                                selected = state.selectedBranch == null,
                                onClick = { onSelectBranch(activeRepo.owner, activeRepo.name, null) }
                            )
                        }
                        items(state.branches.take(15), key = { "br_$it" }) { branch ->
                            LiquidPillButton(
                                text = branch,
                                variant = LiquidPillVariant.Chip,
                                selected = state.selectedBranch == branch,
                                onClick = { onSelectBranch(activeRepo.owner, activeRepo.name, branch) }
                            )
                        }
                    }
                }
            }

            if (state.lastUpdatedMillis > 0L) {
                item {
                    val isBackedOff = rateLimit.remaining <= SmartPollingPolicy.LOW_RATE_LIMIT_THRESHOLD
                    val statusSuffix = when {
                        isBackedOff && state.hasActiveRuns -> {
                            " · Rate limit low (${rateLimit.remaining}), polling backed off (resets ${GitHubErrorMapper.formatResetTime(rateLimit.resetEpochSeconds)})"
                        }
                        state.isAutoPolling -> " · Auto-refresh active"
                        !autoRefreshEnabled && state.hasActiveRuns -> " · Auto-refresh off"
                        else -> ""
                    }
                    Text(
                        text = "${if (state.fromCache) "Cached · " else "Updated "}${GitHubRepository.formatRelativeTimeMillis(state.lastUpdatedMillis, nowMillis)}$statusSuffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isBackedOff) colors.warning else colors.textMuted
                    )
                }
            }

            if (state.isLoading && state.runs.isEmpty()) {
                item { ShimmerListPlaceholder(count = 5, cardHeight = 112.dp) }
            } else if (state.error != null && state.runs.isEmpty()) {
                item {
                    EmptyStateGlassCard(
                        icon = Icons.Filled.Cancel,
                        title = "Failed to load workflow runs",
                        subtitle = state.error.userMessage,
                        actionLabel = "Retry",
                        onAction = { onRefresh(activeRepo.owner, activeRepo.name) }
                    )
                }
            } else if (filteredRuns.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ShimmerListPlaceholder(count = 2, cardHeight = 72.dp)
                        EmptyStateGlassCard(
                            icon = Icons.Filled.PlayArrow,
                            title = if (state.searchQuery.isNotBlank()) "No matching runs" else "No runs yet",
                            subtitle = if (state.searchQuery.isNotBlank()) {
                                "Try clearing your search or status filter."
                            } else {
                                "Trigger a workflow dispatch or push a commit to start monitoring CI."
                            },
                            actionLabel = when {
                                state.searchQuery.isNotBlank() -> "Clear Search"
                                state.workflows.isNotEmpty() -> "Run workflow"
                                else -> "Refresh"
                            },
                            onAction = {
                                when {
                                    state.searchQuery.isNotBlank() -> onSearchChange("")
                                    state.workflows.isNotEmpty() -> showDispatchDialog = true
                                    else -> onRefresh(activeRepo.owner, activeRepo.name)
                                }
                            }
                        )
                    }
                }
            } else {
                items(filteredRuns, key = { it.id }) { run ->
                    WorkflowRunCard(
                        run = run,
                        nowMillis = nowMillis,
                        onClick = { onOpenRun(run) },
                        modifier = Modifier.animateItem()
                    )
                }
                if (state.hasNextPage) {
                    item {
                        LiquidPillButton(
                            text = if (state.isLoadingMore) "Loading more..." else "Load more runs",
                            variant = LiquidPillVariant.Secondary,
                            loading = state.isLoadingMore,
                            onClick = { onLoadMore(activeRepo.owner, activeRepo.name) },
                            modifier = Modifier.fillMaxWidth().testTag("runs_load_more")
                        )
                    }
                }
            }
        }
    }

    if (showDispatchDialog) {
        DispatchWorkflowDialog(
            workflows = state.workflows,
            schemas = state.workflowSchemas,
            loadingSchemaId = state.loadingSchemaWorkflowId,
            defaultBranch = activeRepo.defaultBranch,
            branches = state.branches,
            isBusy = state.isDispatching,
            onRequestSchema = { wf, ref ->
                onLoadWorkflowSchema(activeRepo.owner, activeRepo.name, wf, ref)
            },
            onDismiss = { showDispatchDialog = false },
            onDispatch = { wf, ref, inputs ->
                onDispatchWorkflow(wf, ref, inputs) { showDispatchDialog = false }
            }
        )
    }
}

@Composable
private fun WorkflowRunCard(
    run: WorkflowRunDto,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    val (label, tone, icon, pulse) = resolveRunBadge(run.status, run.conclusion)
    val isRunning = run.status == "in_progress"
    val borderColor by animateColorAsState(
        targetValue = when {
            isRunning -> colors.warning.copy(alpha = 0.55f)
            run.conclusion == "failure" -> colors.danger.copy(alpha = 0.42f)
            else -> colors.borderSubtle
        },
        animationSpec = tween(250),
        label = "run_card_border"
    )

    PressableGlassCard(
        onClick = onClick,
        borderColor = borderColor,
        contentPadding = 16.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("run_card_${run.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = run.name ?: "Workflow",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!run.displayTitle.isNullOrBlank()) {
                    Text(
                        text = run.displayTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(label = label, tone = tone, icon = icon, pulse = pulse)
        }

        // Animated indeterminate liquid bar for in-progress runs
        AnimatedVisibility(visible = isRunning) {
            LiquidIndeterminateBar(
                modifier = Modifier.padding(top = 10.dp),
                height = 4.dp
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = "#${run.runNumber}",
                tone = StatusTone.Violet
            )
            if (!run.headBranch.isNullOrBlank()) {
                StatusPill(
                    label = run.headBranch.take(18),
                    tone = StatusTone.Info,
                    icon = Icons.AutoMirrored.Filled.CallSplit
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            // Actor avatar or initials badge
            val actorLogin = run.actor?.login.orEmpty()
            val avatarUrl = run.actor?.avatarUrl
            if (actorLogin.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (!avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = "Actor $actorLogin",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .border(1.dp, colors.borderStrong, CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft)
                                .border(1.dp, colors.accent.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = actorLogin.take(1).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accent
                            )
                        }
                    }
                    Text(
                        text = actorLogin.take(12),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Timer,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = GitHubRepository.formatDuration(
                        run.runStartedAt ?: run.createdAt,
                        if (run.status == "completed") run.updatedAt else null,
                        nowMillis = nowMillis
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            Text(
                text = GitHubRepository.formatRelativeTime(run.runStartedAt ?: run.createdAt, nowMillis = nowMillis),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted
            )
        }
    }
}

fun resolveRunBadge(status: String, conclusion: String?): Quad<String, StatusTone, ImageVector?, Boolean> {
    return when {
        status == "in_progress" -> Quad("RUNNING", StatusTone.Warning, null, true)
        status == "queued" || status == "waiting" -> Quad("QUEUED", StatusTone.Info, Icons.Filled.Schedule, true)
        conclusion == "success" -> Quad("SUCCESS", StatusTone.Success, Icons.Filled.CheckCircle, false)
        conclusion == "failure" || conclusion == "timed_out" -> Quad("FAILED", StatusTone.Danger, Icons.Filled.Cancel, false)
        conclusion == "cancelled" -> Quad("CANCELLED", StatusTone.Neutral, Icons.Filled.Cancel, false)
        conclusion == "skipped" -> Quad("SKIPPED", StatusTone.Neutral, Icons.Filled.SkipNext, false)
        else -> Quad(status.uppercase().ifBlank { "UNKNOWN" }, StatusTone.Neutral, null, false)
    }
}

data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun DispatchWorkflowDialog(
    workflows: List<WorkflowDto>,
    schemas: Map<Long, ParsedWorkflowDispatch>,
    loadingSchemaId: Long?,
    defaultBranch: String,
    branches: List<String>,
    isBusy: Boolean,
    onRequestSchema: (WorkflowDto, String?) -> Unit,
    onDismiss: () -> Unit,
    onDispatch: (WorkflowDto, ref: String, inputs: Map<String, String>) -> Unit
) {
    val colors = GitDeckTheme.colors
    var selectedWorkflow by remember { mutableStateOf(workflows.firstOrNull()) }
    var ref by remember { mutableStateOf(defaultBranch) }
    val typedInputValues = remember { mutableStateMapOf<String, String>() }
    val extraInputs = remember { mutableStateListOf<Pair<String, String>>() }

    LaunchedEffect(selectedWorkflow?.id, ref) {
        val wf = selectedWorkflow ?: return@LaunchedEffect
        onRequestSchema(wf, ref.takeIf { it.isNotBlank() })
    }

    val currentSchema = selectedWorkflow?.let { schemas[it.id] }
    val isLoadingSchema = selectedWorkflow?.id != null && loadingSchemaId == selectedWorkflow?.id

    // Seed defaults when schema arrives
    LaunchedEffect(currentSchema) {
        currentSchema?.inputs?.forEach { input ->
            if (!typedInputValues.containsKey(input.name)) {
                val initial = when {
                    input.defaultValue.isNotBlank() -> input.defaultValue
                    input.type == "boolean" -> "false"
                    input.type == "choice" && input.options.isNotEmpty() -> input.options.first()
                    else -> ""
                }
                typedInputValues[input.name] = initial
            }
        }
    }

    SpringGlassDialog(
        onDismiss = onDismiss,
        title = "Trigger Workflow Dispatch",
        subtitle = "Pick a workflow and target branch. Inputs are read automatically from its YAML."
    ) {
        Text("Workflow", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(workflows, key = { it.id }) { wf ->
                LiquidPillButton(
                    text = wf.name,
                    variant = LiquidPillVariant.Chip,
                    selected = selectedWorkflow?.id == wf.id,
                    onClick = { selectedWorkflow = wf }
                )
            }
        }

        if (isLoadingSchema) {
            Spacer(modifier = Modifier.height(10.dp))
            LiquidIndeterminateBar(height = 3.dp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Reading workflow_dispatch inputs from YAML…",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted
            )
        } else if (currentSchema != null && !currentSchema.hasDispatch) {
            Spacer(modifier = Modifier.height(8.dp))
            StatusPill(
                label = "No workflow_dispatch trigger detected in YAML",
                tone = StatusTone.Warning
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        LiquidTextField(
            value = ref,
            onValueChange = { ref = it },
            placeholder = defaultBranch,
            label = "Branch or Tag (ref)",
            monospace = true
        )
        if (branches.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(branches.take(8)) { b ->
                    LiquidPillButton(
                        text = b,
                        variant = LiquidPillVariant.Chip,
                        selected = ref == b,
                        onClick = { ref = b },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Typed form inputs parsed from workflow YAML
        if (!currentSchema?.inputs.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Text("Workflow Inputs", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                currentSchema.inputs.forEach { input ->
                    val currentVal = typedInputValues[input.name].orEmpty()
                    val label = "${input.name}${if (input.required) " *" else ""}"
                    when (input.type) {
                        "boolean" -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textPrimary)
                                if (input.description.isNotBlank()) {
                                    Text(input.description, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("true" to "True", "false" to "False").forEach { (v, t) ->
                                        LiquidPillButton(
                                            text = t,
                                            variant = LiquidPillVariant.Chip,
                                            selected = currentVal.equals(v, ignoreCase = true),
                                            onClick = { typedInputValues[input.name] = v }
                                        )
                                    }
                                }
                            }
                        }

                        "choice" -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textPrimary)
                                if (input.description.isNotBlank()) {
                                    Text(input.description, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(input.options) { opt ->
                                        LiquidPillButton(
                                            text = opt,
                                            variant = LiquidPillVariant.Chip,
                                            selected = currentVal == opt,
                                            onClick = { typedInputValues[input.name] = opt }
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            LiquidTextField(
                                value = currentVal,
                                onValueChange = { typedInputValues[input.name] = it },
                                placeholder = input.description.ifBlank { input.defaultValue.ifBlank { "Value" } },
                                label = if (input.description.isNotBlank()) "$label — ${input.description}" else label,
                                monospace = false
                            )
                        }
                    }
                }
            }
        }

        // Custom fallback key/value inputs
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Extra Custom Inputs", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            LiquidPillButton(
                text = "Add",
                leadingIcon = Icons.Filled.Add,
                variant = LiquidPillVariant.Ghost,
                onClick = { extraInputs.add("" to "") },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        extraInputs.forEachIndexed { idx, pair ->
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LiquidTextField(
                    value = pair.first,
                    onValueChange = { extraInputs[idx] = it to pair.second },
                    placeholder = "key",
                    monospace = true,
                    modifier = Modifier.weight(1f)
                )
                LiquidTextField(
                    value = pair.second,
                    onValueChange = { extraInputs[idx] = pair.first to it },
                    placeholder = "value",
                    monospace = true,
                    modifier = Modifier.weight(1f)
                )
                LiquidPillButton(
                    onClick = { extraInputs.removeAt(idx) },
                    leadingIcon = Icons.Filled.Delete,
                    variant = LiquidPillVariant.IconCircle,
                    tintOverride = colors.danger,
                    contentDescriptionText = "Remove input"
                )
            }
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
                text = if (isBusy) "Running..." else "Run workflow",
                leadingIcon = Icons.Filled.RocketLaunch,
                variant = LiquidPillVariant.Primary,
                enabled = selectedWorkflow != null && ref.isNotBlank(),
                loading = isBusy,
                onClick = {
                    val wf = selectedWorkflow ?: return@LiquidPillButton
                    val merged = mutableMapOf<String, String>()
                    currentSchema?.inputs?.forEach { input ->
                        val v = typedInputValues[input.name].orEmpty()
                        if (v.isNotBlank()) merged[input.name] = v
                    }
                    extraInputs.filter { it.first.isNotBlank() }.forEach {
                        merged[it.first.trim()] = it.second
                    }
                    onDispatch(wf, ref, merged)
                },
                modifier = Modifier.weight(1f).testTag("dispatch_confirm_button")
            )
        }
    }
}
