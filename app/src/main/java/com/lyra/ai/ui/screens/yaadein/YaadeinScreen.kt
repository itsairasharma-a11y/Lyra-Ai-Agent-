package com.lyra.ai.ui.screens.yaadein

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryItem
import com.lyra.ai.core.data.MemoryLayer
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun YaadeinScreen(
    viewModel: YaadeinViewModel,
    onOpenMenu: () -> Unit,
    onOpenNotifications: () -> Unit,
    onRoutineDispatched: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAddDialog by remember { mutableStateOf(false) }
    var showRoutineDialog by remember { mutableStateOf(false) }
    var showProjectDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<MemoryItem?>(null) }
    var defaultCategory by remember { mutableStateOf(MemoryCategory.FACT) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.buildExportBackupJson() ?: return@launch
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    val text = inp.bufferedReader(Charsets.UTF_8).readText()
                    viewModel.importBackupJson(text)
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Yaadein",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundIconButton(
                        icon = Icons.Outlined.Notifications,
                        contentDescription = "Notifications",
                        onClick = onOpenNotifications,
                        testTag = "yaadein_bell_button"
                    )
                    RoundIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "Add memory",
                        onClick = {
                            defaultCategory = MemoryCategory.FACT
                            showAddDialog = true
                        },
                        testTag = "yaadein_add_button"
                    )
                }
            }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardSurface.copy(alpha = 0.7f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = palette.success, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sab yaadein aur routines device par AES-GCM encrypted hain.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            }

            if (state.decryptionFailedCount > 0) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.yellowBadge.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${state.decryptionFailedCount} purani memory decrypt nahi ho paayi (keystore change). Backup restore kar sakte ho.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary
                        )
                    }
                }
            }

            item {
                MemoryDashboardControls(
                    searchQuery = state.searchQuery,
                    selectedLayer = state.selectedLayer,
                    stats = state.usageStats,
                    onSearchChange = viewModel::updateSearch,
                    onSelectLayer = viewModel::selectLayer,
                    onExportBackup = { exportLauncher.launch("lyra-memory-backup.json") },
                    onImportBackup = { importLauncher.launch(arrayOf("application/json", "text/plain")) }
                )
            }

            if (state.statusBanner != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.accentStart.copy(alpha = 0.16f))
                            .clickable(onClick = viewModel::dismissBanner)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.statusBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text("OK", color = palette.accentEnd, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            val layer = state.selectedLayer
            val showShortTerm = layer == null || layer == MemoryLayer.SHORT_TERM
            val showSessions = layer == null || layer == MemoryLayer.SESSION
            val showLongTerm = layer == null || layer == MemoryLayer.LONG_TERM
            val showProjects = layer == null || layer == MemoryLayer.PROJECT
            val showExecution = layer == null || layer == MemoryLayer.EXECUTION

            if (showShortTerm) {
                item { ShortTermMemoryCard(snapshot = state.shortTerm) }
            }

            if (showSessions) {
                item { SectionHeader("SESSIONS — TEXT + VOICE (${state.sessions.size})") }
                items(state.sessions.take(15), key = { "sess_${it.id}" }) { session ->
                    SessionMemoryRow(session = session, onDelete = { viewModel.deleteSession(session.id) })
                }
            }

            if (showProjects) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionHeader("PROJECT MEMORY (${state.projectEntries.size})")
                        Text(
                            "+ Add",
                            color = palette.accentEnd,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showProjectDialog = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("add_project_memory_button")
                        )
                    }
                }
                if (state.projectEntries.isEmpty()) {
                    item {
                        NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                            Text("Abhi koi project memory nahi hai. Har project ki architecture, bugs aur milestones yahan isolated save hongi.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                } else {
                    items(state.projectEntries, key = { it.id }) { entry ->
                        ProjectMemoryRow(entry = entry, onDelete = { viewModel.deleteProjectMemory(entry.id) })
                    }
                }
            }

            if (showExecution) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionHeader("EXECUTION HISTORY (${state.executionLogs.size})")
                        if (state.executionLogs.isNotEmpty()) {
                            Text(
                                "Clear",
                                color = palette.error,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = viewModel::clearExecutionLogs)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                items(state.executionLogs.take(20), key = { "exec_${it.id}" }) { log ->
                    ExecutionLogRow(log = log)
                }
            }

            // "Baat ke baad khud yaad rakhe" toggle (Long-Term layer)
            if (showLongTerm) {
                item {
                    ToggleRow(
                        title = "Baat ke baad khud yaad rakhe",
                        subtitle = "Har baat khatam hone par kaam ki baatein khud save karti hai",
                        checked = state.autoRememberAfterChat,
                        onCheckedChange = viewModel::setAutoRemember,
                        icon = Icons.Outlined.AutoAwesome,
                        testTag = "yaadein_auto_remember_toggle"
                    )
                }
            }

            // "Mere baare me" profile card
            item {
                NeumorphicCard(
                    modifier = Modifier.fillMaxWidth().testTag("mere_baare_me_card"),
                    onClick = {
                        defaultCategory = MemoryCategory.PROFILE
                        showAddDialog = true
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(icon = Icons.Outlined.PersonOutline, selected = false)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Mere baare me", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                            Text("+ Add", color = palette.accentEnd, style = MaterialTheme.typography.labelLarge)
                        }
                        if (state.profileItems.isEmpty()) {
                            Text("Abhi khaali hai. Apni details batao ya resume bhejo — main yaad rakhungi.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        } else {
                            state.profileItems.forEach { item ->
                                MemoryInlineRow(item = item, onEdit = { editingItem = item }, onDelete = { viewModel.deleteMemory(item.id) })
                            }
                        }
                    }
                }
            }

            // "Sikhe hue tasks" saved routines card
            item {
                NeumorphicCard(
                    modifier = Modifier.fillMaxWidth().testTag("sikhe_hue_tasks_card"),
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(icon = Icons.Outlined.Bolt, selected = false)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Sikhe hue tasks (${state.routines.size})", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                            Text(
                                "+ Save",
                                color = palette.accentEnd,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showRoutineDialog = true }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        if (state.routines.isEmpty()) {
                            Text("Saved routines yahan dikhengi. Ek tap me 'Chalao' se dubara run karo.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        } else {
                            state.routines.forEach { routine ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.insetCircle)
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(routine.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        Text("${routine.stepCount} steps", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd)))
                                            .clickable {
                                                viewModel.runRoutine(routine)
                                                onRoutineDispatched()
                                            }
                                            .padding(horizontal = 14.dp)
                                            .testTag("routine_run_${routine.id}"),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("Chalao", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    IconButton(onClick = { viewModel.deleteRoutine(routine.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete routine", tint = palette.error, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { SectionHeader("SAVED YAADEIN (${state.memoryItems.size})") }

            if (state.memoryItems.isEmpty()) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(icon = Icons.Outlined.Psychology, selected = false)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Upar '+' dabao aur koi bhi baat save karo — LYRA har chat me ye yaad rakhegi.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }
            } else {
                items(state.memoryItems, key = { it.id }) { item ->
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        MemoryInlineRow(item = item, onEdit = { editingItem = item }, onDelete = { viewModel.deleteMemory(item.id) })
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showAddDialog) {
        MemoryEditorDialog(
            title = "Nayi Yaad jodo",
            initialText = "",
            initialCategory = defaultCategory,
            onDismiss = { showAddDialog = false },
            onSave = { cat, text -> viewModel.addMemory(cat, text); showAddDialog = false }
        )
    }

    if (showProjectDialog) {
        var pName by remember { mutableStateOf(state.shortTerm.activeProject) }
        var pKind by remember { mutableStateOf("architecture") }
        var pContent by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showProjectDialog = false },
            containerColor = palette.cardSurface,
            title = { Text("Project memory jodo", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pName, onValueChange = { pName = it }, label = { Text("Project slug (e.g. calculator)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pKind, onValueChange = { pKind = it }, label = { Text("Type (architecture/bug/version/milestone)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pContent, onValueChange = { pContent = it }, label = { Text("Note (secrets mat likhna)") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                }
            },
            dismissButton = { TextButton(onClick = { showProjectDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
            confirmButton = {
                TextButton(
                    enabled = pName.isNotBlank() && pContent.isNotBlank(),
                    onClick = {
                        viewModel.addProjectMemory(pName, pKind, pContent)
                        showProjectDialog = false
                    }
                ) { Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold) }
            }
        )
    }

    if (showRoutineDialog) {
        var rTitle by remember { mutableStateOf("") }
        var rSteps by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRoutineDialog = false },
            containerColor = palette.cardSurface,
            title = { Text("Naya routine save karo", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = rTitle, onValueChange = { rTitle = it }, label = { Text("Naam (e.g. Morning routine)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = rSteps, onValueChange = { rSteps = it }, label = { Text("Steps (har line pe 1 task)") }, minLines = 3, maxLines = 5, modifier = Modifier.fillMaxWidth())
                }
            },
            dismissButton = { TextButton(onClick = { showRoutineDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
            confirmButton = {
                TextButton(
                    enabled = rTitle.isNotBlank() && rSteps.isNotBlank(),
                    onClick = { viewModel.addRoutine(rTitle, rSteps); showRoutineDialog = false }
                ) { Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold) }
            }
        )
    }

    val currentEdit = editingItem
    if (currentEdit != null) {
        MemoryEditorDialog(
            title = "Yaad edit karo",
            initialText = currentEdit.content,
            initialCategory = currentEdit.category,
            onDismiss = { editingItem = null },
            onSave = { cat, text -> viewModel.updateMemory(currentEdit, text, cat); editingItem = null }
        )
    }
}

@Composable
private fun MemoryInlineRow(
    item: MemoryItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(item.content, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
            Text(item.category.label, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Outlined.Edit, contentDescription = "Edit memory", tint = palette.accentEnd, modifier = Modifier.size(19.dp))
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete memory", tint = palette.error, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun MemoryEditorDialog(
    title: String,
    initialText: String,
    initialCategory: MemoryCategory,
    onDismiss: () -> Unit,
    onSave: (MemoryCategory, String) -> Unit
) {
    val palette = LyraThemeTokens.palette
    var text by remember { mutableStateOf(initialText) }
    var category by remember { mutableStateOf(initialCategory) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        title = { Text(title, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(MemoryCategory.PROFILE, MemoryCategory.FACT).forEach { cat ->
                        val selected = category == cat
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) palette.accentStart else palette.iconTile)
                                .clickable { category = cat }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(cat.label, color = if (selected) Color.White else palette.textSecondary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Jaise: Mujhe morning coffee pasand hai") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("memory_editor_input")
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) } },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onSave(category, text) }) {
                Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold)
            }
        }
    )
}
