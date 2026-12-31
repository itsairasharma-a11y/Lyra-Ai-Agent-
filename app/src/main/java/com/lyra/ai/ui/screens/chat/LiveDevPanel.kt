package com.lyra.ai.ui.screens.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.coding.CodingUiState
import com.lyra.ai.core.coding.DevJobRecord
import com.lyra.ai.core.coding.DevMode
import com.lyra.ai.ui.components.LyraLoadChip
import com.lyra.ai.ui.components.PulsingStatusDot
import com.lyra.ai.ui.components.ShimmerLoadingBar
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun DevModeStrip(
    selectedMode: DevMode,
    termuxReady: Boolean,
    shizukuReady: Boolean,
    onSelectMode: (DevMode) -> Unit,
    onToggleDevPanel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DevMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val modeAccent = when (mode) {
                DevMode.BUILD -> palette.accentEnd
                DevMode.PLAN -> palette.accentPurple
                DevMode.AUTO -> palette.accentMint
            }
            val bgColor by animateColorAsState(
                targetValue = if (selected) modeAccent.copy(alpha = if (palette.isDark) 0.28f else 0.16f)
                else palette.cardSurface.copy(alpha = 0.72f),
                animationSpec = tween(220),
                label = "dev_mode_bg_${mode.name}"
            )
            val borderColor by animateColorAsState(
                targetValue = if (selected) modeAccent.copy(alpha = 0.85f)
                else palette.outline.copy(alpha = 0.35f),
                animationSpec = tween(220),
                label = "dev_mode_border_${mode.name}"
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .background(bgColor)
                    .border(
                        width = if (selected) 1.25.dp else 1.dp,
                        color = borderColor,
                        shape = RoundedCornerShape(50)
                    )
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("chat_dev_mode_${mode.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                    color = if (selected) modeAccent else palette.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Compact Termux/Shizuku status pill opening LiveDevPanel
        Row(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(palette.cardSurface.copy(alpha = 0.85f))
                .border(1.dp, palette.cardHighlight.copy(alpha = 0.32f), RoundedCornerShape(50))
                .clickable(onClick = onToggleDevPanel)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("chat_live_dev_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            StatusDot(active = termuxReady, activeColor = palette.success, inactiveColor = palette.yellowBadge)
            Text("T", fontSize = 10.sp, color = palette.textSecondary, fontWeight = FontWeight.Bold)
            StatusDot(active = shizukuReady, activeColor = palette.accentEnd, inactiveColor = palette.outline)
            Text("S", fontSize = 10.sp, color = palette.textSecondary, fontWeight = FontWeight.Bold)
            Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = "Toggle live dev panel",
                tint = palette.accentEnd,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
fun LiveDevPanel(
    codingState: CodingUiState,
    latestJob: DevJobRecord?,
    expanded: Boolean,
    lastBridgeCheck: String?,
    onToggleExpand: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRunTermuxCheck: () -> Unit,
    onRunShizukuCheck: () -> Unit,
    onDiscoverTools: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    val hasActivity = codingState.running ||
        codingState.goal.isNotBlank() ||
        codingState.liveOutput.isNotBlank() ||
        latestJob != null ||
        !lastBridgeCheck.isNullOrBlank()
    if (!expanded && !hasActivity) return

    val progressPct = codingState.progressPercent ?: latestJob?.progressPercent()
    val displayTitle = codingState.activeProject.ifBlank { latestJob?.project.orEmpty() }
        .ifBlank { "Workspace" }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.cardSurface.copy(alpha = 0.94f))
            .border(
                width = 1.dp,
                color = if (codingState.running) palette.accentEnd.copy(alpha = 0.55f)
                else palette.cardHighlight.copy(alpha = 0.35f),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("chat_live_dev_panel")
    ) {
        // Header row (always visible)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable(onClick = onToggleExpand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusDot(
                active = codingState.running && !codingState.paused,
                activeColor = palette.success,
                inactiveColor = when {
                    codingState.paused -> palette.yellowBadge
                    codingState.errorMessage != null -> palette.error
                    else -> palette.accentEnd
                }
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${codingState.devMode.label.uppercase()}${progressPct?.let { " · $it%" } ?: ""}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accentEnd
                    )
                }
                Text(
                    text = codingState.statusLine.ifBlank { latestJob?.currentStep.orEmpty() }
                        .ifBlank { lastBridgeCheck ?: "Ready" },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (codingState.running) {
                IconButton(
                    onClick = if (codingState.paused) onResume else onPause,
                    modifier = Modifier.testTag("dev_panel_pause_resume")
                ) {
                    Icon(
                        imageVector = if (codingState.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                        contentDescription = if (codingState.paused) "Resume task" else "Pause task",
                        tint = palette.accentEnd,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("dev_panel_cancel")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Stop,
                        contentDescription = "Cancel task",
                        tint = palette.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse dev panel" else "Expand dev panel",
                tint = palette.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }

        if (progressPct != null) {
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { (progressPct / 100f).coerceIn(0f, 1f) },
                color = palette.accentEnd,
                trackColor = palette.iconTile,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
        } else if (codingState.running && !codingState.paused) {
            Spacer(modifier = Modifier.height(6.dp))
            ShimmerLoadingBar(height = 3.5.dp)
        }

        AnimatedVisibility(
            visible = codingState.running && !codingState.paused,
            enter = fadeIn(tween(200)) + expandVertically(),
            exit = fadeOut(tween(180)) + shrinkVertically()
        ) {
            LyraLoadChip(
                label = codingState.statusLine.ifBlank { "Task chal raha hai" }.take(34),
                icon = Icons.Outlined.Build,
                accentStart = palette.accentStart,
                accentEnd = palette.accentMint,
                compact = true,
                modifier = Modifier.padding(top = 6.dp),
                testTag = "dev_panel_load_chip"
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Quick diagnostic controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PanelActionChip(
                        label = "Termux Test",
                        icon = Icons.Outlined.Terminal,
                        onClick = onRunTermuxCheck,
                        tag = "dev_panel_termux_test"
                    )
                    PanelActionChip(
                        label = "Tools Scan",
                        icon = Icons.Outlined.Build,
                        onClick = onDiscoverTools,
                        tag = "dev_panel_tools_scan"
                    )
                    PanelActionChip(
                        label = "Shizuku Check",
                        icon = Icons.Outlined.VerifiedUser,
                        onClick = onRunShizukuCheck,
                        tag = "dev_panel_shizuku_check"
                    )
                }

                // Metadata chips (Job ID, Current command, APK path)
                val jobId = codingState.activeJobId ?: latestJob?.id
                if (!jobId.isNullOrBlank() || codingState.currentCommand.isNotBlank()) {
                    Text(
                        text = buildString {
                            if (!jobId.isNullOrBlank()) append("Job: $jobId")
                            if (codingState.currentCommand.isNotBlank()) {
                                if (isNotEmpty()) append("  ·  ")
                                append("$ ${codingState.currentCommand.take(90)}")
                            }
                        },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Bridge check or diagnostic banner
                val diagText = codingState.lastDiagnostic?.formatSummary()
                    ?: lastBridgeCheck
                    ?: latestJob?.lastDiagnostic
                if (!diagText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                (if (codingState.lastDiagnostic != null) palette.error else palette.accentStart)
                                    .copy(alpha = 0.14f)
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = diagText,
                            fontSize = 11.sp,
                            color = palette.textPrimary
                        )
                    }
                }

                // Files & APK output
                val files = codingState.projectFiles.ifEmpty { latestJob?.generatedFiles.orEmpty() }
                if (files.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = "Project files",
                            tint = palette.accentEnd,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${files.size} files: ${files.take(6).joinToString(", ")}${if (files.size > 6) "…" else ""}",
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val apkList = codingState.apkPaths.ifEmpty { listOfNotNull(latestJob?.apkPath) }
                if (apkList.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Android,
                            contentDescription = "APK output",
                            tint = palette.success,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "APK: ${apkList.joinToString(", ")}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.success
                        )
                    }
                }

                // Scrollable live terminal output
                val logText = codingState.liveOutput.ifBlank { latestJob?.outputTail.orEmpty() }
                if (logText.isNotBlank()) {
                    val logScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp, max = 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .border(1.dp, palette.outline.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                            .padding(8.dp)
                            .verticalScroll(logScroll)
                    ) {
                        Text(
                            text = logText.takeLast(3500),
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary.copy(alpha = 0.92f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    tag: String
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.iconTile)
            .border(1.dp, palette.cardHighlight.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(14.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
    }
}

@Composable
private fun StatusDot(active: Boolean, activeColor: Color, inactiveColor: Color) {
    PulsingStatusDot(
        color = if (active) activeColor else inactiveColor,
        active = active,
        size = 6.5.dp
    )
}
