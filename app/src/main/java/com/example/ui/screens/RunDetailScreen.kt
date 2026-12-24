package com.example.ui.screens

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.content.ContentValues
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.R
import com.example.data.api.GitHubErrorMapper
import com.example.data.api.JobDto
import com.example.data.api.JobStepDto
import com.example.data.polling.SmartPollingPolicy
import com.example.data.repository.GitHubRepository
import com.example.data.repository.RateLimitSnapshot
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.EmptyStateGlassCard
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidIndeterminateBar
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidSearchBar
import com.example.ui.components.ShimmerListPlaceholder
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.RunDetailUiState
import com.example.ui.theme.GitDeckRadii
import com.example.ui.theme.GitDeckTheme
import com.example.ui.theme.MonoCodeStyle
import java.io.File

@Composable
fun RunDetailScreen(
    owner: String,
    repo: String,
    state: RunDetailUiState,
    onBack: () -> Unit,
    onOpenLogs: (JobDto) -> Unit,
    onLoadStepPreview: (jobId: Long) -> Unit,
    onLogSearchChange: (String) -> Unit,
    onCloseLogs: () -> Unit,
    onRerunFailed: () -> Unit,
    onCancelRun: () -> Unit,
    onDeleteRun: () -> Unit,
    onVisibilityChanged: (runId: Long, screenActive: Boolean, appForeground: Boolean) -> Unit = { _, _, _ -> },
    onStopPolling: () -> Unit = {},
    autoRefreshEnabled: Boolean = true,
    rateLimit: RateLimitSnapshot = RateLimitSnapshot(),
    onNotify: (String, Boolean) -> Unit
) {
    val colors = GitDeckTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Lifecycle-aware smart polling while Run Detail screen is visible and run/jobs are active
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentRunId = state.run?.id
    DisposableEffect(lifecycleOwner, owner, repo, currentRunId) {
        if (currentRunId != null) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                        onVisibilityChanged(currentRunId, true, true)
                    }
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                        onVisibilityChanged(currentRunId, true, false)
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            val initialForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            onVisibilityChanged(currentRunId, true, initialForeground)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                onStopPolling()
            }
        } else {
            onDispose { onStopPolling() }
        }
    }

    // Client-side 1s duration ticker while run or any job is active
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(currentRunId, state.hasActiveItems) {
        if (state.hasActiveItems) {
            while (isActive) {
                nowMillis = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    BackHandler {
        if (state.selectedJob != null) onCloseLogs() else onBack()
    }

    // Full Job Log Viewer with search + download + share
    if (state.selectedJob != null) {
        val job = state.selectedJob
        val filteredLines = remember(state.logText, state.logSearchQuery) {
            if (state.logSearchQuery.isBlank()) {
                state.logText to 0
            } else {
                val q = state.logSearchQuery.trim().lowercase()
                val matches = state.logText.lineSequence().filter { it.lowercase().contains(q) }.toList()
                matches.joinToString("\n") to matches.size
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiquidPillButton(
                    onClick = onCloseLogs,
                    leadingIcon = Icons.AutoMirrored.Filled.ArrowBack,
                    variant = LiquidPillVariant.IconCircle,
                    contentDescriptionText = stringResource(R.string.cd_back)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (state.logTruncated) "Raw log (preview capped for safety)" else "Full job log",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.logTruncated) colors.warning else colors.textMuted
                    )
                }
                LiquidPillButton(
                    onClick = {
                        if (state.logText.isNotEmpty()) {
                            val textToSave = state.logText
                            scope.launch(Dispatchers.IO) {
                                saveLogToDownloads(context, job, textToSave) { msg, ok ->
                                    scope.launch(Dispatchers.Main) { onNotify(msg, ok) }
                                }
                            }
                        }
                    },
                    leadingIcon = Icons.Filled.Download,
                    variant = LiquidPillVariant.IconCircle,
                    enabled = state.logText.isNotEmpty(),
                    contentDescriptionText = "Save log to Downloads"
                )
                LiquidPillButton(
                    onClick = {
                        if (state.logText.isNotEmpty()) {
                            val textToShare = state.logText
                            scope.launch {
                                val uriResult = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val logDir = File(context.cacheDir, "logs").apply { mkdirs() }
                                        val logFile = File(logDir, "job_${job.id}.log")
                                        logFile.writeText(textToShare)
                                        FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            logFile
                                        )
                                    }
                                }
                                uriResult.onSuccess { uri ->
                                    runCatching {
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(send, "Share job log"))
                                    }.onFailure {
                                        onNotify("Unable to share log file.", false)
                                    }
                                }.onFailure {
                                    onNotify("Unable to share log file.", false)
                                }
                            }
                        }
                    },
                    leadingIcon = Icons.Filled.Share,
                    variant = LiquidPillVariant.IconCircle,
                    enabled = state.logText.isNotEmpty(),
                    contentDescriptionText = stringResource(R.string.cd_share)
                )
            }

            LiquidSearchBar(
                query = state.logSearchQuery,
                onQueryChange = onLogSearchChange,
                placeholder = "Search inside log output...",
                testTag = "log_search_input"
            )

            if (state.logSearchQuery.isNotBlank()) {
                Text(
                    text = "${filteredLines.second} matching line(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.cyan,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }

            if (state.isLoadingLogs) {
                ShimmerListPlaceholder(count = 4, cardHeight = 80.dp)
            } else {
                val vScroll = rememberScrollState()
                val hScroll = rememberScrollState()
                GlassCard(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    backgroundColor = colors.bgBase.copy(alpha = 0.94f),
                    borderColor = colors.borderStrong,
                    contentPadding = 12.dp
                ) {
                    Text(
                        text = filteredLines.first.ifBlank {
                            if (state.logSearchQuery.isNotBlank()) "No lines match '${state.logSearchQuery}'."
                            else "No log output available for this job."
                        },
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
        return
    }

    val run = state.run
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
                    modifier = Modifier.testTag("run_detail_back")
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = run?.name ?: "Workflow Run",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$owner/$repo · #${run?.runNumber ?: run?.id ?: 0}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                }
            }
        }

        if (run != null) {
            item {
                val (badgeLabel, tone, icon, pulse) = resolveRunBadge(run.status, run.conclusion)
                GlassCard(contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(label = badgeLabel, tone = tone, icon = icon, pulse = pulse)
                            if (!run.headBranch.isNullOrBlank()) {
                                StatusPill(label = run.headBranch.take(16), tone = StatusTone.Info, icon = Icons.AutoMirrored.Filled.CallSplit)
                            }
                        }
                        Text(
                            text = GitHubRepository.formatRelativeTime(run.createdAt, nowMillis = nowMillis),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted
                        )
                    }
                    if (run.status == "in_progress") {
                        Spacer(modifier = Modifier.height(10.dp))
                        LiquidIndeterminateBar(height = 4.dp)
                    }
                    if (!run.displayTitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = run.displayTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (run.status == "in_progress" || run.status == "queued") {
                            LiquidPillButton(
                                text = "Cancel",
                                leadingIcon = Icons.Filled.Cancel,
                                variant = LiquidPillVariant.Danger,
                                loading = state.isMutating,
                                onClick = onCancelRun,
                                modifier = Modifier.weight(1f).testTag("cancel_run_button")
                            )
                        } else if (run.conclusion == "failure" || run.conclusion == "timed_out") {
                            LiquidPillButton(
                                text = "Re-run Failed",
                                leadingIcon = Icons.Filled.Refresh,
                                variant = LiquidPillVariant.Primary,
                                loading = state.isMutating,
                                onClick = onRerunFailed,
                                modifier = Modifier.weight(1f).testTag("rerun_failed_button")
                            )
                        }
                        LiquidPillButton(
                            text = "Delete Run",
                            leadingIcon = Icons.Filled.Delete,
                            variant = LiquidPillVariant.Danger,
                            enabled = !state.isMutating,
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.weight(1f).testTag("delete_run_button")
                        )
                    }
                }
            }
        }

        item {
            val isBackedOff = rateLimit.remaining <= SmartPollingPolicy.LOW_RATE_LIMIT_THRESHOLD
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Jobs Timeline (${state.jobs.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textSecondary
                    )
                    if (state.isAutoPolling) {
                        StatusPill(label = "LIVE", tone = StatusTone.Warning, pulse = true)
                    } else if (!autoRefreshEnabled && state.hasActiveItems) {
                        Text(
                            text = "Auto-refresh off",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted
                        )
                    }
                }
                if (isBackedOff && state.hasActiveItems) {
                    Text(
                        text = "Rate limit low (${rateLimit.remaining}) · polling backed off · resets ${GitHubErrorMapper.formatResetTime(rateLimit.resetEpochSeconds)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.warning
                    )
                }
            }
        }

        if (state.isLoadingJobs) {
            item { ShimmerListPlaceholder(count = 3, cardHeight = 96.dp) }
        } else if (state.jobs.isEmpty()) {
            item {
                EmptyStateGlassCard(
                    icon = Icons.Filled.Terminal,
                    title = "No jobs found",
                    subtitle = state.error?.userMessage ?: "Jobs appear once GitHub assigns a runner."
                )
            }
        } else {
            items(state.jobs, key = { it.id }) { job ->
                JobTimelineCard(
                    job = job,
                    nowMillis = nowMillis,
                    cachedJobLog = state.jobLogCache[job.id],
                    isLoadingPreview = state.loadingStepPreviewJobId == job.id,
                    onRequestPreviewLog = {
                        if (job.status == "completed") onLoadStepPreview(job.id)
                    },
                    onViewFullLogs = {
                        if (job.status == "completed") {
                            onOpenLogs(job)
                        } else {
                            onNotify("Logs available when job finishes", true)
                        }
                    },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }

    if (showDeleteConfirm && run != null) {
        ConfirmDestructiveDialog(
            title = "Delete Workflow Run?",
            message = "Permanently deletes run #${run.runNumber} (${run.name ?: "Workflow"}) from $owner/$repo.",
            confirmLabel = "Delete Run",
            isBusy = state.isMutating,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteRun()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun JobTimelineCard(
    job: JobDto,
    nowMillis: Long,
    cachedJobLog: String?,
    isLoadingPreview: Boolean,
    onRequestPreviewLog: () -> Unit,
    onViewFullLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    var expanded by remember { mutableStateOf(job.conclusion == "failure" || job.status == "in_progress") }
    val (badgeLabel, tone, icon, pulse) = resolveRunBadge(job.status, job.conclusion)

    GlassCard(modifier = modifier, contentPadding = 14.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GitDeckRadii.Sm))
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = job.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(label = badgeLabel, tone = tone, icon = icon, pulse = pulse)
                    Text(
                        text = GitHubRepository.formatDuration(job.startedAt, job.completedAt, nowMillis = nowMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                }
            }
            LiquidPillButton(
                text = "Logs",
                leadingIcon = Icons.Filled.Terminal,
                variant = LiquidPillVariant.Secondary,
                onClick = onViewFullLogs,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.testTag("job_logs_${job.id}")
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse steps" else "Expand steps",
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }

        if (job.status == "in_progress") {
            Spacer(modifier = Modifier.height(8.dp))
            LiquidIndeterminateBar(height = 3.dp)
        }

        AnimatedVisibility(visible = expanded && job.steps.isNotEmpty()) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                job.steps.forEachIndexed { idx, step ->
                    TimelineStepRow(
                        step = step,
                        jobCompleted = job.status == "completed",
                        nowMillis = nowMillis,
                        isLast = idx == job.steps.lastIndex,
                        cachedJobLog = cachedJobLog,
                        isLoadingPreview = isLoadingPreview,
                        onExpandPreview = onRequestPreviewLog
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineStepRow(
    step: JobStepDto,
    jobCompleted: Boolean,
    nowMillis: Long,
    isLast: Boolean,
    cachedJobLog: String?,
    isLoadingPreview: Boolean,
    onExpandPreview: () -> Unit
) {
    val colors = GitDeckTheme.colors
    var showStepLog by remember { mutableStateOf(false) }

    val stepColor = when {
        step.status == "in_progress" -> colors.warning
        step.conclusion == "success" -> colors.success
        step.conclusion == "failure" || step.conclusion == "timed_out" -> colors.danger
        step.conclusion == "skipped" -> colors.textMuted
        else -> colors.textSecondary
    }

    val snippet = remember(showStepLog, cachedJobLog, step.name) {
        if (!showStepLog || cachedJobLog.isNullOrBlank()) ""
        else GitHubRepository.extractStepLogSlice(cachedJobLog, step.name)
    }

    Row(modifier = Modifier.fillMaxWidth()) {
        // Stepper column (icon node + vertical connector)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(stepColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                when {
                    step.status == "in_progress" -> CircularProgressIndicator(
                        color = colors.warning,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(12.dp)
                    )
                    step.conclusion == "success" -> Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Success",
                        tint = colors.success,
                        modifier = Modifier.size(14.dp)
                    )
                    step.conclusion == "failure" || step.conclusion == "timed_out" -> Icon(
                        imageVector = Icons.Filled.Cancel,
                        contentDescription = "Failed",
                        tint = colors.danger,
                        modifier = Modifier.size(14.dp)
                    )
                    else -> Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = "Skipped",
                        tint = colors.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(if (showStepLog) 104.dp else 22.dp)
                        .background(colors.borderStrong.copy(alpha = 0.6f))
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f).padding(bottom = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GitDeckRadii.Sm))
                    .clickable {
                        showStepLog = !showStepLog
                        if (showStepLog && cachedJobLog == null) {
                            onExpandPreview()
                        }
                    }
                    .padding(vertical = 2.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = step.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (step.conclusion == "failure") FontWeight.SemiBold else FontWeight.Normal,
                    color = if (step.conclusion == "skipped") colors.textMuted else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = GitHubRepository.formatDuration(step.startedAt, step.completedAt, nowMillis = nowMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted
                )
            }

            AnimatedVisibility(visible = showStepLog) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(GitDeckRadii.Sm))
                        .background(colors.bgBase.copy(alpha = 0.9f))
                        .border(1.dp, colors.borderSubtle, RoundedCornerShape(GitDeckRadii.Sm))
                        .padding(8.dp)
                ) {
                    if (!jobCompleted) {
                        Text(
                            text = "Logs available when job finishes",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted
                        )
                    } else if (isLoadingPreview) {
                        LiquidIndeterminateBar(height = 3.dp)
                    } else {
                        Text(
                            text = snippet.ifBlank { "No matching preview lines for this step. Tap Logs for full output." },
                            style = MonoCodeStyle,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }
    }
}

private fun saveLogToDownloads(
    context: android.content.Context,
    job: JobDto,
    logText: String,
    onNotify: (String, Boolean) -> Unit
) {
    val fileName = "gitdeck_job_${job.id}.log"
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create Downloads entry.")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(logText.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Cannot write log stream.")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
                onNotify("Saved $fileName to Downloads", true)
            } catch (t: Throwable) {
                context.contentResolver.delete(uri, null, null)
                throw t
            }
        } else {
            val logDir = File(context.cacheDir, "logs").apply { mkdirs() }
            File(logDir, fileName).writeText(logText)
            onNotify("Saved to cache (use Share on Android 8–9)", true)
        }
    }.onFailure {
        onNotify("Failed saving log: ${it.message}", false)
    }
}
