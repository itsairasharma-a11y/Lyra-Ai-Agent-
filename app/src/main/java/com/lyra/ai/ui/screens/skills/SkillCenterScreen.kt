package com.lyra.ai.ui.screens.skills

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.skills.model.CompatibilityReport
import com.lyra.ai.core.skills.model.GitHubReleaseInfo
import com.lyra.ai.core.skills.model.GitHubRepoSummary
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.SecurityReport
import com.lyra.ai.core.skills.model.SecuritySeverity
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.core.skills.model.StagedSkillPackage
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun SkillCenterScreen(
    viewModel: SkillCenterViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val tabScroll = rememberScrollState()

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "LYRA Skill Engine",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "Refresh device runtime probes",
                    onClick = { viewModel.refreshEnvironment(force = true) },
                    testTag = "skill_refresh_env_button"
                )
                if (state.activeExecutions.isNotEmpty()) {
                    RoundIconButton(
                        icon = Icons.Rounded.Stop,
                        contentDescription = "Emergency Stop All Skills",
                        tint = palette.error,
                        onClick = viewModel::emergencyStopAll,
                        testTag = "skill_topbar_emergency_stop"
                    )
                }
            }
        )

        // 12-section Midnight Glass pill navigation bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .horizontalScroll(tabScroll)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SkillCenterTab.entries.forEach { tab ->
                val selected = state.activeTab == tab
                val badgeCount = when (tab) {
                    SkillCenterTab.INSTALLED -> state.installedSkills.size
                    SkillCenterTab.MONITOR -> state.activeExecutions.size
                    SkillCenterTab.UPDATES -> state.availableUpdates.size
                    else -> 0
                }
                Box(
                    modifier = Modifier
                        .testTag(tab.testTag)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple))
                            else Brush.horizontalGradient(listOf(palette.cardSurface, palette.cardSurface))
                        )
                        .border(
                            width = 1.dp,
                            color = if (selected) Color.White.copy(alpha = 0.45f) else palette.outline.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable(role = Role.Tab) { viewModel.selectTab(tab) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            color = if (selected) Color.White else palette.textPrimary,
                            maxLines = 1
                        )
                        if (badgeCount > 0) {
                            Text(
                                text = "$badgeCount",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (selected) palette.accentStart else Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) Color.White else palette.accentEnd)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }

        // Status / Error Banner
        val bannerMsg = state.statusMessage
        if (bannerMsg != null) {
            NeumorphicCard(
                cornerRadius = 16.dp,
                contentPadding = 12.dp,
                onClick = viewModel::clearStatus,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = bannerMsg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.isStatusError) palette.error else palette.success
                )
            }
        }

        // Active Execution Monitor Strip
        state.activeExecutions.firstOrNull()?.let { running ->
            NeumorphicCard(
                cornerRadius = 16.dp,
                contentPadding = 12.dp,
                onClick = { viewModel.selectTab(SkillCenterTab.MONITOR) },
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Running: ${running.skillName} (${running.progressPercent}%)",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.cyanGlow,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = { viewModel.stopExecution(running.executionId) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("STOP", color = palette.error, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (running.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = palette.accentEnd
                    )
                }
            }
        }

        if (state.isStaging) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = palette.accentEnd, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Downloading, extracting & scanning package...", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
        ) {
            when (state.activeTab) {
                SkillCenterTab.OVERVIEW -> SkillOverviewTab(state, viewModel)
                SkillCenterTab.MARKETPLACE -> SkillMarketplaceTab(state, viewModel)
                SkillCenterTab.INSTALLED -> SkillInstalledTab(state, viewModel)
                SkillCenterTab.GITHUB -> SkillGithubTab(state, viewModel)
                SkillCenterTab.IMPORT -> SkillImportTab(state, viewModel)
                SkillCenterTab.SECURITY -> SkillSecurityTab(state, viewModel)
                SkillCenterTab.MONITOR -> SkillMonitorTab(state, viewModel)
                SkillCenterTab.DEPENDENCIES -> SkillDependenciesTab(state, viewModel)
                SkillCenterTab.UPDATES -> SkillUpdatesTab(state, viewModel)
                SkillCenterTab.HISTORY -> SkillHistoryTab(state, viewModel)
                SkillCenterTab.STUDIO -> SkillStudioTab(state, viewModel)
                SkillCenterTab.SETTINGS -> SkillEngineSettingsTab(state, viewModel)
            }
        }
    }

    // --- Modal 1: Repo Details + Releases ---
    state.selectedRepoDetail?.let { repo ->
        RepoDetailDialog(
            repo = repo,
            releases = state.repoReleases,
            isLoading = state.isLoadingRepoDetail,
            onDismiss = viewModel::dismissRepoDetail,
            onImportDefaultBranch = { viewModel.stageFromUrl(repo.htmlUrl) },
            onImportRelease = { tag -> viewModel.stageFromRelease(repo.owner, repo.name, tag) }
        )
    }

    // --- Modal 2: Pre-Install Security & Compatibility Review ---
    val staged = state.stagedPackage
    val stagedSec = state.stagedSecurityReport
    val stagedCompat = state.stagedCompatReport
    if (staged != null && stagedSec != null && stagedCompat != null) {
        StagedReviewDialog(
            staged = staged,
            security = stagedSec,
            compat = stagedCompat,
            onDismiss = viewModel::dismissStagedPreview,
            onInstallDisabled = { overwrite -> viewModel.confirmInstallStaged(explicitApprove = false, overwriteDuplicate = overwrite) },
            onApproveAndInstall = { overwrite -> viewModel.confirmInstallStaged(explicitApprove = true, overwriteDuplicate = overwrite) }
        )
    }

    // --- Modal 3: Skill Permission Approval Dialog ---
    state.approvalTarget?.let { target ->
        SkillApprovalDialog(
            record = target,
            onDismiss = viewModel::dismissApprovalDialog,
            onApprove = { perms -> viewModel.approveSkill(target.manifest.id, perms) },
            onQuarantine = { viewModel.quarantineSkill(target.manifest.id) }
        )
    }

    // --- Modal 4: Run Skill Prompt Dialog ---
    state.runTarget?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRunDialog,
            containerColor = palette.cardSurface,
            title = { Text("Run ${target.manifest.name}", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Runtime: ${target.manifest.runtimeType.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.cyanGlow
                    )
                    OutlinedTextField(
                        value = state.runTaskInput,
                        onValueChange = viewModel::onRunTaskInputChange,
                        label = { Text("Task / Input") },
                        placeholder = { Text("Describe task or pass argument...") },
                        modifier = Modifier.fillMaxWidth().testTag("skill_run_task_input")
                    )
                }
            },
            confirmButton = {
                GradientButton(
                    text = "Run",
                    leadingIcon = Icons.Rounded.PlayArrow,
                    onClick = viewModel::executeTargetSkill,
                    testTag = "skill_run_confirm_btn"
                )
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRunDialog) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }

    // --- Modal 5: Gemini Failure Diagnosis ---
    state.diagnosisText?.let { diag ->
        AlertDialog(
            onDismissRequest = viewModel::clearDiagnosis,
            containerColor = palette.cardSurface,
            title = { Text("LYRA AI Failure Diagnosis", color = palette.cyanGlow) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(diag, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearDiagnosis) { Text("Close", color = palette.accentEnd) }
            }
        )
    }

    // --- Modal 6: Exported JSON Preview ---
    state.exportedJsonPreview?.let { json ->
        val ctx = LocalContext.current
        AlertDialog(
            onDismissRequest = viewModel::dismissExportPreview,
            containerColor = palette.cardSurface,
            title = { Text("Exported JSON Data", color = palette.textPrimary) },
            text = {
                Box(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(json.take(8000), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, json)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(shareIntent, "Export LYRA Skill Data")) }
                    viewModel.dismissExportPreview()
                }) { Text("Share JSON", color = palette.accentEnd) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissExportPreview) { Text("Close", color = palette.textSecondary) }
            }
        )
    }
}

