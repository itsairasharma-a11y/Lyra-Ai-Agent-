package com.lyra.ai.ui.screens.terminal

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.termux.TermuxFailureReason
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.theme.LyraThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TerminalScreen(
    viewModel: TerminalViewModel,
    onOpenMenu: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copiedNotice by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshStatus()
        onPauseOrDispose {}
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Terminal",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Outlined.History,
                    contentDescription = "Toggle history",
                    onClick = viewModel::toggleHistory
                )
                RoundIconButton(
                    icon = if (state.isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    contentDescription = "Toggle fullscreen",
                    onClick = viewModel::toggleFullscreen
                )
            }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = if (state.isFullscreen) 960.dp else 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live terminal prompt card
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF0B1024))
                        .border(1.dp, palette.accentStart.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = palette.success,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "lyra@termux \$ _",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF6EF7B0),
                                fontSize = 14.sp
                            )
                        }

                        if (state.logs.isEmpty()) {
                            Text(
                                text = "Abhi tak koi command nahi chali. LYRA jab Termux me kuch chalayegi, wo yahan live dikhega. Bolke dekho: 'mere liye ek calculator app bana do'.",
                                color = Color(0xFFA8B9E5),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            val latest = state.logs.first()
                            Text(
                                text = "$ ${latest.command}",
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF7AD7FF),
                                fontSize = 13.sp
                            )
                            if (latest.stdout.isNotBlank()) {
                                Text(
                                    text = latest.stdout.trim(),
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFE7EEFF),
                                    fontSize = 12.sp,
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                )
                            }
                            if (latest.stderr.isNotBlank() && latest.exitCode != 0) {
                                Text(
                                    text = latest.stderr.trim(),
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.error,
                                    fontSize = 12.sp
                                )
                            } else if (latest.stderr.isNotBlank() && !latest.stderr.trim().equals("Command exit code 0", ignoreCase = true)) {
                                Text(
                                    text = latest.stderr.trim(),
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.yellowBadge,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                text = "exit=${latest.exitCode} · ${latest.durationMs}ms",
                                fontFamily = FontFamily.Monospace,
                                color = if (latest.exitCode == 0) palette.success else palette.error,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // Guided fix card when setup incomplete or self-test failed
            val showFixCard = !state.status.termuxInstalled ||
                !state.status.hasRunCommandPermission ||
                (state.lastTest != null && state.lastTest?.ok == false)

            if (showFixCard && !state.isFullscreen) {
                item {
                    GuidedTermuxFixCard(
                        reason = when {
                            !state.status.termuxInstalled -> TermuxFailureReason.TERMUX_NOT_INSTALLED
                            !state.status.hasRunCommandPermission -> TermuxFailureReason.PERMISSION_NOT_GRANTED
                            else -> state.lastTest?.failureReason ?: TermuxFailureReason.NONE
                        },
                        message = state.lastTest?.message,
                        onOpenAppInfo = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        onCopySetup = {
                            clipboard.setText(AnnotatedString(TermuxBridge.SETUP_COMMAND))
                            copiedNotice = true
                        },
                        onOpenTermux = viewModel::openTermux
                    )
                }
            }

            // Action buttons row
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedNeumorphicButton(
                            text = if (copiedNotice) "Copied!" else "Copy setup command",
                            leadingIcon = Icons.Outlined.ContentCopy,
                            onClick = {
                                clipboard.setText(AnnotatedString(TermuxBridge.SETUP_COMMAND))
                                copiedNotice = true
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "termux_copy_setup_button"
                        )
                        OutlinedNeumorphicButton(
                            text = "Open Termux",
                            leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                            onClick = viewModel::openTermux,
                            testTag = "termux_open_button"
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GradientButton(
                            text = if (state.isTesting) "Running..." else "Test Bridge",
                            enabled = !state.isTesting,
                            onClick = viewModel::runSelfTest,
                            modifier = Modifier.weight(1f),
                            testTag = "termux_test_button"
                        )
                        OutlinedNeumorphicButton(
                            text = "Check Tools",
                            enabled = !state.isTesting,
                            onClick = viewModel::checkEnvironment,
                            testTag = "termux_check_tools_button"
                        )
                    }
                }
            }

            if (state.isTesting) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accentEnd)
                        Text("Termux se real-time response ka intezaar...", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (state.lastTest != null) {
                item {
                    val test = state.lastTest!!
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background((if (test.ok) palette.success else palette.error).copy(alpha = 0.16f))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (test.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (test.ok) palette.success else palette.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(test.message, color = palette.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Manual command runner (background or visible live Termux session)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedTextField(
                        value = state.commandInput,
                        onValueChange = viewModel::updateCommandInput,
                        placeholder = { Text("echo hello", fontFamily = FontFamily.Monospace) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("termux_cmd_input")
                    )
                    IconButton(
                        enabled = !state.isTesting && state.commandInput.isNotBlank(),
                        onClick = { viewModel.runManualCommand(liveInTermux = false) },
                        modifier = Modifier.testTag("termux_run_cmd_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Run command in background", tint = palette.accentEnd)
                    }
                    IconButton(
                        enabled = !state.isTesting && state.commandInput.isNotBlank(),
                        onClick = { viewModel.runManualCommand(liveInTermux = true) },
                        modifier = Modifier.testTag("termux_run_live_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Run command live in Termux window", tint = palette.success)
                    }
                }
            }

            // Command History
            if (state.showHistory && state.logs.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionHeader("HISTORY (${state.logs.size})")
                        IconButton(onClick = viewModel::clearLogs) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear history", tint = palette.textSecondary)
                        }
                    }
                }
                val df = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                items(state.logs, key = { it.id }) { log ->
                    NeumorphicCard(cornerRadius = 16.dp, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$ ${log.command}",
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.accentEnd,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${df.format(Date(log.timestamp))} · exit ${log.exitCode}",
                                    color = if (log.exitCode == 0) palette.success else palette.error,
                                    fontSize = 11.sp
                                )
                            }
                            if (log.stdout.isNotBlank()) {
                                Text(log.stdout.take(300), fontFamily = FontFamily.Monospace, color = palette.textPrimary, fontSize = 11.sp)
                            }
                            if (log.stderr.isNotBlank() && log.exitCode != 0) {
                                Text(log.stderr.take(240), fontFamily = FontFamily.Monospace, color = palette.error, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun GuidedTermuxFixCard(
    reason: TermuxFailureReason,
    message: String?,
    onOpenAppInfo: () -> Unit,
    onCopySetup: () -> Unit,
    onOpenTermux: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    val (title, fixText, actionLabel, action) = when (reason) {
        TermuxFailureReason.TERMUX_NOT_INSTALLED -> Quad(
            "Termux install nahi hai",
            "F-Droid ya GitHub releases se Termux aur Termux:API install karo (Play Store version outdated hai).",
            "Open Termux",
            onOpenTermux
        )
        TermuxFailureReason.API_NOT_INSTALLED -> Quad(
            "Termux:API missing ya setup adhoora",
            "F-Droid se Termux:API app install karo aur setup command copy karke Termux me 'pkg install -y termux-api' chalao.",
            "Copy setup command",
            onCopySetup
        )
        TermuxFailureReason.PERMISSION_NOT_GRANTED -> Quad(
            "RUN_COMMAND permission missing",
            "App Info → Permissions → 'Run commands in Termux environment' allow karo, ya Shizuku se auto-grant karo.",
            "Open App Info",
            onOpenAppInfo
        )
        TermuxFailureReason.ALLOW_EXTERNAL_APPS_DISABLED -> Quad(
            "allow-external-apps=true band hai",
            "Setup command copy karo aur Termux me paste karke Enter dabao.",
            "Copy setup command",
            onCopySetup
        )
        TermuxFailureReason.TERMUX_NEVER_OPENED -> Quad(
            "Termux bootstrap pending hai",
            "Termux app ko ek baar kholo taaki bootstrap setup poora ho jaye, phir dobara Test dabao.",
            "Open Termux",
            onOpenTermux
        )
        TermuxFailureReason.TIMEOUT -> Quad(
            "Termux response timeout",
            "Termux background me responsive nahi hua. Termux open karke allow-external-apps=true aur battery optimization check karo.",
            "Open Termux",
            onOpenTermux
        )
        TermuxFailureReason.COMMAND_FAILED -> Quad(
            "Command fail ho gaya",
            message ?: "Command non-zero exit code se fail hua. Terminal output check karo.",
            "Copy setup command",
            onCopySetup
        )
        TermuxFailureReason.NONE -> Quad(
            "Termux check needed",
            message ?: "Setup command copy karke Termux me chalao aur Test dabao.",
            "Copy setup command",
            onCopySetup
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.yellowBadge.copy(alpha = 0.14f))
            .border(1.dp, palette.yellowBadge.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.yellowBadge)
            Text(fixText, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            OutlinedNeumorphicButton(text = actionLabel, onClick = action)
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
