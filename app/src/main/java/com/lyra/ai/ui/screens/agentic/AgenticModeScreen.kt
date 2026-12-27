package com.lyra.ai.ui.screens.agentic

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.accessibility.LyraAccessibilityService
import com.lyra.ai.core.agentic.AgenticRunner
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun AgenticModeScreen(
    agenticRunner: AgenticRunner,
    onOpenAccessibilitySetup: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val state by agenticRunner.state.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    var goalInput by remember { mutableStateOf("") }
    var a11yConnected by remember { mutableStateOf(LyraAccessibilityService.isConnected()) }
    var overlayGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true
        )
    }

    LifecycleResumeEffect(Unit) {
        a11yConnected = LyraAccessibilityService.isConnected()
        overlayGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else true
        onPauseOrDispose {}
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Agentic Mode",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Multi-app Automation", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            "Har step SafetyGate approval se guzarta hai, 18s timeout lagta hai, aur floating overlay par Approve / Cancel / STOP milta hai.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background((if (a11yConnected) palette.success else palette.yellowBadge).copy(alpha = 0.16f))
                                    .border(1.dp, (if (a11yConnected) palette.success else palette.yellowBadge).copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (a11yConnected) "Accessibility: Ready" else "Accessibility: Off",
                                    color = if (a11yConnected) palette.success else palette.yellowBadge,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background((if (overlayGranted) palette.success else palette.yellowBadge).copy(alpha = 0.16f))
                                    .border(1.dp, (if (overlayGranted) palette.success else palette.yellowBadge).copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (overlayGranted) "Overlay: Ready" else "Overlay: Off",
                                    color = if (overlayGranted) palette.success else palette.yellowBadge,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        if (!overlayGranted) {
                            OutlinedNeumorphicButton(
                                text = "Allow floating overlay (Approve/STOP)",
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    runCatching { context.startActivity(intent) }.onFailure {
                                        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "agentic_allow_overlay"
                            )
                        }
                        OutlinedNeumorphicButton(
                            text = "Check Accessibility / Shizuku",
                            leadingIcon = Icons.Outlined.AccessibilityNew,
                            onClick = onOpenAccessibilitySetup,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "agentic_open_accessibility"
                        )
                    }
                }
            }

            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = goalInput,
                            onValueChange = { goalInput = it },
                            label = { Text("Multi-app goal likho") },
                            placeholder = { Text("e.g. YouTube kholo aur search me lofi likho") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("agentic_goal_input")
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GradientButton(
                                text = "Start",
                                leadingIcon = Icons.Rounded.PlayArrow,
                                enabled = goalInput.isNotBlank() && !state.running,
                                onClick = { agenticRunner.start(goalInput) },
                                modifier = Modifier.weight(1f),
                                testTag = "agentic_start_button"
                            )
                            if (state.running) {
                                Box(
                                    modifier = Modifier
                                        .height(50.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.error),
                                    contentAlignment = Alignment.Center
                                ) {
                                    androidx.compose.material3.TextButton(
                                        onClick = agenticRunner::stop,
                                        modifier = Modifier.testTag("agentic_stop_button")
                                    ) {
                                        Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("STOP", color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.running || state.summary.isNotBlank()) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (state.running) "Step ${state.currentStep}/${state.maxSteps}" else state.statusLine,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (state.running) palette.accentEnd else palette.textPrimary
                                )
                                Text(
                                    text = if (state.running) "${state.elapsedSec}s · timeout ${state.stepTimeoutRemainingSec}s" else "${state.elapsedSec}s",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                            Text(state.statusLine, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            if (state.summary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(state.summary, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                            }
                        }
                    }
                }
            }

            if (state.logs.isNotEmpty()) {
                item { SectionHeader("STEP LOG") }
                items(state.logs) { log ->
                    NeumorphicCard(cornerRadius = 14.dp, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (log.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (log.ok) palette.success else palette.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("#${log.step} · ${log.action}", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(log.result, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
