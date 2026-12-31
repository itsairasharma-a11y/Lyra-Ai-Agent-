package com.lyra.ai.ui.screens.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lyra.ai.core.skills.model.SkillRuntimeType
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
fun SkillUpdatesTab(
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
            GradientButton(
                text = if (state.isCheckingUpdates) "Checking GitHub..." else "Check Updates for Installed Skills",
                leadingIcon = Icons.Outlined.SystemUpdate,
                enabled = !state.isCheckingUpdates,
                onClick = viewModel::checkUpdates,
                modifier = Modifier.fillMaxWidth(),
                testTag = "updates_check_all_btn"
            )
        }
        if (state.installedSkills.isEmpty()) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Koi skill installed nahi hai.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            }
        } else {
            items(state.installedSkills, key = { "upd_${it.manifest.id}" }) { rec ->
                val availNote = state.availableUpdates[rec.manifest.id]
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${rec.manifest.name} (v${rec.manifest.version})", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(
                                    if (rec.pinnedVersion) "Version PINNED — updates locked"
                                    else availNote ?: "Source: ${rec.sourceType.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (availNote != null) palette.success else palette.textSecondary
                                )
                            }
                            if (availNote != null) YellowBadge("UPDATE")
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                enabled = !rec.pinnedVersion,
                                onClick = { viewModel.updateSkill(rec.manifest.id) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) { Text("Update Now", color = if (rec.pinnedVersion) palette.textSecondary else palette.accentEnd) }

                            TextButton(
                                onClick = { viewModel.togglePinVersion(rec) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) { Text(if (rec.pinnedVersion) "Unpin" else "Pin Version", color = palette.cyanGlow) }

                            rec.versionHistory.firstOrNull()?.let { prev ->
                                TextButton(
                                    onClick = { viewModel.rollbackSkill(rec.manifest.id, prev.version) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) { Text("Rollback → v${prev.version}", color = palette.accentOrange) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SkillHistoryTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val fmt = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedNeumorphicButton(
                    text = "Export Logs JSON",
                    leadingIcon = Icons.Outlined.CloudDownload,
                    onClick = viewModel::exportActivityLogsJson,
                    modifier = Modifier.weight(1f)
                )
                OutlinedNeumorphicButton(
                    text = "Clear Logs",
                    leadingIcon = Icons.Outlined.DeleteSweep,
                    onClick = viewModel::clearActivityLogs,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (state.activityEvents.isEmpty()) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Abhi koi activity event record nahi hua hai.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            }
        } else {
            items(state.activityEvents, key = { it.id }) { ev ->
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                YellowBadge(ev.kind)
                                Text(ev.title, style = MaterialTheme.typography.titleSmall, color = if (ev.isError) palette.error else palette.textPrimary)
                            }
                            Text(fmt.format(Date(ev.timestampMs)), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                        Text("${ev.skillId}: ${ev.detail}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillStudioTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SectionHeader("CREATE & PACKAGE CUSTOM SKILL") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SkillRuntimeType.entries.forEach { rt ->
                            FilterChip(
                                selected = state.studioRuntime == rt,
                                onClick = { viewModel.applyStudioTemplate(rt) },
                                label = { Text(rt.badge) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.studioName,
                        onValueChange = { viewModel.updateStudioFields(name = it) },
                        label = { Text("Skill Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("studio_name_input")
                    )
                    OutlinedTextField(
                        value = state.studioId,
                        onValueChange = { viewModel.updateStudioFields(id = it) },
                        label = { Text("Skill ID (lowercase slug)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("studio_id_input")
                    )
                    OutlinedTextField(
                        value = state.studioDescription,
                        onValueChange = { viewModel.updateStudioFields(desc = it) },
                        label = { Text("Description") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.studioRuntime == SkillRuntimeType.API) {
                        OutlinedTextField(
                            value = state.studioApiUrl,
                            onValueChange = { viewModel.updateStudioFields(apiUrl = it) },
                            label = { Text("HTTPS Endpoint URL (supports {{task}})") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedTextField(
                            value = state.studioEntryPoint,
                            onValueChange = { viewModel.updateStudioFields(entryPoint = it) },
                            label = { Text("Entry Point File") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = state.studioCode,
                            onValueChange = { viewModel.updateStudioFields(code = it) },
                            label = { Text("Skill Content / Code") },
                            minLines = 6,
                            maxLines = 12,
                            modifier = Modifier.fillMaxWidth().testTag("studio_code_input")
                        )
                    }
                    OutlinedTextField(
                        value = state.studioPermissionsCsv,
                        onValueChange = { viewModel.updateStudioFields(permsCsv = it) },
                        label = { Text("Required Permissions (comma-separated, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.studioValidationErrors.isNotEmpty()) {
                        state.studioValidationErrors.forEach { msg ->
                            Text("• $msg", style = MaterialTheme.typography.bodySmall, color = palette.accentOrange)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedNeumorphicButton(
                            text = "Validate & Scan",
                            leadingIcon = Icons.Outlined.VerifiedUser,
                            onClick = viewModel::validateStudioPackage,
                            modifier = Modifier.weight(1f),
                            testTag = "studio_validate_btn"
                        )
                        GradientButton(
                            text = "Stage & Install",
                            leadingIcon = Icons.Outlined.PlayArrow,
                            onClick = viewModel::stageAndInstallStudioSkill,
                            modifier = Modifier.weight(1f),
                            testTag = "studio_install_btn"
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SkillEngineSettingsTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val cfg = state.settingsConfig

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SectionHeader("SECURITY & EXECUTION CONTROLS") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSwitchRow("Auto Security Scan", "Stage par ZIP, permissions & code scan", cfg.autoSecurityScan) { v ->
                        viewModel.updateSettings { it.copy(autoSecurityScan = v) }
                    }
                    SettingsSwitchRow("Require Approval for Imported", "Unknown skills stay disabled until approved", cfg.requireApprovalForAllImported) { v ->
                        viewModel.updateSettings { it.copy(requireApprovalForAllImported = v) }
                    }
                    SettingsSwitchRow("Sync Skill History to LYRA Memory", "Redacted results sync to UnifiedMemoryEngine", cfg.syncSkillHistoryToMemory) { v ->
                        viewModel.updateSettings { it.copy(syncSkillHistoryToMemory = v) }
                    }
                    Text("Execution Timeout: ${cfg.executionTimeoutSec}s", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    Slider(
                        value = cfg.executionTimeoutSec.toFloat(),
                        onValueChange = { s -> viewModel.updateSettings { it.copy(executionTimeoutSec = s.toInt()) } },
                        valueRange = 10f..240f
                    )
                    Text("Max Output Cap: ${cfg.maxOutputKb} KB", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    Slider(
                        value = cfg.maxOutputKb.toFloat(),
                        onValueChange = { kb -> viewModel.updateSettings { it.copy(maxOutputKb = kb.toInt()) } },
                        valueRange = 8f..256f
                    )
                    OutlinedTextField(
                        value = cfg.allowedNetworkDomainsCsv,
                        onValueChange = { csv -> viewModel.updateSettings { it.copy(allowedNetworkDomainsCsv = csv) } },
                        label = { Text("Allowed API Domains (CSV)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item { SectionHeader("REGISTRY BACKUP & RECOVERY") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedNeumorphicButton(
                        text = "Export Skill Registry Backup JSON",
                        leadingIcon = Icons.Outlined.Save,
                        onClick = viewModel::exportRegistryBackup,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.backupImportInput,
                        onValueChange = viewModel::onBackupImportInputChange,
                        label = { Text("Paste Backup JSON to Restore") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedNeumorphicButton(
                        text = "Restore Registry Backup",
                        leadingIcon = Icons.Outlined.Restore,
                        onClick = viewModel::importBackupMetadata,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.minimumInteractiveComponentSize()
        )
    }
}
