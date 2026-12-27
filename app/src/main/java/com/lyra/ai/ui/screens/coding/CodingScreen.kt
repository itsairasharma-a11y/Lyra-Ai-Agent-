package com.lyra.ai.ui.screens.coding

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.lyra.ai.core.coding.CodingAssistant
import com.lyra.ai.core.coding.CodingStepStatus
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.launch

@Composable
fun CodingScreen(
    codingAssistant: CodingAssistant,
    termuxBridge: TermuxBridge,
    prefsRepo: PreferencesRepository,
    onOpenMenu: () -> Unit,
    onOpenTerminal: () -> Unit
) {
    BackHandler { onOpenMenu() }

    val state by codingAssistant.state.collectAsStateWithLifecycle()
    val prefs by prefsRepo.prefsFlow.collectAsStateWithLifecycle(initialValue = UserPrefs())
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var projectInput by remember(state.activeProject) { mutableStateOf(state.activeProject) }
    var goalInput by remember { mutableStateOf("") }
    var termuxInstalled by remember { mutableStateOf(termuxBridge.isTermuxInstalled()) }
    var hasRunPerm by remember { mutableStateOf(termuxBridge.hasRunCommandPermission()) }
    var copiedNotice by remember { mutableStateOf(false) }
    var showLocalhostPreview by remember { mutableStateOf(false) }
    var previewPort by remember { mutableStateOf("8080") }

    LifecycleResumeEffect(Unit) {
        termuxInstalled = termuxBridge.isTermuxInstalled()
        hasRunPerm = termuxBridge.hasRunCommandPermission()
        if (termuxInstalled && hasRunPerm) {
            codingAssistant.refreshProjects()
        }
        onPauseOrDispose {}
    }

    LaunchedEffect(Unit) {
        if (termuxInstalled && hasRunPerm) {
            codingAssistant.refreshProjects()
        }
    }

    val termuxReady = termuxInstalled && hasRunPerm

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "AI Dev Studio",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "Refresh projects & Termux tools",
                    onClick = {
                        termuxInstalled = termuxBridge.isTermuxInstalled()
                        hasRunPerm = termuxBridge.hasRunCommandPermission()
                        codingAssistant.refreshProjects()
                        if (termuxInstalled && hasRunPerm) codingAssistant.probeEnvironment()
                    }
                )
                RoundIconButton(
                    icon = Icons.Outlined.Terminal,
                    contentDescription = "Open Terminal",
                    onClick = onOpenTerminal
                )
            }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 700.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Termux Readiness & Env Card
            item {
                val statusColor = if (termuxReady) palette.success else palette.yellowBadge
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (termuxReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                    contentDescription = if (termuxReady) "Termux ready" else "Termux setup needed",
                                    tint = statusColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = if (termuxReady) "Termux Real Execution Ready" else "Termux Setup Zaroori Hai",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = statusColor
                                )
                            }
                            if (state.isProbingEnv) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accentEnd)
                            }
                        }

                        Text(
                            text = if (termuxReady) {
                                state.envReport?.let { report ->
                                    val installedTools = report.tools.filterValues { it }.keys.sorted()
                                    if (installedTools.isNotEmpty()) {
                                        "Tools: ${installedTools.joinToString(", ")} · Workspace: ~/lyra-workspace/"
                                    } else report.rawSummary
                                } ?: "Workspace: ~/lyra-workspace/ · Missing packages agent khud pkg install -y se daal sakta hai."
                            } else if (!termuxInstalled) {
                                "F-Droid ya GitHub se Termux install karo, ek baar kholo, phir setup command paste karo."
                            } else {
                                "RUN_COMMAND permission missing hai. App Info → Permissions me allow karo ya Shizuku se grant karo."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )

                        if (!termuxReady) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (termuxInstalled && !hasRunPerm) {
                                    OutlinedNeumorphicButton(
                                        text = "App Info",
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.parse("package:${context.packageName}")
                                            }
                                            runCatching { context.startActivity(intent) }
                                        },
                                        modifier = Modifier.weight(1f),
                                        testTag = "coding_app_info_button"
                                    )
                                }
                                OutlinedNeumorphicButton(
                                    text = if (copiedNotice) "Copied!" else "Copy Setup",
                                    leadingIcon = Icons.Outlined.ContentCopy,
                                    onClick = {
                                        clipboard.setText(AnnotatedString(TermuxBridge.SETUP_COMMAND))
                                        copiedNotice = true
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "coding_copy_setup_button"
                                )
                                OutlinedNeumorphicButton(
                                    text = "Open Termux",
                                    leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    onClick = { termuxBridge.openTermuxApp() },
                                    testTag = "coding_open_termux_button"
                                )
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedNeumorphicButton(
                                    text = if (state.isProbingEnv) "Scanning..." else "Scan Tools",
                                    onClick = codingAssistant::probeEnvironment,
                                    modifier = Modifier.weight(1f),
                                    testTag = "coding_scan_tools_button"
                                )
                                OutlinedNeumorphicButton(
                                    text = "Open in Termux",
                                    leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    onClick = codingAssistant::openProjectInTermux,
                                    modifier = Modifier.weight(1f),
                                    testTag = "coding_launch_project_termux"
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedNeumorphicButton(
                                    text = "Undo Git",
                                    enabled = !state.running && state.activeProject.isNotBlank(),
                                    onClick = codingAssistant::rollbackLastCheckpoint,
                                    modifier = Modifier.weight(1f),
                                    testTag = "coding_git_undo_button"
                                )
                                OutlinedNeumorphicButton(
                                    text = "Preview localhost",
                                    onClick = { showLocalhostPreview = true },
                                    modifier = Modifier.weight(1f),
                                    testTag = "coding_preview_localhost_button"
                                )
                            }
                        }
                    }
                }
            }

            // Existing projects strip
            if (state.projects.isNotEmpty()) {
                item { SectionHeader("PROJECTS (${state.projects.size})") }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.projects.forEach { proj ->
                            val selected = state.activeProject == proj
                            Row(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) palette.accentStart else palette.cardSurface)
                                    .border(1.dp, if (selected) palette.accentEnd else palette.outline.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                    .clickable {
                                        codingAssistant.selectProject(proj)
                                        projectInput = proj
                                    }
                                    .padding(horizontal = 12.dp)
                                    .testTag("coding_project_$proj"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = if (selected) Color.White else palette.accentEnd,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = proj,
                                    color = if (selected) Color.White else palette.textPrimary,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            item { SectionHeader("AUTONOMOUS TASK") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = projectInput,
                            onValueChange = { projectInput = it },
                            label = { Text("Project folder (optional)") },
                            placeholder = { Text("my-app") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("coding_project_input")
                        )
                        OutlinedTextField(
                            value = goalInput,
                            onValueChange = { goalInput = it },
                            label = { Text("Kya banana, run ya fix karna hai?") },
                            placeholder = { Text("Ek full-stack notes web app banao, test karo aur live Termux me chalao") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("coding_goal_input")
                        )

                        // Quick starter chips
                        if (goalInput.isBlank() && !state.running) {
                            val starters = listOf(
                                "Web App" to "Ek modern responsive web calculator & converter app (HTML/CSS/JS) banao, verify karo aur Termux me live server chalao",
                                "Python API" to "FastAPI ya Flask se ek REST Todo API SQLite ke saath banao, pytest/curl se test karke verify karo",
                                "CLI Tool" to "Python me ek smart file organizer & system stats CLI tool banao aur run karke test karo",
                                "Node Server" to "Node.js Express se real-time JSON notes server banao, npm install aur curl smoke test karo"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                starters.forEach { (label, promptText) ->
                                    Box(
                                        modifier = Modifier
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.accentStart.copy(alpha = 0.14f))
                                            .border(1.dp, palette.accentEnd.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                            .clickable { goalInput = promptText }
                                            .padding(horizontal = 12.dp)
                                            .testTag("coding_starter_${label.lowercase().replace(" ", "_")}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(16.dp))
                                            Text(label, color = palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }

                        // Autonomous Mode toggle (persisted)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Autonomous Mode (No Prompts)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Safe workspace edits & dev commands khud chalenge (su, rm -rf /, curl|sh hamesha blocked).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                            Switch(
                                checked = prefs.trustWorkspaceCommands,
                                onCheckedChange = { checked ->
                                    scope.launch { prefsRepo.setTrustWorkspaceCommands(checked) }
                                },
                                modifier = Modifier.testTag("coding_autonomous_switch")
                            )
                        }

                        // Live visible Termux toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Live in Termux Window",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "ON karne par commands seedha visible Termux session me live chalengi.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                            Switch(
                                checked = state.liveInTermux,
                                onCheckedChange = codingAssistant::setLiveInTermux,
                                modifier = Modifier.testTag("coding_live_termux_switch")
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GradientButton(
                                text = if (state.running) "Working..." else "Build in Termux",
                                leadingIcon = Icons.Rounded.PlayArrow,
                                enabled = goalInput.isNotBlank() && !state.running,
                                onClick = {
                                    codingAssistant.startTask(
                                        goal = goalInput,
                                        projectNameOverride = projectInput,
                                        liveInTermux = state.liveInTermux
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "coding_start_button"
                            )
                            if (state.running) {
                                Box(
                                    modifier = Modifier
                                        .height(50.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.error),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(
                                        onClick = codingAssistant::stop,
                                        modifier = Modifier.testTag("coding_stop_button")
                                    ) {
                                        Icon(Icons.Rounded.Stop, contentDescription = "Stop coding task", tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("STOP", color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live status & progress
            if (state.running || state.summary.isNotBlank() || state.errorMessage != null) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (state.running) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accentEnd)
                                    }
                                    Text(
                                        text = if (state.running) "Step ${state.currentStep}/${state.maxSteps}" else state.statusLine,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (state.errorMessage != null) palette.error else palette.textPrimary
                                    )
                                }
                                if (state.activeProject.isNotBlank()) {
                                    Text(state.activeProject, color = palette.accentEnd, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (state.running && state.maxSteps > 0) {
                                LinearProgressIndicator(
                                    progress = { (state.currentStep.toFloat() / state.maxSteps.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                                    color = palette.accentEnd,
                                    trackColor = palette.outline.copy(alpha = 0.25f)
                                )
                            }
                            Text(state.statusLine, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            if (state.summary.isNotBlank()) {
                                Text(state.summary, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                            }
                        }
                    }
                }
            }

            // Plan
            if (state.plan.isNotEmpty()) {
                item { SectionHeader("PLAN") }
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.plan.forEachIndexed { idx, line ->
                                Text(
                                    text = "${idx + 1}. $line",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            // Project files snapshot
            if (state.projectFiles.isNotEmpty()) {
                item { SectionHeader("FILES (${state.projectFiles.size})") }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.projectFiles.take(20).forEach { file ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardSurface)
                                    .border(1.dp, palette.outline.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = file,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = palette.accentEnd
                                )
                            }
                        }
                    }
                }
            }

            // Real-time auto-scrolling output console
            if (state.liveOutput.isNotBlank()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionHeader("LIVE TERMUX OUTPUT")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { clipboard.setText(AnnotatedString(state.liveOutput)) },
                                modifier = Modifier.testTag("coding_copy_output_button")
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy live output", tint = palette.textSecondary)
                            }
                            IconButton(
                                enabled = !state.running,
                                onClick = codingAssistant::clearOutput,
                                modifier = Modifier.testTag("coding_clear_output_button")
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear output", tint = palette.textSecondary)
                            }
                        }
                    }
                }
                item {
                    val vScroll = rememberScrollState()
                    LaunchedEffect(state.liveOutput.length) {
                        vScroll.animateScrollTo(vScroll.maxValue)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 300.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF0B1024))
                            .border(1.dp, palette.accentStart.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                            .padding(14.dp)
                            .verticalScroll(vScroll)
                    ) {
                        Text(
                            text = state.liveOutput,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFDCE8FF),
                            fontSize = 12.sp,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        )
                    }
                }
            }

            if (state.steps.isNotEmpty()) {
                item { SectionHeader("STEPS (${state.steps.size})") }
                items(state.steps) { rec ->
                    val (icon, tint) = when (rec.status) {
                        CodingStepStatus.DONE -> Icons.Rounded.CheckCircle to palette.success
                        CodingStepStatus.BLOCKED -> Icons.Rounded.Block to palette.yellowBadge
                        CodingStepStatus.FAILED, CodingStepStatus.CANCELLED -> Icons.Rounded.ErrorOutline to palette.error
                        CodingStepStatus.RUNNING -> Icons.Rounded.PlayArrow to palette.accentEnd
                    }
                    NeumorphicCard(cornerRadius = 14.dp, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, contentDescription = rec.status.name, tint = tint, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "#${rec.step} · ${rec.action}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (rec.exitCode != null) {
                                    Text("exit ${rec.exitCode}", fontSize = 11.sp, color = tint, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (rec.target.isNotBlank()) {
                                Text(rec.target, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.accentEnd)
                            }
                            if (rec.stdout.isNotBlank()) {
                                Text(rec.stdout.take(300), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary)
                            }
                            if (rec.stderr.isNotBlank()) {
                                Text(rec.stderr.take(300), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.error)
                            }
                        }
                    }
                }
            }

            item {
                OutlinedNeumorphicButton(
                    text = "Open Terminal History",
                    leadingIcon = Icons.Outlined.Terminal,
                    onClick = onOpenTerminal,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "coding_open_terminal_button"
                )
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showLocalhostPreview) {
        val cleanPort = previewPort.filter { it.isDigit() }.ifBlank { "8080" }.take(5)
        val previewUrl = "http://127.0.0.1:$cleanPort/"
        var loadedUrl by remember(showLocalhostPreview) { mutableStateOf(previewUrl) }

        AlertDialog(
            onDismissRequest = { showLocalhostPreview = false },
            containerColor = palette.cardSurface,
            title = { Text("Termux Localhost Preview", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = previewPort,
                            onValueChange = { previewPort = it.filter { ch -> ch.isDigit() }.take(5) },
                            label = { Text("Port") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("coding_preview_port_input")
                        )
                        TextButton(onClick = { loadedUrl = "http://127.0.0.1:${previewPort.ifBlank { "8080" }}/" }) {
                            Text("Load", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, palette.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val host = request?.url?.host.orEmpty().lowercase()
                                            return host != "127.0.0.1" && host != "localhost"
                                        }
                                    }
                                    loadUrl(loadedUrl)
                                }
                            },
                            update = { wv ->
                                if (wv.url != loadedUrl) wv.loadUrl(loadedUrl)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Text(
                        text = "Tip: Termux me server chalao (e.g. python3 -m http.server $cleanPort), phir Load dabao.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocalhostPreview = false }) {
                    Text("Band karo", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