@Composable
private fun RepoDetailDialog(
    repo: GitHubRepoSummary,
    releases: List<GitHubReleaseInfo>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onImportDefaultBranch: () -> Unit,
    onImportRelease: (String) -> Unit
) {
    val palette = LyraThemeTokens.palette
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        title = {
            Column {
                Text(repo.fullName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Text(
                    "★ ${repo.stars} · ${repo.language} · ${repo.detectedSkillKind}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.cyanGlow
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(repo.description, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (releases.isNotEmpty()) {
                    Text("Releases (${releases.size}):", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    releases.take(4).forEach { rel ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.iconTile.copy(alpha = 0.7f))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rel.tagName, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                                Text(rel.name, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(
                                onClick = { onImportRelease(rel.tagName) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Stage", color = palette.accentEnd)
                            }
                        }
                    }
                }
                TextButton(
                    onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo.htmlUrl))) }
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Open on GitHub", color = palette.cyanGlow)
                }
            }
        },
        confirmButton = {
            GradientButton(
                text = "Stage Default Branch",
                leadingIcon = Icons.Rounded.Download,
                onClick = onImportDefaultBranch
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = palette.textSecondary) }
        }
    )
}

@Composable
private fun StagedReviewDialog(
    staged: StagedSkillPackage,
    security: SecurityReport,
    compat: CompatibilityReport,
    onDismiss: () -> Unit,
    onInstallDisabled: (Boolean) -> Unit,
    onApproveAndInstall: (Boolean) -> Unit
) {
    val palette = LyraThemeTokens.palette
    val allowApprove = security.trustState != SkillTrustState.BLOCKED_QUARANTINED
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        title = {
            Column {
                Text("${staged.manifest.name} v${staged.manifest.version}", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Text("${staged.manifest.runtimeType.label} · ${security.trustState.label}", style = MaterialTheme.typography.bodySmall, color = if (security.criticalCount > 0) palette.error else palette.cyanGlow)
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(staged.manifest.description, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Text("SHA-256: ${security.packageSha256.take(24)}...", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                security.verifiedGuarantees.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(16.dp))
                        Text(g, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                    }
                }
                if (security.findings.isNotEmpty()) {
                    Text("Security Findings (${security.findings.size}):", style = MaterialTheme.typography.labelLarge, color = palette.error)
                    security.findings.forEach { f ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = if (f.severity == SecuritySeverity.CRITICAL) palette.error else palette.yellowBadge,
                                modifier = Modifier.size(16.dp)
                            )
                            Text("[${f.severity}] ${f.title}: ${f.detail}", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                        }
                    }
                }
                if (compat.issues.isNotEmpty()) {
                    Text("Compatibility Issues:", style = MaterialTheme.typography.labelLarge, color = palette.accentOrange)
                    compat.issues.forEach { iss ->
                        Text("• $iss", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedNeumorphicButton(
                    text = "Stage Disabled",
                    onClick = { onInstallDisabled(true) }
                )
                if (allowApprove) {
                    GradientButton(
                        text = "Approve & Install",
                        leadingIcon = Icons.Outlined.Shield,
                        onClick = { onApproveAndInstall(true) }
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkillApprovalDialog(
    record: InstalledSkillRecord,
    onDismiss: () -> Unit,
    onApprove: (Set<String>) -> Unit,
    onQuarantine: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    val checkedPerms = remember(record.manifest.id) {
        mutableStateListOf<String>().apply { addAll(record.manifest.requiredPermissions) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        title = { Text("Permission & Trust Approval", color = palette.textPrimary) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "${record.manifest.name} (${record.manifest.runtimeType.label})",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.cyanGlow
                )
                Text(
                    "Trust state: ${record.trustState.label} · Critical=${record.securityReport.criticalCount}, Warnings=${record.securityReport.warningCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (record.securityReport.criticalCount > 0) palette.error else palette.textSecondary
                )
                if (record.manifest.requiredPermissions.isNotEmpty()) {
                    Text("Requested Permissions:", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    record.manifest.requiredPermissions.forEach { perm ->
                        val isChecked = perm in checkedPerms
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    if (isChecked) checkedPerms.remove(perm) else checkedPerms.add(perm)
                                }
                        ) {
                            Checkbox(checked = isChecked, onCheckedChange = {
                                if (it) checkedPerms.add(perm) else checkedPerms.remove(perm)
                            })
                            Text(perm, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                        }
                    }
                } else {
                    Text("No special device permissions declared.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
            }
        },
        confirmButton = {
            GradientButton(
                text = "Approve & Enable",
                onClick = { onApprove(checkedPerms.toSet()) },
                testTag = "skill_approval_confirm_btn"
            )
        },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onQuarantine) { Text("Quarantine", color = palette.error) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
            }
        }
    )
}
