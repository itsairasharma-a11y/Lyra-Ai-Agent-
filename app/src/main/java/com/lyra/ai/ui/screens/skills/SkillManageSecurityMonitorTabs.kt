package com.lyra.ai.ui.screens.skills

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.SecuritySeverity
import com.lyra.ai.core.skills.model.SkillExecutionRecord
import com.lyra.ai.core.skills.model.SkillExecutionStatus
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.YellowBadge
import com.lyra.ai.ui.theme.LyraThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillInstalledTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val filtered = remember(state.installedSkills, state.installedFilterQuery, state.installedRuntimeFilter, state.installedSort) {
        val q = state.installedFilterQuery.trim().lowercase()
        state.installedSkills
            .filter { rec ->
                (state.installedRuntimeFilter == null || rec.manifest.runtimeType == state.installedRuntimeFilter) &&
                    (q.isEmpty() || rec.manifest.name.lowercase().contains(q) ||
                        rec.manifest.id.lowercase().contains(q) ||
                        rec.manifest.description.lowercase().contains(q))
            }
            .let { list ->
                when (state.installedSort) {
                    InstalledSortMode.RECENT -> list.sortedByDescending { it.updatedAtMs }
                    InstalledSortMode.NAME -> list.sortedBy { it.manifest.name.lowercase() }
                    InstalledSortMode.MOST_RUN -> list.sortedByDescending { it.runCount }
                }
            }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.installedFilterQuery,
                        onValueChange = viewModel::onInstalledFilterQueryChange,
                        label = { Text("Filter installed skills...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("installed_filter_input")
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.installedRuntimeFilter == null,
                            onClick = { viewModel.onInstalledRuntimeFilterChange(null) },
                            label = { Text("All") },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                        SkillRuntimeType.entries.forEach { rt ->
                            FilterChip(
                                selected = state.installedRuntimeFilter == rt,
                                onClick = { viewModel.onInstalledRuntimeFilterChange(rt) },
                                label = { Text(rt.badge) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        InstalledSortMode.entries.forEach { sm ->
                            FilterChip(
                                selected = state.installedSort == sm,
                                onClick = { viewModel.onInstalledSortChange(sm) },
                                label = { Text(sm.label) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (state.installedSkills.isEmpty()) "Abhi koi skill installed nahi hai. Marketplace, Import Skill, ya Developer Studio se add karein."
                        else "Filter se match hone wali koi installed skill nahi mili.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(filtered, key = { it.manifest.id }) { rec ->
                InstalledSkillCard(rec, viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledSkillCard(
    rec: InstalledSkillRecord,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val trustColor = when (rec.trustState) {
        SkillTrustState.VERIFIED_SAFE -> palette.success
        SkillTrustState.BLOCKED_QUARANTINED -> palette.error
        SkillTrustState.WARNING -> palette.accentOrange
        SkillTrustState.UNVERIFIED -> palette.cyanGlow
    }

    NeumorphicCard(modifier = Modifier.fillMaxWidth().testTag("installed_skill_card_${rec.manifest.id}")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(rec.manifest.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        YellowBadge(rec.manifest.runtimeType.badge)
                        if (rec.pinnedVersion) {
                            Icon(Icons.Rounded.PushPin, contentDescription = "Pinned version", tint = palette.cyanGlow, modifier = Modifier.size(15.dp))
                        }
                    }
                    Text("id: ${rec.manifest.id} · v${rec.manifest.version} · Runs: ${rec.runCount}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
                Switch(
                    checked = rec.enabled,
                    onCheckedChange = { viewModel.toggleSkillEnabled(rec, it) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }

            Text(rec.manifest.description, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            Text(
                "${rec.trustState.label} · ${if (rec.approved) "Approved" else "Needs Approval"} · ${if (rec.compatibilityReport.compatible) "Compatible" else "Missing Deps"}",
                style = MaterialTheme.typography.labelMedium,
                color = trustColor
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { viewModel.openRunDialog(rec) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Run", color = palette.accentEnd)
                }
                if (!rec.approved || rec.trustState == SkillTrustState.BLOCKED_QUARANTINED) {
                    TextButton(
                        onClick = { viewModel.openApprovalDialog(rec) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Review & Approve", color = palette.yellowBadge)
                    }
                }
                TextButton(
                    onClick = { viewModel.togglePinVersion(rec) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) { Text(if (rec.pinnedVersion) "Unpin" else "Pin v${rec.manifest.version}", color = palette.cyanGlow) }
                TextButton(
                    onClick = { viewModel.exportSkillZip(rec.manifest.id) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) { Text("Export ZIP", color = palette.textPrimary) }
                TextButton(
                    onClick = { viewModel.uninstallSkill(rec.manifest.id, keepUserData = true) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = palette.error, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Uninstall", color = palette.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillSecurityTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = palette.cyanGlow)
                        Text("Security Guarantees vs Heuristic Warnings", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    }
                    Text(
                        "• Verified Guarantees: ZipSlip canonical confinement, manifest validation, deterministic SHA-256 checksums, disallowed binary (.dex/.jar/.so) block, explicit approval gate.\n" +
                            "• Heuristic Warnings: Static regex scan dangerous commands (rm -rf, curl|sh, eval, private IP SSRF) flags karta hai — unknown packages approval tak disabled rehte hain.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    GradientButton(
                        text = "EMERGENCY STOP ALL SKILLS",
                        leadingIcon = Icons.Rounded.Stop,
                        onClick = viewModel::emergencyStopAll,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "security_emergency_stop_btn"
                    )
                }
            }
        }

        if (state.installedSkills.isEmpty()) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Koi skill installed nahi hai to audit.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            }
        } else {
            items(state.installedSkills, key = { "sec_${it.manifest.id}" }) { rec ->
                val rep = rec.securityReport
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(rec.manifest.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text(
                                rep.trustState.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (rep.criticalCount > 0) palette.error else if (rep.warningCount > 0) palette.accentOrange else palette.success
                            )
                        }
                        Text("SHA-256: ${rep.packageSha256.take(24)}... · Files: ${rep.fileCount} · ZipSlip Safe: ${rep.zipSlipSafe}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        if (rep.findings.isEmpty()) {
                            Text("No static security findings detected.", style = MaterialTheme.typography.bodySmall, color = palette.success)
                        } else {
                            rep.findings.forEach { f ->
                                Text(
                                    "[${f.severity}] ${f.title} (${f.filePath.ifBlank { "manifest" }}): ${f.detail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (f.severity == SecuritySeverity.CRITICAL) palette.error else palette.accentOrange
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { viewModel.openApprovalDialog(rec) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Text("Approve / Edit Permissions", color = palette.accentEnd)
                            }
                            if (rec.approved) {
                                TextButton(onClick = { viewModel.revokeApproval(rec.manifest.id) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Text("Revoke", color = palette.accentOrange)
                                }
                            }
                            TextButton(onClick = { viewModel.quarantineSkill(rec.manifest.id) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Text("Quarantine", color = palette.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SkillMonitorTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.activeExecutions.isNotEmpty()) {
            item { SectionHeader("ACTIVE EXECUTIONS (${state.activeExecutions.size})") }
            items(state.activeExecutions, key = { it.executionId }) { ex ->
                ExecutionCard(ex, fmt, isActive = true, viewModel = viewModel)
            }
        }

        item { SectionHeader("EXECUTION HISTORY (${state.executionHistory.size})") }
        if (state.executionHistory.isEmpty() && state.activeExecutions.isEmpty()) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Abhi koi skill execution run nahi hui hai. Installed Skills tab me kisi approved skill par Run tap karein.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(state.executionHistory, key = { it.executionId }) { ex ->
                ExecutionCard(ex, fmt, isActive = false, viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExecutionCard(
    ex: SkillExecutionRecord,
    fmt: SimpleDateFormat,
    isActive: Boolean,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val statusColor = when (ex.status) {
        SkillExecutionStatus.COMPLETED -> palette.success
        SkillExecutionStatus.FAILED, SkillExecutionStatus.CANCELLED -> palette.error
        SkillExecutionStatus.RUNNING, SkillExecutionStatus.AWAITING_APPROVAL -> palette.cyanGlow
        SkillExecutionStatus.QUEUED -> palette.accentOrange
    }

    NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${ex.skillName} [${ex.runtimeType.badge}]", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(
                        "Start: ${fmt.format(Date(ex.startedAtMs))}" +
                            (ex.completedAtMs?.let { " · End: ${fmt.format(Date(it))} (${ex.durationMs}ms)" }.orEmpty()) +
                            " · Heap: ${ex.memoryUsedKb / 1024} MB",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                YellowBadge(ex.status.label)
            }

            if (isActive) {
                LinearProgressIndicator(progress = { (ex.progressPercent / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
            Text("Task: ${ex.taskInput}", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
            if (ex.warnings.isNotEmpty()) {
                Text("Warnings: ${ex.warnings.joinToString(" | ")}", style = MaterialTheme.typography.bodySmall, color = palette.accentOrange)
            }
            if (!ex.errorMessage.isNullOrBlank()) {
                Text("Error: ${ex.errorMessage}", style = MaterialTheme.typography.bodySmall, color = statusColor)
            }
            if (ex.outputLines.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.bgBottom.copy(alpha = 0.85f))
                        .border(1.dp, palette.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = ex.outputLines.takeLast(18).joinToString("\n"),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = palette.textPrimary
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isActive) {
                    TextButton(onClick = { viewModel.stopExecution(ex.executionId) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Text("Stop", color = palette.error)
                    }
                } else {
                    TextButton(onClick = { viewModel.retryExecution(ex.executionId) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Text("Retry", color = palette.accentEnd)
                    }
                    if (ex.status == SkillExecutionStatus.FAILED) {
                        TextButton(onClick = { viewModel.diagnoseFailure(ex) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AI Diagnose", color = palette.cyanGlow)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SkillDependenciesTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val env = state.envSnapshot
    val rows = listOf(
        Triple("Termux App", env.termuxInstalled, "Install Termux (F-Droid / GitHub) for Shell/Python scripts"),
        Triple("Termux RUN_COMMAND Permission", env.termuxPermissionGranted, "Grant com.termux.permission.RUN_COMMAND"),
        Triple("Shizuku Service", env.shizukuReady, "Start Shizuku & authorize LYRA"),
        Triple("Python 3 (python3)", env.pythonAvailable, "Run inside Termux: pkg install -y python"),
        Triple("Node.js (node)", env.nodeAvailable, "Optional for full Node skills: pkg install -y nodejs"),
        Triple("Bash Shell", env.bashAvailable, "Standard Termux shell"),
        Triple("cURL CLI", env.curlAvailable, "pkg install -y curl"),
        Triple("Git CLI", env.gitAvailable, "pkg install -y git")
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedNeumorphicButton(
                text = "Re-Probe Real Device Runtimes",
                leadingIcon = Icons.Outlined.Refresh,
                onClick = { viewModel.refreshEnvironment(force = true) },
                modifier = Modifier.fillMaxWidth(),
                testTag = "deps_reprobe_btn"
            )
        }
        items(rows, key = { it.first }) { (name, ok, hint) ->
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Text(if (ok) "Verified Available" else hint, style = MaterialTheme.typography.bodySmall, color = if (ok) palette.success else palette.textSecondary)
                    }
                    Icon(
                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = if (ok) "Available" else "Missing",
                        tint = if (ok) palette.success else palette.accentOrange
                    )
                }
            }
        }
        val withDeps = state.installedSkills.filter { it.compatibilityReport.dependencyStatuses.isNotEmpty() }
        if (withDeps.isNotEmpty()) {
            item { SectionHeader("INSTALLED SKILL DEPENDENCIES") }
            items(withDeps, key = { "dep_${it.manifest.id}" }) { rec ->
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(rec.manifest.name, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        rec.compatibilityReport.dependencyStatuses.forEach { d ->
                            Text(
                                "• ${d.name}: ${if (d.available) "OK" else "MISSING"} — ${d.detail}" +
                                    if (!d.available && d.installHint.isNotBlank()) " (${d.installHint})" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (d.available) palette.success else palette.error
                            )
                        }
                    }
                }
            }
        }
    }
}
