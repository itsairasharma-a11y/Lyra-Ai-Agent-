package com.lyra.ai.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.update.UpdateConfig
import com.lyra.ai.core.update.UpdateErrorHint
import com.lyra.ai.core.update.UpdateParserAndVerifier
import com.lyra.ai.core.update.UpdateSourceMode
import com.lyra.ai.core.update.UpdateUiState
import com.lyra.ai.core.update.VerificationStep
import com.lyra.ai.ui.theme.LyraThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeUpdateBanner(
    updateState: UpdateUiState,
    updateConfig: UpdateConfig,
    isSuppressed: Boolean,
    onOpenSheet: () -> Unit,
    onSnooze: () -> Unit,
    modifier: Modifier = Modifier
) {
    val now = System.currentTimeMillis()
    val bannerInfo: Triple<String, String, Int>? = when (updateState) {
        is UpdateUiState.Available -> if (
            UpdateParserAndVerifier.shouldShowBannerForVersion(updateConfig, updateState.manifest.versionCode, now)
        ) {
            Triple(
                "Update v${updateState.manifest.versionName} available",
                "Tap to view What's New & update safely",
                updateState.manifest.versionCode
            )
        } else null
        is UpdateUiState.ReadyToInstall -> Triple(
            "v${updateState.manifest.versionName} verified & ready",
            "Tap to install seamlessly without data loss",
            updateState.manifest.versionCode
        )
        is UpdateUiState.NeedsInstallPermission -> Triple(
            "v${updateState.manifest.versionName} almost ready",
            "Allow install permission to finish updating",
            updateState.manifest.versionCode
        )
        else -> null
    }

    AnimatedVisibility(
        visible = !isSuppressed && bannerInfo != null,
        enter = fadeIn() + slideInVertically(animationSpec = spring(dampingRatio = 0.78f)) { -it / 3 },
        exit = fadeOut(),
        modifier = modifier
    ) {
        val (title, subtitle, _) = bannerInfo ?: return@AnimatedVisibility
        val palette = LyraThemeTokens.palette
        NeumorphicCard(
            cornerRadius = 18.dp,
            contentPadding = 12.dp,
            onClick = onOpenSheet,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("home_update_banner")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            Brush.linearGradient(listOf(palette.accentStart, palette.accentEnd))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.cyanGlow,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onSnooze,
                    modifier = Modifier.testTag("home_update_banner_dismiss")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remind later",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsAppUpdatesSection(
    installedVersionName: String,
    installedVersionCode: Int,
    installedCertShort: String,
    installedCertFull: String,
    config: UpdateConfig,
    updateState: UpdateUiState,
    maskedToken: String?,
    onCheckNow: () -> Unit,
    onOpenSheet: () -> Unit,
    onOpenSourceConfig: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit
) {
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val lastCheckedLabel = remember(config.lastCheckAtMs) {
        if (config.lastCheckAtMs <= 0L) "Never checked"
        else SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(config.lastCheckAtMs))
    }

    val statusText = when (updateState) {
        is UpdateUiState.Idle -> "Ready · Last checked: $lastCheckedLabel"
        is UpdateUiState.Checking -> "Latest release check ho rahi hai..."
        is UpdateUiState.UpToDate -> "Up to date · Checked $lastCheckedLabel"
        is UpdateUiState.Available -> "Update v${updateState.manifest.versionName} available!"
        is UpdateUiState.Downloading -> "Downloading v${updateState.manifest.versionName} (${(updateState.progress * 100).toInt()}%)"
        is UpdateUiState.Paused -> "Paused v${updateState.manifest.versionName} (${(updateState.progress * 100).toInt()}%)"
        is UpdateUiState.Verifying -> "Verifying v${updateState.manifest.versionName}..."
        is UpdateUiState.NeedsInstallPermission -> "Permission chahiye — tap to finish"
        is UpdateUiState.ReadyToInstall -> "Ready to install v${updateState.manifest.versionName}"
        is UpdateUiState.Error -> updateState.title
    }
    val statusColor = when (updateState) {
        is UpdateUiState.Available, is UpdateUiState.ReadyToInstall -> palette.cyanGlow
        is UpdateUiState.UpToDate -> palette.success
        is UpdateUiState.Error -> palette.error
        is UpdateUiState.NeedsInstallPermission -> palette.yellowBadge
        else -> palette.textSecondary
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconTile(icon = Icons.Outlined.SystemUpdate, selected = false)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "LYRA AI v$installedVersionName",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Build $installedVersionCode · $statusText",
                            style = MaterialTheme.typography.bodyMedium,
                            color = statusColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (updateState is UpdateUiState.Checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = palette.cyanGlow
                        )
                    }
                }

                // Signature fingerprint & source chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.iconTile)
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("LYRA Cert SHA-256", installedCertFull))
                                Toast.makeText(context, "Signing cert SHA-256 copied", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("settings_copy_cert_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = "Copy signing key", tint = palette.accentMint, modifier = Modifier.size(15.dp))
                        Text(
                            text = installedCertShort.ifBlank { "No cert" },
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.iconTile)
                            .clickable(onClick = onOpenSourceConfig)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("settings_update_source_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (config.sourceMode == UpdateSourceMode.PRIVATE_GITHUB) Icons.Outlined.Lock else Icons.Outlined.Public,
                            contentDescription = "Configure source",
                            tint = palette.accentEnd,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = when (config.sourceMode) {
                                UpdateSourceMode.PUBLIC_GITHUB -> "Public Repo"
                                UpdateSourceMode.PRIVATE_GITHUB -> if (maskedToken != null) "Private ✓" else "Add Token"
                                UpdateSourceMode.CUSTOM_URL -> "Custom URL"
                            },
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Outlined.Settings, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
                    }
                }

                // Primary action buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val hasActionableUpdate = updateState is UpdateUiState.Available ||
                        updateState is UpdateUiState.Downloading ||
                        updateState is UpdateUiState.Paused ||
                        updateState is UpdateUiState.Verifying ||
                        updateState is UpdateUiState.NeedsInstallPermission ||
                        updateState is UpdateUiState.ReadyToInstall ||
                        updateState is UpdateUiState.Error

                    GradientButton(
                        text = when (updateState) {
                            is UpdateUiState.Error -> "Retry Check"
                            is UpdateUiState.Available,
                            is UpdateUiState.Downloading,
                            is UpdateUiState.Paused,
                            is UpdateUiState.Verifying,
                            is UpdateUiState.NeedsInstallPermission,
                            is UpdateUiState.ReadyToInstall -> "View Update"
                            else -> "Check Now"
                        },
                        leadingIcon = when (updateState) {
                            is UpdateUiState.Error -> Icons.Outlined.Refresh
                            is UpdateUiState.Available,
                            is UpdateUiState.Downloading,
                            is UpdateUiState.Paused,
                            is UpdateUiState.Verifying,
                            is UpdateUiState.NeedsInstallPermission,
                            is UpdateUiState.ReadyToInstall -> Icons.Rounded.Download
                            else -> Icons.Outlined.Refresh
                        },
                        enabled = updateState !is UpdateUiState.Checking,
                        onClick = {
                            if (hasActionableUpdate && updateState !is UpdateUiState.Error) onOpenSheet()
                            else onCheckNow()
                        },
                        testTag = "settings_check_updates_button",
                        modifier = Modifier.weight(1f)
                    )
                    if (hasActionableUpdate && updateState !is UpdateUiState.Error) {
                        OutlinedNeumorphicButton(
                            text = "Recheck",
                            onClick = onCheckNow,
                            testTag = "settings_recheck_updates_button"
                        )
                    } else if (updateState is UpdateUiState.Error) {
                        OutlinedNeumorphicButton(
                            text = "Details",
                            onClick = onOpenSheet,
                            testTag = "settings_update_error_details_button"
                        )
                    }
                }
            }
        }

        ToggleRow(
            title = "Auto-check updates daily",
            subtitle = "Silent check har 24 ghante me (Live call ya build ke beech disturb nahi karega)",
            checked = config.autoCheckEnabled,
            onCheckedChange = onToggleAutoCheck,
            icon = Icons.Outlined.Refresh,
            testTag = "settings_update_auto_check_toggle"
        )
        ToggleRow(
            title = "Download on Wi-Fi only",
            subtitle = "Mobile data bachane ke liye update download sirf Wi-Fi par",
            checked = config.wifiOnly,
            onCheckedChange = onToggleWifiOnly,
            icon = Icons.Outlined.Wifi,
            testTag = "settings_update_wifi_only_toggle"
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateBottomSheet(
    installedVersionName: String,
    installedVersionCode: Int,
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onStartDownload: (com.lyra.ai.core.update.UpdateManifest) -> Unit,
    onPauseDownload: () -> Unit,
    onCancelDownload: (com.lyra.ai.core.update.UpdateManifest) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onInstallNow: (java.io.File) -> Unit,
    onSkipVersion: (Int) -> Unit,
    onSnooze: () -> Unit,
    onRetryCheck: () -> Unit,
    onOpenSourceConfig: () -> Unit,
    onDismissError: () -> Unit,
    onDownloadOnMobileData: (com.lyra.ai.core.update.UpdateManifest) -> Unit = onStartDownload,
    onOpenInBrowser: (String) -> Unit = {}
) {
    val palette = LyraThemeTokens.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.cardSurface,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (state) {
                is UpdateUiState.Available -> {
                    val m = state.manifest
                    UpdateHeaderPill(
                        title = "Naya Update Available",
                        versionJump = "v$installedVersionName → v${m.versionName}",
                        subtitle = buildString {
                            append("Build ${m.versionCode}")
                            if (m.sizeBytes > 0L) append(" · ${UpdateParserAndVerifier.formatBytes(m.sizeBytes)}")
                            append(" · ${m.channel.replaceFirstChar { it.uppercase() }}")
                        }
                    )

                    // Pre-download signature compatibility indicator
                    val sigColor = when (state.preflightSignatureMatch) {
                        true -> palette.success
                        false -> palette.error
                        null -> palette.yellowBadge
                    }
                    val sigText = when (state.preflightSignatureMatch) {
                        true -> "Same signing key (${state.installedCertShort}) — data-safe in-place update"
                        false -> "Different signing key! Installed: ${state.installedCertShort} · APK: ${state.apkCertShort}. Direct update fail hoga."
                        null -> "Signing key will be verified after download before installing."
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(sigColor.copy(alpha = 0.14f))
                            .border(1.dp, sigColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = when (state.preflightSignatureMatch) {
                                true -> Icons.Rounded.VerifiedUser
                                false -> Icons.Rounded.WarningAmber
                                null -> Icons.Rounded.Security
                            },
                            contentDescription = null,
                            tint = sigColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(sigText, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    }

                    // Release notes card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.insetCircle)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("WHAT'S NEW", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), color = palette.cyanGlow)
                        Text(
                            text = m.releaseNotes.ifBlank { "Performance improvements, stability fixes, and latest features." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textPrimary
                        )
                    }

                    GradientButton(
                        text = if (state.preflightSignatureMatch == false) "Direct Update Blocked (Key Mismatch)" else "Update Now",
                        leadingIcon = Icons.Rounded.Download,
                        enabled = state.preflightSignatureMatch != false,
                        onClick = { onStartDownload(m) },
                        testTag = "update_sheet_download_button",
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (state.preflightSignatureMatch == false) {
                        Text(
                            text = "Agar aap GitHub release build par switch karna chahte ho toh pehle browser se download karo (data backup ke baad purana app uninstall karke install karna hoga).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        OutlinedNeumorphicButton(
                            text = "Open APK in Browser",
                            leadingIcon = Icons.Outlined.Public,
                            onClick = { onOpenInBrowser(m.apkUrl) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "update_sheet_open_browser_button"
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = { onSnooze(); onDismiss() },
                            modifier = Modifier.testTag("update_sheet_remind_later")
                        ) {
                            Text("Remind Later", color = palette.textSecondary)
                        }
                        TextButton(
                            onClick = { onSkipVersion(m.versionCode); onDismiss() },
                            modifier = Modifier.testTag("update_sheet_skip_version")
                        ) {
                            Text("Skip v${m.versionName}", color = palette.textSecondary)
                        }
                    }
                }

                is UpdateUiState.Downloading -> {
                    val m = state.manifest
                    val pct = (state.progress * 100).toInt()
                    UpdateHeaderPill(
                        title = "Downloading Update",
                        versionJump = "v${m.versionName} · $pct%",
                        subtitle = "${UpdateParserAndVerifier.formatBytes(state.bytesDone)} / ${UpdateParserAndVerifier.formatBytes(state.totalBytes)}"
                    )
                    LinearProgressIndicator(
                        progress = { state.progress },
                        color = palette.accentEnd,
                        trackColor = palette.insetCircle,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (state.speedBytesPerSec > 0L) "${UpdateParserAndVerifier.formatBytes(state.speedBytesPerSec)}/s" else "Connecting...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.cyanGlow
                        )
                        Text(
                            text = UpdateParserAndVerifier.formatEta(state.etaSeconds),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedNeumorphicButton(
                            text = "Pause",
                            leadingIcon = Icons.Rounded.Pause,
                            onClick = onPauseDownload,
                            modifier = Modifier.weight(1f),
                            testTag = "update_sheet_pause_button"
                        )
                        OutlinedNeumorphicButton(
                            text = "Cancel",
                            onClick = { onCancelDownload(m) },
                            modifier = Modifier.weight(1f),
                            testTag = "update_sheet_cancel_button"
                        )
                    }
                }

                is UpdateUiState.Paused -> {
                    val m = state.manifest
                    UpdateHeaderPill(
                        title = "Download Paused",
                        versionJump = "v${m.versionName} · ${(state.progress * 100).toInt()}%",
                        subtitle = "${UpdateParserAndVerifier.formatBytes(state.bytesDone)} / ${UpdateParserAndVerifier.formatBytes(state.totalBytes)}"
                    )
                    LinearProgressIndicator(
                        progress = { state.progress },
                        color = palette.yellowBadge,
                        trackColor = palette.insetCircle,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GradientButton(
                            text = "Resume",
                            leadingIcon = Icons.Rounded.PlayArrow,
                            onClick = { onStartDownload(m) },
                            modifier = Modifier.weight(1f),
                            testTag = "update_sheet_resume_button"
                        )
                        OutlinedNeumorphicButton(
                            text = "Cancel",
                            onClick = { onCancelDownload(m) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is UpdateUiState.Verifying -> {
                    UpdateHeaderPill(
                        title = "Verifying APK Security",
                        versionJump = "v${state.manifest.versionName}",
                        subtitle = "4-Gate Integrity & Signature Check"
                    )
                    VerificationStep.entries.forEach { step ->
                        val isDone = state.completedSteps.contains(step)
                        val isCurrent = state.step == step
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.insetCircle)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when {
                                isDone -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(18.dp))
                                isCurrent -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.cyanGlow)
                                else -> Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(palette.outline))
                            }
                            Text(step.label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                        }
                    }
                }

                is UpdateUiState.NeedsInstallPermission -> {
                    UpdateHeaderPill(
                        title = "Verified — 1 Step Left",
                        versionJump = "v${state.manifest.versionName}",
                        subtitle = "All security checks passed (${state.report.installedCertShort})"
                    )
                    Text(
                        text = "Android security ke liye ek baar 'Install unknown apps' allow karna hoga. Toggle ON karke wapas aate hi install ready ho jayega.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    GradientButton(
                        text = "Allow Install Permission",
                        leadingIcon = Icons.Rounded.Security,
                        onClick = onOpenPermissionSettings,
                        testTag = "update_sheet_allow_permission_button",
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is UpdateUiState.ReadyToInstall -> {
                    UpdateHeaderPill(
                        title = "Ready to Install",
                        versionJump = "v$installedVersionName → v${state.manifest.versionName}",
                        subtitle = "Signature matched · Zero data loss"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.success.copy(alpha = 0.14f))
                            .border(1.dp, palette.success.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("✓ File size & archive verified", color = palette.success, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (state.report.sha256Skipped) "• SHA-256 not provided by older release" else "✓ SHA-256 checksum verified (${state.report.computedSha256Short})",
                            color = palette.textPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("✓ Signing certificate matches (${state.report.installedCertShort})", color = palette.success, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                    GradientButton(
                        text = "Install Now",
                        leadingIcon = Icons.Rounded.CheckCircle,
                        onClick = { onInstallNow(state.apkFile) },
                        testTag = "update_sheet_install_button",
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is UpdateUiState.Error -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = palette.error, modifier = Modifier.size(28.dp))
                        Text(state.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold), color = palette.textPrimary)
                    }
                    Text(state.message, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.hint == UpdateErrorHint.WIFI_ONLY && state.manifest != null) {
                            GradientButton(
                                text = "Use Mobile Data",
                                leadingIcon = Icons.Rounded.Download,
                                onClick = { onDownloadOnMobileData(state.manifest) },
                                modifier = Modifier.weight(1f),
                                testTag = "update_sheet_use_mobile_data_button"
                            )
                        } else if (state.hint == UpdateErrorHint.CONFIGURE_SOURCE) {
                            GradientButton(
                                text = "Configure Source",
                                onClick = { onDismiss(); onOpenSourceConfig() },
                                modifier = Modifier.weight(1f)
                            )
                        } else if (state.retryable) {
                            GradientButton(
                                text = "Retry",
                                onClick = {
                                    val m = state.manifest
                                    if (m != null) onStartDownload(m) else onRetryCheck()
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "update_sheet_retry_button"
                            )
                        } else if (state.manifest != null && UpdateParserAndVerifier.isValidHttpsUrl(state.manifest.apkUrl)) {
                            OutlinedNeumorphicButton(
                                text = "Open Browser",
                                leadingIcon = Icons.Outlined.Public,
                                onClick = { onOpenInBrowser(state.manifest.apkUrl) },
                                modifier = Modifier.weight(1f),
                                testTag = "update_sheet_error_browser_button"
                            )
                        }
                        OutlinedNeumorphicButton(
                            text = "Close",
                            onClick = { onDismissError(); onDismiss() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is UpdateUiState.UpToDate -> {
                    UpdateHeaderPill(
                        title = "You're Up to Date",
                        versionJump = "v$installedVersionName",
                        subtitle = "Build $installedVersionCode · Latest version installed"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.success.copy(alpha = 0.14f))
                            .border(1.dp, palette.success.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(20.dp))
                        Text(
                            text = "Koi naya release available nahi hai. Tum already latest LYRA AI build par ho.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textPrimary
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GradientButton(
                            text = "Check Again",
                            leadingIcon = Icons.Outlined.Refresh,
                            onClick = onRetryCheck,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedNeumorphicButton(
                            text = "Close",
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                else -> {
                    UpdateHeaderPill(
                        title = "App Updates",
                        versionJump = "v$installedVersionName",
                        subtitle = "Build $installedVersionCode"
                    )
                    GradientButton(
                        text = "Check for Updates",
                        leadingIcon = Icons.Outlined.Refresh,
                        onClick = onRetryCheck,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateHeaderPill(title: String, versionJump: String, subtitle: String) {
    val palette = LyraThemeTokens.palette
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
            color = palette.textPrimary
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            YellowBadge(text = versionJump)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun UpdateSourceConfigDialog(
    config: UpdateConfig,
    maskedToken: String?,
    onDismiss: () -> Unit,
    onSave: (UpdateSourceMode, String, String, String?) -> Unit,
    onClearToken: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    var selectedMode by remember { mutableStateOf(config.sourceMode) }
    var repoInput by remember { mutableStateOf(config.githubRepo) }
    var customUrlInput by remember { mutableStateOf(config.customManifestUrl) }
    var tokenInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        title = { Text("Update Source", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Koi bhi token APK ke andar hardcoded nahi hai. Private repo ke liye read-only token AndroidKeyStore me encrypted save hota hai.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                UpdateSourceMode.entries.forEach { mode ->
                    val selected = selectedMode == mode
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) palette.accentStart.copy(alpha = 0.25f) else palette.insetCircle)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) palette.accentEnd else palette.outline.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { selectedMode = mode }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("update_source_mode_${mode.name.lowercase()}")
                    ) {
                        Column {
                            Text(mode.label, color = if (selected) palette.cyanGlow else palette.textPrimary, fontWeight = FontWeight.Bold)
                            Text(mode.subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }

                if (selectedMode != UpdateSourceMode.CUSTOM_URL) {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        label = { Text("GitHub repo (owner/repo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("update_source_repo_input")
                    )
                }

                if (selectedMode == UpdateSourceMode.PRIVATE_GITHUB) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Read-only GitHub PAT (Contents: Read)") },
                        placeholder = { Text(if (maskedToken != null) "Saved: $maskedToken" else "github_pat_...") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("update_source_token_input")
                    )
                    if (maskedToken != null) {
                        TextButton(onClick = onClearToken) {
                            Text("Clear saved token ($maskedToken)", color = palette.error)
                        }
                    }
                }

                if (selectedMode == UpdateSourceMode.CUSTOM_URL) {
                    OutlinedTextField(
                        value = customUrlInput,
                        onValueChange = { customUrlInput = it },
                        label = { Text("HTTPS update.json URL") },
                        placeholder = { Text("https://example.com/update.json") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("update_source_url_input")
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textSecondary)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val tokenOverride = if (selectedMode == UpdateSourceMode.PRIVATE_GITHUB && tokenInput.isNotBlank()) {
                        tokenInput.trim()
                    } else null
                    val cleanRepo = UpdateParserAndVerifier.normalizeGithubRepo(repoInput)
                    onSave(selectedMode, cleanRepo, customUrlInput.trim(), tokenOverride)
                    onDismiss()
                },
                modifier = Modifier.testTag("update_source_save_button")
            ) {
                Text("Save & Check", color = palette.accentEnd, fontWeight = FontWeight.Bold)
            }
        }
    )
}
