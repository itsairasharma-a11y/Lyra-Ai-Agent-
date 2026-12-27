package com.lyra.ai.ui.screens.yaadein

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.data.MemoryLayer
import com.lyra.ai.core.data.MemoryUsageStats
import com.lyra.ai.core.data.ProjectMemoryEntry
import com.lyra.ai.core.data.ShortTermSnapshot
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.core.data.db.TermuxLogEntity
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun MemoryDashboardControls(
    searchQuery: String,
    selectedLayer: MemoryLayer?,
    stats: MemoryUsageStats?,
    onSearchChange: (String) -> Unit,
    onSelectLayer: (MemoryLayer?) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Search across all 5 layers
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            singleLine = true,
            placeholder = { Text("Search all 5 memory layers...") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search memories") },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("memory_search_input")
        )

        // Compact layer chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LayerChip(label = "All", selected = selectedLayer == null, onClick = { onSelectLayer(null) })
            MemoryLayer.entries.forEach { layer ->
                LayerChip(
                    label = layer.label,
                    selected = selectedLayer == layer,
                    onClick = { onSelectLayer(layer) }
                )
            }
        }

        // Usage stats + Backup / Restore row
        if (stats != null) {
            NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Usage: ${stats.sessionCount} sessions · ${stats.longTermCount} long-term · ${stats.projectEntryCount} project (${stats.projectCount} projects) · ${stats.executionLogCount} Termux logs",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactActionButton(
                            label = "Export JSON",
                            icon = Icons.Outlined.Backup,
                            onClick = onExportBackup,
                            tag = "memory_export_button"
                        )
                        CompactActionButton(
                            label = "Restore JSON",
                            icon = Icons.Outlined.Restore,
                            onClick = onImportBackup,
                            tag = "memory_import_button"
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ShortTermMemoryCard(snapshot: ShortTermSnapshot) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Short-Term Context (Live)", style = MaterialTheme.typography.titleSmall, color = palette.accentEnd)
            Text("Session ID: ${if (snapshot.activeSessionId > 0) snapshot.activeSessionId else "None"}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            if (snapshot.activeProject.isNotBlank()) {
                Text("Project: ${snapshot.activeProject}", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            }
            if (snapshot.currentGoal.isNotBlank()) {
                Text("Goal: ${snapshot.currentGoal}", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            }
            Text("Status: ${snapshot.activeTaskStatus.ifBlank { "Idle" }}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
    }
}

@Composable
fun SessionMemoryRow(session: ChatSessionEntity, onDelete: () -> Unit) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.History, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(session.title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Session #${session.id} · Text + Voice synced", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete session", tint = palette.error, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun ProjectMemoryRow(entry: ProjectMemoryEntry, onDelete: () -> Unit) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("${entry.project} · ${entry.kind}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.accentEnd)
                Text(entry.content, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete project memory", tint = palette.error, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun ExecutionLogRow(log: TermuxLogEntity) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 10.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Terminal, contentDescription = null, tint = if (log.exitCode == 0) palette.success else palette.error, modifier = Modifier.size(16.dp))
                Text(
                    text = "$ ${log.command.take(90)}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text("exit=${log.exitCode}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (log.exitCode == 0) palette.success else palette.error)
            }
            val snippet = log.stderr.ifBlank { log.stdout }.trim().take(160)
            if (snippet.isNotBlank()) {
                Text(snippet, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LayerChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LyraThemeTokens.palette
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .background(if (selected) palette.accentStart.copy(alpha = 0.24f) else palette.cardSurface)
            .border(1.dp, if (selected) palette.accentEnd.copy(alpha = 0.7f) else palette.outline.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("memory_layer_${label.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) palette.accentEnd else palette.textSecondary
        )
    }
}

@Composable
private fun CompactActionButton(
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
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(16.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
    }
}
