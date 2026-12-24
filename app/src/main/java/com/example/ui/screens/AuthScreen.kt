package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.AmbientBackdrop
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidPillButton
import com.example.ui.components.LiquidPillVariant
import com.example.ui.components.LiquidTextField
import com.example.ui.components.StatusPill
import com.example.ui.components.StatusTone
import com.example.ui.state.AuthUiState
import com.example.ui.theme.GitDeckRadii
import com.example.ui.theme.GitDeckTheme

@Composable
fun AuthScreen(
    authState: AuthUiState,
    onSignIn: (String) -> Unit
) {
    val colors = GitDeckTheme.colors
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_auth_hero_1798142901833)
    } else null

    AmbientBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Hero banner card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(GitDeckRadii.Lg))
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(GitDeckRadii.Lg))
                ) {
                    AsyncImage(
                        model = R.drawable.img_auth_hero_1798142901833,
                        contentDescription = stringResource(R.string.cd_auth_hero),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, colors.bgBase.copy(alpha = 0.88f))
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(18.dp)
                    ) {
                        StatusPill(
                            label = "GITHUB REST API v3",
                            tone = StatusTone.Accent,
                            icon = Icons.Filled.Shield
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "GitDeck",
                            style = MaterialTheme.typography.displaySmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Monitor Actions CI, manage files, and extract APK artifacts from your phone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }

                // Token sign-in card
                GlassCard(contentPadding = 18.dp) {
                    Text(
                        text = "Connect with Personal Access Token",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Validated immediately via GET /user. Stored exclusively in Android EncryptedSharedPreferences.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    LiquidTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        placeholder = "ghp_... or github_pat_...",
                        label = "Personal Access Token",
                        leadingIcon = Icons.Filled.Key,
                        monospace = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (tokenInput.isNotBlank() && !authState.isValidating) {
                                    onSignIn(tokenInput)
                                }
                            }
                        ),
                        trailingContent = {
                            IconButton(
                                onClick = { showToken = !showToken },
                                modifier = Modifier.testTag("toggle_pat_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = stringResource(R.string.cd_visibility_toggle),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        testTag = "pat_input"
                    )

                    if (!authState.errorMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(GitDeckRadii.Md))
                                .background(colors.dangerSoft)
                                .border(1.dp, colors.danger.copy(alpha = 0.4f), RoundedCornerShape(GitDeckRadii.Md))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = authState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.danger
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    LiquidPillButton(
                        text = if (authState.isValidating) "Validating token..." else "Verify & Connect",
                        leadingIcon = Icons.Filled.Lock,
                        onClick = { onSignIn(tokenInput) },
                        enabled = tokenInput.isNotBlank(),
                        loading = authState.isValidating,
                        variant = LiquidPillVariant.Primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_connect_button")
                    )
                }

                // Required scopes guidance
                GlassCard(contentPadding = 16.dp) {
                    Text(
                        text = "Required PAT Scopes",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    ScopeGroupRow(
                        badge = "CLASSIC PAT",
                        tone = StatusTone.Violet,
                        scopes = "repo, workflow, delete_repo"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    ScopeGroupRow(
                        badge = "FINE-GRAINED",
                        tone = StatusTone.Info,
                        scopes = "Actions (R/W), Contents (R/W), Administration (R/W for create/delete), Metadata (R)"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(colors.successSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = colors.success,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Never logged, never sent in URLs, stripped on S3 redirects.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeGroupRow(
    badge: String,
    tone: StatusTone,
    scopes: String
) {
    val colors = GitDeckTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusPill(label = badge, tone = tone)
        Text(
            text = scopes,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
    }
}
