package com.lyra.ai.ui.screens.studio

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.ProtocolType

@Composable
fun StudioProviderBuilderPanel(
    draft: ProviderBuilderDraft,
    palette: StudioPalette,
    onUpdateDraft: ((ProviderBuilderDraft) -> ProviderBuilderDraft) -> Unit,
    onApplyProtocolDefaults: (ProtocolType) -> Unit,
    onSave: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var showSecret by remember { mutableStateOf(false) }
    var headerKeyInput by remember { mutableStateOf("") }
    var headerValInput by remember { mutableStateOf("") }
    var queryKeyInput by remember { mutableStateOf("") }
    var queryValInput by remember { mutableStateOf("") }
    var methodDropdown by remember { mutableStateOf(false) }

    val customHeadersMap = remember(draft.customHeadersJson) {
        CustomProviderConfig.parseStringMap(draft.customHeadersJson)
    }
    val queryParamsMap = remember(draft.queryParamsJson) {
        CustomProviderConfig.parseStringMap(draft.queryParamsJson)
    }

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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StudioSectionHeader(
                title = if (draft.isEditingExisting) "Edit Custom Provider" else "Custom Provider Builder",
                subtitle = "Configure any AI API specification, authentication scheme, endpoints, and JSON extraction paths.",
                palette = palette
            )
        }

        item {
            StudioGlassCard(palette = palette) {
                Text(
                    text = "1. API Protocol Adapter",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.iceBlue
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProtocolType.entries.forEach { proto ->
                        StudioActionChip(
                            label = proto.label,
                            selected = draft.protocol == proto,
                            accent = palette.violet,
                            palette = palette,
                            onClick = { onApplyProtocolDefaults(proto) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (draft.protocol.isStandardProtocol) {
                        "Standard protocol (${draft.protocol.label}) — compatible with standard endpoints, headers, and SSE format."
                    } else {
                        "Proprietary / Custom REST mapping — configure HTTP method, custom body template, and JSON extraction paths."
                    },
                    fontSize = 11.5.sp,
                    color = palette.textSecondary
                )
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text(
                    text = "2. Provider Identity & URLs",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.iceBlue
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { v -> onUpdateDraft { it.copy(name = v) } },
                    label = { Text("Provider Name *") },
                    placeholder = { Text("e.g. My Custom Gateway") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("builder_name_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.baseUrl,
                    onValueChange = { v -> onUpdateDraft { it.copy(baseUrl = v) } },
                    label = { Text("API Base URL * (HTTPS recommended)") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("builder_baseurl_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.websiteUrl,
                    onValueChange = { v -> onUpdateDraft { it.copy(websiteUrl = v) } },
                    label = { Text("Website / Docs URL (Optional)") },
                    placeholder = { Text("https://example.com/docs") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            StudioGlassCard(palette = palette, accentBorder = palette.mint.copy(alpha = 0.4f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = palette.mint, modifier = Modifier.size(18.dp))
                    Text(
                        text = "3. Authentication & Isolated Keystore Vault",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.mint
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AuthType.entries.forEach { auth ->
                        StudioActionChip(
                            label = auth.label,
                            selected = draft.authType == auth,
                            accent = palette.mint,
                            palette = palette,
                            onClick = {
                                onUpdateDraft {
                                    it.copy(
                                        authType = auth,
                                        authHeaderName = auth.defaultHeaderName.ifBlank { it.authHeaderName },
                                        authHeaderPrefix = auth.defaultPrefix
                                    )
                                }
                            }
                        )
                    }
                }
                if (draft.authType != AuthType.NONE) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = draft.apiKeyInput,
                        onValueChange = { v -> onUpdateDraft { it.copy(apiKeyInput = v, clearStoredKey = false) } },
                        label = {
                            Text(
                                if (draft.hasStoredSecret && !draft.clearStoredKey) {
                                    "API Key (Saved: ${draft.maskedStoredSecret} · enter new to replace)"
                                } else "API Key / Secret Token"
                            )
                        },
                        leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null, tint = palette.mint) },
                        trailingIcon = {
                            IconButton(onClick = { showSecret = !showSecret }) {
                                Icon(
                                    if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = "Toggle key visibility",
                                    tint = palette.textSecondary
                                )
                            }
                        },
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("builder_apikey_input")
                    )
                    if (draft.hasStoredSecret && !draft.clearStoredKey) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Stored safely inside Studio AES-GCM Vault (separate from Gemini keys).",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            StudioActionChip(
                                label = "Clear Key",
                                accent = palette.coralRed,
                                palette = palette,
                                onClick = { onUpdateDraft { it.copy(clearStoredKey = true, apiKeyInput = "") } }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (draft.authType == AuthType.QUERY_PARAM) {
                        OutlinedTextField(
                            value = draft.authQueryParamName,
                            onValueChange = { v -> onUpdateDraft { it.copy(authQueryParamName = v) } },
                            label = { Text("Auth Query Param Name (e.g. key)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft.authHeaderName,
                                onValueChange = { v -> onUpdateDraft { it.copy(authHeaderName = v) } },
                                label = { Text("Header Name") },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = draft.authHeaderPrefix,
                                onValueChange = { v -> onUpdateDraft { it.copy(authHeaderPrefix = v) } },
                                label = { Text("Prefix (e.g. Bearer )") },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text(
                    text = "4. Endpoints & HTTP Configuration",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.iceBlue
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        OutlinedButton(
                            onClick = { methodDropdown = true },
                            modifier = Modifier.heightIn(min = 52.dp)
                        ) {
                            Text(draft.httpMethod, fontWeight = FontWeight.Bold, color = palette.iceBlue)
                        }
                        DropdownMenu(expanded = methodDropdown, onDismissRequest = { methodDropdown = false }) {
                            listOf("POST", "GET", "PUT", "PATCH").forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m) },
                                    onClick = {
                                        onUpdateDraft { it.copy(httpMethod = m) }
                                        methodDropdown = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draft.chatEndpoint,
                        onValueChange = { v -> onUpdateDraft { it.copy(chatEndpoint = v) } },
                        label = { Text("Chat / Completion Path") },
                        placeholder = { Text("/chat/completions") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.modelsEndpoint,
                    onValueChange = { v -> onUpdateDraft { it.copy(modelsEndpoint = v) } },
                    label = { Text("Models Discovery Endpoint (Optional)") },
                    placeholder = { Text("/models") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.streamingEndpoint,
                    onValueChange = { v -> onUpdateDraft { it.copy(streamingEndpoint = v) } },
                    label = { Text("Streaming Endpoint (Optional)") },
                    placeholder = { Text("/chat/completions") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft.timeoutSec.toString(),
                        onValueChange = { v ->
                            v.toIntOrNull()?.let { sec -> onUpdateDraft { it.copy(timeoutSec = sec) } }
                        },
                        label = { Text("Timeout (sec)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = draft.maxRetries.toString(),
                        onValueChange = { v ->
                            v.toIntOrNull()?.let { r -> onUpdateDraft { it.copy(maxRetries = r.coerceIn(0, 4)) } }
                        },
                        label = { Text("Retries (0-4)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable SSE Streaming Support", color = palette.textPrimary, fontSize = 13.sp)
                    Switch(
                        checked = draft.supportsStreamingOverride,
                        onCheckedChange = { v -> onUpdateDraft { it.copy(supportsStreamingOverride = v) } },
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.violet)
                    )
                }
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text(
                    text = "5. Custom Headers & Query Parameters",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.iceBlue
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = headerKeyInput,
                        onValueChange = { headerKeyInput = it },
                        label = { Text("Header Key") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = headerValInput,
                        onValueChange = { headerValInput = it },
                        label = { Text("Header Value") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (headerKeyInput.isNotBlank()) {
                                val updated = customHeadersMap.toMutableMap().apply {
                                    put(headerKeyInput.trim(), headerValInput.trim())
                                }
                                onUpdateDraft { it.copy(customHeadersJson = CustomProviderConfig.serializeStringMap(updated)) }
                                headerKeyInput = ""
                                headerValInput = ""
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add custom header", tint = palette.mint)
                    }
                }
                customHeadersMap.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("$k: $v", fontSize = 12.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            val updated = customHeadersMap.toMutableMap().apply { remove(k) }
                            onUpdateDraft { it.copy(customHeadersJson = CustomProviderConfig.serializeStringMap(updated)) }
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove header $k", tint = palette.coralRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = queryKeyInput,
                        onValueChange = { queryKeyInput = it },
                        label = { Text("Query Key") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = queryValInput,
                        onValueChange = { queryValInput = it },
                        label = { Text("Query Value") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (queryKeyInput.isNotBlank()) {
                                val updated = queryParamsMap.toMutableMap().apply {
                                    put(queryKeyInput.trim(), queryValInput.trim())
                                }
                                onUpdateDraft { it.copy(queryParamsJson = CustomProviderConfig.serializeStringMap(updated)) }
                                queryKeyInput = ""
                                queryValInput = ""
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add query parameter", tint = palette.mint)
                    }
                }
                queryParamsMap.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("?$k=$v", fontSize = 12.sp, color = palette.iceBlue, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            val updated = queryParamsMap.toMutableMap().apply { remove(k) }
                            onUpdateDraft { it.copy(queryParamsJson = CustomProviderConfig.serializeStringMap(updated)) }
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove query $k", tint = palette.coralRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text(
                    text = "6. Custom Request Body & JSON Response Mapping",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.iceBlue
                )
                Text(
                    text = "Variables: {{model}}, {{prompt}}, {{system}}, {{messages_json}}, {{temperature}}, {{max_tokens}}, {{stream}}. Leave empty to use protocol adapter defaults.",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = draft.requestBodyTemplate,
                    onValueChange = { v -> onUpdateDraft { it.copy(requestBodyTemplate = v) } },
                    label = { Text("Custom JSON Body Template (Optional)") },
                    minLines = 3,
                    maxLines = 6,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.responseExtractPath,
                    onValueChange = { v -> onUpdateDraft { it.copy(responseExtractPath = v) } },
                    label = { Text("Response JSON Path (e.g. choices[0].message.content)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.streamDeltaPath,
                    onValueChange = { v -> onUpdateDraft { it.copy(streamDeltaPath = v) } },
                    label = { Text("Stream Delta Path (e.g. choices[0].delta.content)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft.errorMessagePath,
                        onValueChange = { v -> onUpdateDraft { it.copy(errorMessagePath = v) } },
                        label = { Text("Error Path") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = draft.usagePath,
                        onValueChange = { v -> onUpdateDraft { it.copy(usagePath = v) } },
                        label = { Text("Usage Path") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onSave(false) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("builder_save_button")
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Provider", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onSave(true) },
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("builder_save_and_models")
                ) {
                    Text("Save & Sync Models", color = palette.iceBlue, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun StudioProtocolAdaptersPanel(
    palette: StudioPalette,
    providers: List<CustomProviderConfig>,
    onCreateFromProtocol: (ProtocolType) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "Protocol Adapter Engine",
                subtitle = "Independent adapters distinguishing Standard API compatibility from Proprietary custom REST mappings.",
                palette = palette
            )
        }

        items(ProtocolType.entries, key = { it.name }) { proto ->
            val usageCount = providers.count { it.protocol == proto }
            val compatColor = if (proto.isStandardProtocol) palette.mint else palette.amber
            StudioGlassCard(
                palette = palette,
                accentBorder = compatColor.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = proto.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "${proto.defaultHttpMethod} ${proto.defaultChatPath} · $usageCount configured",
                            fontSize = 11.5.sp,
                            color = palette.textSecondary
                        )
                    }
                    StudioStatusBadge(
                        label = if (proto.isStandardProtocol) "Standard Protocol" else "Proprietary Mapping",
                        color = compatColor,
                        palette = palette
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CapabilityFlagChip("System Prompt", proto.supportsSystemPrompt, palette)
                    CapabilityFlagChip("Temperature", proto.supportsTemperature, palette)
                    CapabilityFlagChip("Top-P", proto.supportsTopP, palette)
                    CapabilityFlagChip("Stop Seq", proto.supportsStopSequences, palette)
                    CapabilityFlagChip("Tools JSON", proto.supportsToolsConfig, palette)
                    CapabilityFlagChip("JSON Mode", proto.supportsStructuredOutput, palette)
                    CapabilityFlagChip("SSE Stream", proto.supportsSseStreaming, palette)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (proto.defaultModelsPath.isNotBlank()) "Models: GET ${proto.defaultModelsPath}" else "Models: Manual registration",
                        fontSize = 11.sp,
                        color = palette.iceBlue
                    )
                    Button(
                        onClick = { onCreateFromProtocol(proto) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Create With Adapter", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityFlagChip(label: String, supported: Boolean, palette: StudioPalette) {
    val c = if (supported) palette.iceBlue else palette.textSecondary.copy(alpha = 0.5f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.copy(alpha = 0.14f))
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (supported) "✓ $label" else "— $label",
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = c
        )
    }
}
