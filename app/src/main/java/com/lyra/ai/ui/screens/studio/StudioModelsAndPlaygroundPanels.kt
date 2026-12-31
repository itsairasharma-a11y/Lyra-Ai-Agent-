package com.lyra.ai.ui.screens.studio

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.PlaygroundHistoryItem

@Composable
fun StudioModelExplorerPanel(
    state: StudioUiState,
    palette: StudioPalette,
    onProviderFilterChange: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onCapabilityFilterChange: (ModelCapabilityFilter) -> Unit,
    onSyncModels: (String) -> Unit,
    onOpenManualDialog: (Boolean) -> Unit,
    onSaveManualModel: (
        providerId: String,
        modelId: String,
        displayName: String,
        category: String,
        contextWindow: Int?,
        maxOutputTokens: Int?,
        supportsStreaming: Boolean?,
        supportsVision: Boolean?,
        supportsAudio: Boolean?,
        supportsTools: Boolean?,
        supportsStructured: Boolean?,
        inputCostPer1M: Double?,
        outputCostPer1M: Double?
    ) -> Unit,
    onTestAvailability: (String, String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onOpenInPlayground: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedProvider = state.providers.firstOrNull { it.id == state.modelProviderFilterId }
    val providerNames = remember(state.providers) { state.providers.associate { it.id to it.name } }

    val filteredModels = remember(
        state.models,
        state.modelProviderFilterId,
        state.modelSearch,
        state.modelCapabilityFilter
    ) {
        val q = state.modelSearch.trim().lowercase()
        state.models.filter { m ->
            val matchProv = state.modelProviderFilterId.isBlank() || m.providerId == state.modelProviderFilterId
            val matchSearch = q.isEmpty() ||
                m.modelId.lowercase().contains(q) ||
                m.displayName.lowercase().contains(q) ||
                m.category.lowercase().contains(q)
            val matchCap = when (state.modelCapabilityFilter) {
                ModelCapabilityFilter.ALL -> true
                ModelCapabilityFilter.VISION -> m.supportsVision == true
                ModelCapabilityFilter.TOOLS -> m.supportsTools == true
                ModelCapabilityFilter.STREAMING -> m.supportsStreaming == true
                ModelCapabilityFilter.STRUCTURED -> m.supportsStructuredOutput == true
            }
            matchProv && matchSearch && matchCap
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "Model Explorer",
                subtitle = "Automatic /models discovery + manual model registry (capabilities never guessed from names).",
                palette = palette,
                trailing = {
                    Button(
                        onClick = { onOpenManualDialog(true) },
                        enabled = state.providers.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("models_add_manual_btn")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Manual", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioActionChip(
                    label = "All Providers",
                    selected = state.modelProviderFilterId.isBlank(),
                    accent = palette.iceBlue,
                    palette = palette,
                    onClick = { onProviderFilterChange("") }
                )
                state.providers.forEach { p ->
                    StudioActionChip(
                        label = p.name,
                        selected = state.modelProviderFilterId == p.id,
                        accent = palette.violet,
                        palette = palette,
                        onClick = { onProviderFilterChange(p.id) }
                    )
                }
            }
        }

        if (selectedProvider != null && selectedProvider.modelsEndpoint.isNotBlank()) {
            item {
                val syncing = state.busyDiscoverProviderId == selectedProvider.id
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onSyncModels(selectedProvider.id) },
                        enabled = !syncing,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("models_sync_btn")
                    ) {
                        if (syncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.iceBlue)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Syncing ${selectedProvider.name}...", color = palette.iceBlue)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Refresh & Sync Models (${selectedProvider.modelsEndpoint})", color = palette.textPrimary)
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.modelSearch,
                onValueChange = onSearchChange,
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search models", tint = palette.textSecondary) },
                placeholder = { Text("Search model ID or category...", color = palette.textSecondary) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.violet,
                    unfocusedBorderColor = palette.border,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ModelCapabilityFilter.entries.forEach { cap ->
                    StudioActionChip(
                        label = cap.label,
                        selected = state.modelCapabilityFilter == cap,
                        accent = palette.mint,
                        palette = palette,
                        onClick = { onCapabilityFilterChange(cap) }
                    )
                }
            }
        }

        if (filteredModels.isEmpty()) {
            item {
                StudioGlassCard(palette = palette) {
                    Text(
                        text = if (state.providers.isEmpty()) {
                            "Pehle Custom Provider add karein, phir /models sync ya Manual Model register karein."
                        } else {
                            "Abhi koi matching model registered nahi hai. Sync Models dabao ya Manual Model add karo."
                        },
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(filteredModels, key = { it.id }) { m ->
                val pName = providerNames[m.providerId] ?: m.providerId
                val testing = state.busyTestModelId == "${m.providerId}::${m.modelId}"
                StudioGlassCard(palette = palette) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = m.displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$pName · ${m.modelId} · ${m.category}",
                                fontSize = 11.sp,
                                color = palette.iceBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StudioStatusBadge(
                            label = if (!m.isAvailable) "Unavailable"
                            else if (m.lastTestedAtMs > 0L) "${m.lastLatencyMs}ms"
                            else m.capabilitySource.label,
                            color = if (!m.isAvailable) palette.coralRed else if (m.lastTestedAtMs > 0L) palette.mint else palette.violet,
                            palette = palette
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            append("Context: ${m.contextWindow ?: "Unknown"}")
                            append(" · Max Output: ${m.maxOutputTokens ?: "Unknown"}")
                            if (m.inputCostPer1MUsd != null || m.outputCostPer1MUsd != null) {
                                append(" · Cost/1M: $${m.inputCostPer1MUsd ?: "?"}/$${m.outputCostPer1MUsd ?: "?"}")
                            }
                        },
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CapabilityPill("Stream", m.supportsStreaming, palette)
                        CapabilityPill("Vision", m.supportsVision, palette)
                        CapabilityPill("Audio", m.supportsAudio, palette)
                        CapabilityPill("Tools", m.supportsTools, palette)
                        CapabilityPill("JSON", m.supportsStructuredOutput, palette)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudioActionChip(
                                label = "Playground",
                                icon = Icons.Outlined.PlayArrow,
                                accent = palette.violet,
                                palette = palette,
                                onClick = { onOpenInPlayground(m.providerId, m.modelId) }
                            )
                            StudioActionChip(
                                label = if (testing) "Testing..." else "Test Ping",
                                icon = Icons.Outlined.Bolt,
                                accent = palette.mint,
                                palette = palette,
                                onClick = { if (!testing) onTestAvailability(m.providerId, m.modelId) }
                            )
                        }
                        IconButton(onClick = { onDeleteModel(m.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete ${m.modelId}", tint = palette.coralRed)
                        }
                    }
                }
            }
        }
    }

    if (state.manualModelDialogVisible) {
        ManualModelRegistrationDialog(
            state = state,
            palette = palette,
            onDismiss = { onOpenManualDialog(false) },
            onSave = onSaveManualModel
        )
    }
}

@Composable
private fun ManualModelRegistrationDialog(
    state: StudioUiState,
    palette: StudioPalette,
    onDismiss: () -> Unit,
    onSave: (
        providerId: String,
        modelId: String,
        displayName: String,
        category: String,
        contextWindow: Int?,
        maxOutputTokens: Int?,
        supportsStreaming: Boolean?,
        supportsVision: Boolean?,
        supportsAudio: Boolean?,
        supportsTools: Boolean?,
        supportsStructured: Boolean?,
        inputCostPer1M: Double?,
        outputCostPer1M: Double?
    ) -> Unit
) {
    var providerId by remember {
        mutableStateOf(state.modelProviderFilterId.ifBlank { state.providers.firstOrNull()?.id.orEmpty() })
    }
    var providerMenu by remember { mutableStateOf(false) }
    var modelId by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Chat") }
    var contextText by remember { mutableStateOf("") }
    var maxOutText by remember { mutableStateOf("") }
    var inCostText by remember { mutableStateOf("") }
    var outCostText by remember { mutableStateOf("") }
    var capStream by remember { mutableStateOf<Boolean?>(null) }
    var capVision by remember { mutableStateOf<Boolean?>(null) }
    var capAudio by remember { mutableStateOf<Boolean?>(null) }
    var capTools by remember { mutableStateOf<Boolean?>(null) }
    var capJson by remember { mutableStateOf<Boolean?>(null) }

    val providerLabel = state.providers.firstOrNull { it.id == providerId }?.name ?: "Select Provider"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Register Custom Model", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box {
                    OutlinedButton(onClick = { providerMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(providerLabel, color = palette.iceBlue)
                    }
                    DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                        state.providers.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.name) },
                                onClick = {
                                    providerId = p.id
                                    providerMenu = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Model ID *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_model_id_input")
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = contextText,
                        onValueChange = { contextText = it },
                        label = { Text("Context Limit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxOutText,
                        onValueChange = { maxOutText = it },
                        label = { Text("Max Output") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = inCostText,
                        onValueChange = { inCostText = it },
                        label = { Text("In $/1M (Opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = outCostText,
                        onValueChange = { outCostText = it },
                        label = { Text("Out $/1M (Opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Capabilities (tap to cycle Unknown -> Yes -> No):", fontSize = 11.sp, color = palette.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TriStateCapChip("Stream", capStream, palette) { capStream = nextTri(capStream) }
                    TriStateCapChip("Vision", capVision, palette) { capVision = nextTri(capVision) }
                    TriStateCapChip("Audio", capAudio, palette) { capAudio = nextTri(capAudio) }
                    TriStateCapChip("Tools", capTools, palette) { capTools = nextTri(capTools) }
                    TriStateCapChip("JSON", capJson, palette) { capJson = nextTri(capJson) }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        providerId,
                        modelId,
                        displayName,
                        category,
                        contextText.trim().toIntOrNull(),
                        maxOutText.trim().toIntOrNull(),
                        capStream,
                        capVision,
                        capAudio,
                        capTools,
                        capJson,
                        inCostText.trim().toDoubleOrNull(),
                        outCostText.trim().toDoubleOrNull()
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                modifier = Modifier.testTag("manual_model_save_btn")
            ) {
                Text("Save Model")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        }
    )
}

private fun nextTri(cur: Boolean?): Boolean? = when (cur) {
    null -> true
    true -> false
    false -> null
}

@Composable
private fun TriStateCapChip(label: String, value: Boolean?, palette: StudioPalette, onClick: () -> Unit) {
    val (txt, color) = when (value) {
        true -> "$label: Yes" to palette.mint
        false -> "$label: No" to palette.coralRed
        null -> "$label: Unknown" to palette.textSecondary
    }
    StudioActionChip(label = txt, selected = value == true, accent = color, palette = palette, onClick = onClick)
}

@Composable
fun StudioApiPlaygroundPanel(
    state: StudioUiState,
    palette: StudioPalette,
    showInspectorButton: Boolean,
    onOpenInspector: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onSystemPromptChange: (String) -> Unit,
    onPromptChange: (String) -> Unit,
    onStopSequencesChange: (String) -> Unit,
    onUpdateParams: ((GenerationParams) -> GenerationParams) -> Unit,
    onSelectInspectorTab: (Int) -> Unit,
    onToggleFullscreen: () -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onClearReset: () -> Unit,
    onLoadHistoryItem: (PlaygroundHistoryItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var providerMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var showAdvancedControls by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    val activeProvider = state.providers.firstOrNull { it.id == state.playgroundProviderId }
    val providerModels = remember(state.models, state.playgroundProviderId) {
        state.models.filter { it.providerId == state.playgroundProviderId }
    }
    val activeModelMeta = providerModels.firstOrNull { it.modelId == state.playgroundModelId }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.violet,
        unfocusedBorderColor = palette.border,
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        focusedLabelColor = palette.iceBlue,
        unfocusedLabelColor = palette.textSecondary
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "API Playground",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Google AI Studio-style interactive prompt, parameter & payload inspector",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }
                Row {
                    if (showInspectorButton) {
                        IconButton(onClick = onOpenInspector) {
                            Icon(Icons.Outlined.Tune, contentDescription = "Open configuration inspector", tint = palette.iceBlue)
                        }
                    }
                    IconButton(onClick = onToggleFullscreen, modifier = Modifier.testTag("playground_fullscreen_btn")) {
                        Icon(
                            if (state.fullscreenPlayground) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            contentDescription = "Toggle full screen playground",
                            tint = palette.violet
                        )
                    }
                }
            }
        }

        // Provider & Model selectors
        item {
            StudioGlassCard(palette = palette) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { providerMenu = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("playground_provider_selector")
                        ) {
                            Text(
                                text = activeProvider?.name ?: "Select Provider",
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                            if (state.providers.isEmpty()) {
                                DropdownMenuItem(text = { Text("No providers yet") }, onClick = { providerMenu = false })
                            } else {
                                state.providers.forEach { p ->
                                    DropdownMenuItem(
                                        text = { Text("${p.name} (${p.protocol.badge})") },
                                        onClick = {
                                            onSelectProvider(p.id)
                                            providerMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { modelMenu = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("playground_model_selector")
                        ) {
                            Text(
                                text = state.playgroundModelId.ifBlank { "Pick Model" },
                                color = palette.iceBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                            if (providerModels.isEmpty()) {
                                DropdownMenuItem(text = { Text("No synced models — type below") }, onClick = { modelMenu = false })
                            } else {
                                providerModels.forEach { m ->
                                    DropdownMenuItem(
                                        text = { Text("${m.displayName} (${m.modelId})") },
                                        onClick = {
                                            onSelectModel(m.modelId)
                                            modelMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.playgroundModelId,
                    onValueChange = onSelectModel,
                    label = { Text("Model ID (Synced or direct entry)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("playground_model_input")
                )
            }
        }

        // System instructions & generation controls (strictly gated by protocol/model capability)
        item {
            StudioGlassCard(palette = palette) {
                if (activeProvider?.protocol?.supportsSystemPrompt != false) {
                    OutlinedTextField(
                        value = state.playgroundSystemPrompt,
                        onValueChange = onSystemPromptChange,
                        label = { Text("System Instructions") },
                        minLines = 2,
                        maxLines = 4,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("playground_system_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = state.playgroundPrompt,
                    onValueChange = onPromptChange,
                    label = { Text("Prompt") },
                    placeholder = { Text("Write your prompt to test this custom API...") },
                    minLines = 3,
                    maxLines = 8,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("playground_prompt_input")
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioActionChip(
                        label = if (showAdvancedControls) "Hide Parameters" else "Parameters & Tools",
                        icon = Icons.Outlined.Tune,
                        selected = showAdvancedControls,
                        accent = palette.iceBlue,
                        palette = palette,
                        onClick = { showAdvancedControls = !showAdvancedControls }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onClearReset,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("playground_clear_btn")
                        ) {
                            Icon(Icons.Outlined.ClearAll, contentDescription = "Clear playground", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        if (state.playgroundRunning) {
                            Button(
                                onClick = onStop,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.coralRed),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("playground_stop_btn")
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                onClick = onRun,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("playground_run_btn")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Run", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (showAdvancedControls && activeProvider != null) {
                    val proto = activeProvider.protocol
                    Spacer(modifier = Modifier.height(10.dp))
                    if (proto.supportsMaxTokens) {
                        OutlinedTextField(
                            value = state.playgroundParams.maxOutputTokens?.toString().orEmpty(),
                            onValueChange = { txt ->
                                onUpdateParams { it.copy(maxOutputTokens = txt.trim().toIntOrNull()) }
                            },
                            label = { Text("Max Output Tokens") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (proto.supportsStopSequences) {
                        OutlinedTextField(
                            value = state.playgroundStopInput,
                            onValueChange = onStopSequencesChange,
                            label = { Text("Stop Sequences (comma-separated)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (proto.supportsToolsConfig && activeModelMeta?.supportsTools != false) {
                        OutlinedTextField(
                            value = state.playgroundParams.toolsJson,
                            onValueChange = { txt -> onUpdateParams { it.copy(toolsJson = txt) } },
                            label = { Text("Tools JSON Array (Supported by ${proto.badge})") },
                            minLines = 2,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (proto.supportsSseStreaming && activeProvider.supportsStreamingOverride && activeModelMeta?.supportsStreaming != false) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Streaming Output (SSE)", color = palette.textPrimary, fontSize = 12.5.sp)
                            Switch(
                                checked = state.playgroundParams.streamResponse,
                                onCheckedChange = { v -> onUpdateParams { it.copy(streamResponse = v) } },
                                colors = SwitchDefaults.colors(checkedTrackColor = palette.violet)
                            )
                        }
                    }
                }
            }
        }

        // Inspector Tabs: Output / Request Preview / Raw Response / Recent Runs
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Output", "Request Preview", "Response & Meta", "History (${state.playgroundHistory.size})").forEachIndexed { idx, label ->
                    StudioActionChip(
                        label = label,
                        selected = state.playgroundInspectorTab == idx,
                        accent = palette.iceBlue,
                        palette = palette,
                        onClick = { onSelectInspectorTab(idx) }
                    )
                }
            }
        }

        item {
            when (state.playgroundInspectorTab) {
                0 -> {
                    StudioGlassCard(
                        palette = palette,
                        accentBorder = if (state.playgroundError != null) palette.coralRed.copy(alpha = 0.6f)
                        else palette.violet.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Response Output", fontWeight = FontWeight.Bold, color = palette.textPrimary, fontSize = 13.sp)
                                if (state.playgroundHttpStatus != null) {
                                    StudioStatusBadge(
                                        label = "HTTP ${state.playgroundHttpStatus} · ${state.playgroundLatencyMs}ms",
                                        color = if (state.playgroundError == null) palette.mint else palette.coralRed,
                                        palette = palette
                                    )
                                }
                            }
                            if (state.playgroundStreamingText.isNotBlank()) {
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(state.playgroundStreamingText))
                                        copiedNotice = true
                                    }
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy response", tint = palette.iceBlue)
                                }
                            }
                        }
                        if (copiedNotice) {
                            Text("Copied to clipboard.", fontSize = 11.sp, color = palette.mint)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (state.playgroundRunning) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.iceBlue)
                                Text("Streaming live...", fontSize = 12.sp, color = palette.iceBlue)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        if (state.playgroundError != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.coralRed.copy(alpha = 0.12f))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = state.playgroundError,
                                    fontSize = 12.5.sp,
                                    color = palette.coralRed,
                                    modifier = Modifier.testTag("playground_error_text")
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Text(
                            text = state.playgroundStreamingText.ifBlank {
                                if (state.playgroundError == null) "Output yahan stream hoga..." else ""
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textPrimary,
                            modifier = Modifier.testTag("playground_output_text")
                        )
                        if (state.playgroundUsage.totalTokens > 0) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = buildString {
                                    append("Tokens: in=${state.playgroundUsage.promptTokens}, out=${state.playgroundUsage.completionTokens}, total=${state.playgroundUsage.totalTokens}")
                                    append(if (state.playgroundUsage.exactFromApi) " (API exact)" else " (estimated)")
                                },
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
                1 -> {
                    val prev = state.playgroundPreview
                    StudioGlassCard(palette = palette) {
                        Text("Redacted Request Preview", fontWeight = FontWeight.Bold, color = palette.iceBlue, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        if (prev == null) {
                            Text("Provider select karein preview dekhne ke liye.", fontSize = 12.sp, color = palette.textSecondary)
                        } else {
                            Text(
                                text = "${prev.method} ${prev.redactedUrl}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                color = palette.mint
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Headers:\n" + prev.redactedHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Body:\n${prev.redactedBody}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
                2 -> {
                    StudioGlassCard(palette = palette) {
                        Text("Raw Response & Error Inspection (Redacted)", fontWeight = FontWeight.Bold, color = palette.iceBlue, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = state.playgroundRawResponse.ifBlank { "Run a request to inspect raw response payload." },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = palette.textPrimary
                        )
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.playgroundHistory.isEmpty()) {
                            StudioGlassCard(palette = palette) {
                                Text("No playground runs saved yet.", fontSize = 12.sp, color = palette.textSecondary)
                            }
                        } else {
                            state.playgroundHistory.take(15).forEach { item ->
                                StudioGlassCard(palette = palette, onClick = { onLoadHistoryItem(item) }) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${item.providerName} · ${item.modelId}", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = palette.textPrimary)
                                        StudioStatusBadge(
                                            label = if (item.isError) "Error" else "${item.latencyMs}ms",
                                            color = if (item.isError) palette.coralRed else palette.mint,
                                            palette = palette
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(item.prompt, fontSize = 12.sp, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
