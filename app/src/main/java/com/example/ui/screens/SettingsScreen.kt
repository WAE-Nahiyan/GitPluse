package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.api.GitHubErrorMapper
import com.example.data.repository.RateLimitSnapshot
import com.example.data.security.TokenRedactor
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidTextField
import com.example.ui.components.SpringGlassDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.AuthUiState
import com.example.ui.theme.GitDeckTheme

@Composable
fun SettingsScreen(
    authState: AuthUiState,
    maskedToken: String,
    defaultRepo: String,
    refreshIntervalSec: Int,
    autoRefreshEnabled: Boolean,
    offlineCacheEnabled: Boolean,
    rateLimit: RateLimitSnapshot,
    onReplaceToken: (String, onDone: () -> Unit) -> Unit,
    onClearAuthError: () -> Unit = {},
    onSignOut: () -> Unit,
    onSaveDefaultRepo: (String) -> Unit,
    onChangeRefreshInterval: (Int) -> Unit,
    onToggleAutoRefresh: (Boolean) -> Unit,
    onToggleOfflineCache: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onRefreshRateLimit: () -> Unit
) {
    val colors = GitDeckTheme.colors
    var showReplaceDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var repoInput by remember(defaultRepo) { mutableStateOf(defaultRepo) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary
            )
        }

        // Account & Token card
        item {
            GlassCard(contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val avatarUrl = authState.user?.avatarUrl
                    if (!avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = stringResource(R.string.cd_user_avatar),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .border(1.dp, colors.accent.copy(alpha = 0.6f), CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = null,
                                tint = colors.accent
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = authState.user?.name ?: authState.user?.login ?: "GitHub Account",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "@${authState.user?.login ?: "connected"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.cyan
                        )
                    }
                    StatusPill(label = "ENCRYPTED", tone = StatusTone.Success, icon = Icons.Filled.Shield)
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Active PAT: ${TokenRedactor.redact(maskedToken).ifBlank { maskedToken }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LiquidPillButton(
                        text = "Replace Token",
                        leadingIcon = Icons.Filled.Key,
                        variant = LiquidPillVariant.Secondary,
                        onClick = {
                            onClearAuthError()
                            showReplaceDialog = true
                        },
                        modifier = Modifier.weight(1f).testTag("replace_token_button")
                    )
                    LiquidPillButton(
                        text = "Sign Out",
                        leadingIcon = Icons.AutoMirrored.Filled.Logout,
                        variant = LiquidPillVariant.Danger,
                        onClick = { showLogoutConfirm = true },
                        modifier = Modifier.weight(1f).testTag("sign_out_button")
                    )
                }
            }
        }

        // Rate limit card
        item {
            val fraction = if (rateLimit.limit > 0) rateLimit.remaining.toFloat() / rateLimit.limit else 1f
            GlassCard(contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Speed,
                            contentDescription = null,
                            tint = colors.cyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "API Rate Limit",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                    }
                    LiquidPillButton(
                        onClick = onRefreshRateLimit,
                        leadingIcon = Icons.Filled.Refresh,
                        variant = LiquidPillVariant.IconCircle,
                        contentDescriptionText = "Refresh rate limit",
                        modifier = Modifier.testTag("refresh_rate_limit_button")
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${rateLimit.remaining} / ${rateLimit.limit} remaining",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (fraction < 0.15f) colors.danger else colors.textPrimary
                    )
                    Text(
                        text = "Resets ${GitHubErrorMapper.formatResetTime(rateLimit.resetEpochSeconds)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(colors.bgBase)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction.coerceIn(0f, 1f))
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(listOf(colors.accent, colors.violet, colors.cyan))
                            )
                    )
                }
            }
        }

        // Default Repo & Polling Interval
        item {
            GlassCard(contentPadding = 16.dp) {
                Text(
                    text = "Workspace Defaults",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(12.dp))
                LiquidTextField(
                    value = repoInput,
                    onValueChange = { repoInput = it },
                    placeholder = "owner/repo",
                    label = "Default repository on launch",
                    monospace = true,
                    testTag = "default_repo_input"
                )
                Spacer(modifier = Modifier.height(10.dp))
                LiquidPillButton(
                    text = "Save Default Repo",
                    variant = LiquidPillVariant.Secondary,
                    onClick = { onSaveDefaultRepo(repoInput) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Auto-refresh active CI runs",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "On-demand polling only while Runs or Job Detail is visible and runs are queued or in progress. Uses ETag (304) and pauses in background.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    Switch(
                        checked = autoRefreshEnabled,
                        onCheckedChange = onToggleAutoRefresh,
                        colors = SwitchDefaults.colors(checkedTrackColor = colors.accent),
                        modifier = Modifier.testTag("auto_refresh_switch")
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Polling interval (active CI runs)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (autoRefreshEnabled) colors.textSecondary else colors.textMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 20, 30).forEach { sec ->
                        LiquidPillButton(
                            text = "${sec}s",
                            variant = LiquidPillVariant.Chip,
                            selected = refreshIntervalSec == sec,
                            enabled = autoRefreshEnabled,
                            onClick = { onChangeRefreshInterval(sec) }
                        )
                    }
                }
            }
        }

        // Cache settings
        item {
            GlassCard(contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline List Cache",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Cache last-fetched repos, runs, and artifacts locally with Room.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    Switch(
                        checked = offlineCacheEnabled,
                        onCheckedChange = onToggleOfflineCache,
                        colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                LiquidPillButton(
                    text = "Clear Cached Data",
                    leadingIcon = Icons.Filled.CleaningServices,
                    variant = LiquidPillVariant.Ghost,
                    onClick = onClearCache,
                    modifier = Modifier.fillMaxWidth().testTag("clear_cache_button")
                )
            }
        }

        // About & Scopes
        item {
            GlassCard(contentPadding = 16.dp) {
                Text(
                    text = "About GitDeck v1.0",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Native Kotlin + Jetpack Compose GitHub Actions companion. Uses GitHub REST API v3 directly with zero WebViews, zero background sync, and zero broad storage permissions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Classic PAT: repo, workflow, delete_repo\nFine-grained: Actions (R/W), Contents (R/W), Administration (R/W), Metadata (R)",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted
                )
            }
        }
    }

    if (showReplaceDialog) {
        var newPat by remember { mutableStateOf("") }
        SpringGlassDialog(
            onDismiss = {
                onClearAuthError()
                showReplaceDialog = false
            },
            title = "Replace Personal Access Token",
            subtitle = "Validated via GET /user before overwriting your encrypted token."
        ) {
            LiquidTextField(
                value = newPat,
                onValueChange = { newPat = it },
                placeholder = "ghp_... or github_pat_...",
                label = "New PAT",
                monospace = true,
                visualTransformation = PasswordVisualTransformation()
            )
            if (!authState.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = authState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.danger
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidPillButton(
                    text = "Cancel",
                    variant = LiquidPillVariant.Ghost,
                    enabled = !authState.isValidating,
                    onClick = {
                        onClearAuthError()
                        showReplaceDialog = false
                    },
                    modifier = Modifier.weight(1f)
                )
                LiquidPillButton(
                    text = if (authState.isValidating) "Checking..." else "Save",
                    variant = LiquidPillVariant.Primary,
                    enabled = newPat.isNotBlank(),
                    loading = authState.isValidating,
                    onClick = {
                        onReplaceToken(newPat) { showReplaceDialog = false }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showLogoutConfirm) {
        ConfirmDestructiveDialog(
            title = "Sign Out?",
            message = "This removes your GitHub PAT from EncryptedSharedPreferences on this device.",
            confirmLabel = "Sign Out",
            onConfirm = {
                showLogoutConfirm = false
                onSignOut()
            },
            onDismiss = { showLogoutConfirm = false }
        )
    }
}
