package com.lyra.ai.ui.screens.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.StudioScreen

@Composable
fun StudioRightInspectorPanel(
    state: StudioUiState,
    palette: StudioPalette,
    hasVaultKey: (String) -> Boolean,
    onUpdateParams: ((GenerationParams) -> GenerationParams) -> Unit,
    onEditProvider: (CustomProviderConfig) -> Unit,
    onToggleLyraRoute: (Boolean, String, String) -> Unit,
    onOpenConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeProvider = state.providers.firstOrNull { it.id == state.playgroundProviderId }
    val activeModelMeta = state.models.firstOrNull {
        it.providerId == state.playgroundProviderId && it.modelId == state.playgroundModelId
    }
    val isRoutedHere = state.studioPrefs.routeLyraToStudioProvider &&
        state.studioPrefs.activeLyraProviderId == state.playgroundProviderId &&
        state.studioPrefs.activeLyraModelId == state.playgroundModelId

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(palette.surface.copy(alpha = 0.92f))
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Tune, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(18.dp))
            Text(
                text = "Configuration Inspector",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
        }

        if (activeProvider == null) {
            StudioGlassCard(palette = palette) {
                Text(
                    text = "Select or create a custom provider to inspect protocol capabilities, key status, and parameters.",
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        } else {
            StudioGlassCard(palette = palette, accentBorder = palette.violet.copy(alpha = 0.4f)) {
                Text(
                    text = activeProvider.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${activeProvider.protocol.label} · ${activeProvider.httpMethod}",
                    fontSize = 11.sp,
                    color = palette.iceBlue
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Key, contentDescription = null, tint = palette.mint, modifier = Modifier.size(14.dp))
                    Text(
                        text = if (hasVaultKey(activeProvider.id)) "Vault secret encrypted" else "No API key saved",
                        fontSize = 11.sp,
                        color = if (hasVaultKey(activeProvider.id)) palette.mint else palette.amber
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(14.dp))
                    Text(
                        text = if (activeProvider.endpointTrustConfirmed) "Endpoint trust confirmed" else "Trust confirmation pending",
                        fontSize = 11.sp,
                        color = if (activeProvider.endpointTrustConfirmed) palette.mint else palette.amber
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioActionChip(
                        label = "Edit Spec",
                        accent = palette.iceBlue,
                        palette = palette,
                        onClick = { onEditProvider(activeProvider) }
                    )
                    if (state.playgroundModelId.isNotBlank()) {
                        StudioActionChip(
                            label = if (isRoutedHere) "LYRA Active" else "Use in LYRA",
                            selected = isRoutedHere,
                            accent = palette.mint,
                            palette = palette,
                            onClick = { onToggleLyraRoute(!isRoutedHere, activeProvider.id, state.playgroundModelId) }
                        )
                    }
                }
            }

            if (activeModelMeta != null) {
                StudioGlassCard(palette = palette) {
                    Text(
                        text = "Model Metadata (${activeModelMeta.capabilitySource.label})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append("Context: ${activeModelMeta.contextWindow ?: "Unknown"}")
                            append(" · Max Out: ${activeModelMeta.maxOutputTokens ?: "Unknown"}")
                        },
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CapabilityPill("Stream", activeModelMeta.supportsStreaming, palette)
                        CapabilityPill("Vision", activeModelMeta.supportsVision, palette)
                        CapabilityPill("Audio", activeModelMeta.supportsAudio, palette)
                        CapabilityPill("Tools", activeModelMeta.supportsTools, palette)
                        CapabilityPill("JSON", activeModelMeta.supportsStructuredOutput, palette)
                    }
                }
            }

            StudioGlassCard(palette = palette) {
                Text(
                    text = "Run Parameters",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = palette.textPrimary
                )
                if (activeProvider.protocol.supportsTemperature) {
                    val temp = state.playgroundParams.temperature ?: 0.7f
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Temperature", fontSize = 11.5.sp, color = palette.textSecondary)
                        Text(String.format("%.2f", temp), fontSize = 11.5.sp, color = palette.iceBlue, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = temp,
                        onValueChange = { v -> onUpdateParams { it.copy(temperature = v) } },
                        valueRange = 0f..2f,
                        colors = SliderDefaults.colors(thumbColor = palette.violet, activeTrackColor = palette.violet)
                    )
                }
                if (activeProvider.protocol.supportsTopP) {
                    val topP = state.playgroundParams.topP ?: 1.0f
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Top-P", fontSize = 11.5.sp, color = palette.textSecondary)
                        Text(String.format("%.2f", topP), fontSize = 11.5.sp, color = palette.iceBlue, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = topP,
                        onValueChange = { v -> onUpdateParams { it.copy(topP = v) } },
                        valueRange = 0.05f..1f,
                        colors = SliderDefaults.colors(thumbColor = palette.iceBlue, activeTrackColor = palette.iceBlue)
                    )
                }
                if (activeProvider.protocol.supportsSseStreaming && activeProvider.supportsStreamingOverride) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Stream SSE", fontSize = 12.sp, color = palette.textPrimary)
                        Switch(
                            checked = state.playgroundParams.streamResponse,
                            onCheckedChange = { v -> onUpdateParams { it.copy(streamResponse = v) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = palette.violet)
                        )
                    }
                }
                if (activeProvider.protocol.supportsStructuredOutput && activeModelMeta?.supportsStructuredOutput != false) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Structured JSON", fontSize = 12.sp, color = palette.textPrimary)
                        Switch(
                            checked = state.playgroundParams.structuredJsonMode,
                            onCheckedChange = { v -> onUpdateParams { it.copy(structuredJsonMode = v) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = palette.iceBlue)
                        )
                    }
                }
            }

            StudioActionChip(
                label = "Open Live Console",
                icon = Icons.Outlined.Terminal,
                accent = palette.mint,
                palette = palette,
                onClick = onOpenConsole,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun CapabilityPill(label: String, value: Boolean?, palette: StudioPalette) {
    val (text, color) = when (value) {
        true -> "$label: Yes" to palette.mint
        false -> "$label: No" to palette.coralRed
        null -> "$label: Unknown" to palette.textSecondary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(text = text, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
fun StudioBottomExecutionBar(
    state: StudioUiState,
    palette: StudioPalette,
    onToggleExpand: () -> Unit,
    onStopActiveRun: () -> Unit,
    onOpenFullConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestLog = state.consoleLogs.firstOrNull()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.surface)
            .border(1.dp, palette.border.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("studio_bottom_console_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Terminal, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(16.dp))
                Text(
                    text = when {
                        state.playgroundRunning -> "Streaming ${state.playgroundModelId}..."
                        latestLog != null -> "Last: ${latestLog.providerName} · ${latestLog.httpStatus ?: latestLog.status} · ${latestLog.latencyMs}ms"
                        else -> "Execution Console (Idle)"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.playgroundRunning) {
                    IconButton(onClick = onStopActiveRun, modifier = Modifier.testTag("studio_bottom_stop_btn")) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Stop active request", tint = palette.coralRed)
                    }
                }
                IconButton(onClick = onToggleExpand) {
                    Icon(
                        imageVector = if (state.bottomConsoleExpanded) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                        contentDescription = "Toggle execution console",
                        tint = palette.textSecondary
                    )
                }
            }
        }

        AnimatedVisibility(visible = state.bottomConsoleExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.bgDeep)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.consoleLogs.isEmpty()) {
                    Text(
                        text = "No API calls executed yet.",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                } else {
                    state.consoleLogs.take(4).forEach { log ->
                        val stColor = when (log.status) {
                            "SUCCESS" -> palette.mint
                            "CANCELLED" -> palette.amber
                            else -> palette.coralRed
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "[${log.httpStatus ?: log.status}] ${log.httpMethod} ${log.redactedUrl}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = stColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${log.latencyMs}ms · ${log.totalTokens}t",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onOpenFullConsole) {
                        Text("Open Full Live Console →", color = palette.iceBlue, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun EndpointTrustConfirmationDialog(
    provider: CustomProviderConfig,
    actionLabel: String,
    palette: StudioPalette,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = palette.amber)
                Text("Confirm Custom Endpoint", color = palette.textPrimary, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Action: $actionLabel",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.iceBlue
                )
                Text(
                    text = "Aapki encrypted API key (${provider.authType.label}) is endpoint par bheji jayegi:",
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.bgDeep)
                        .border(1.dp, palette.amber.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "${provider.baseUrl}${provider.chatEndpoint}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = palette.textPrimary
                    )
                }
                Text(
                    text = "Confirm karein ki yeh aapka trusted provider domain hai. Endpoint change hone par dubara confirmation maangi jayegi.",
                    fontSize = 11.5.sp,
                    color = palette.textSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                modifier = Modifier.testTag("trust_confirm_button")
            ) {
                Text("Trust & Continue", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textSecondary)
            }
        }
    )
}
