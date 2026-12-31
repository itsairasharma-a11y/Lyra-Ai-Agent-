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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.ModelTraining
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.ProviderHealthStatus
import com.lyra.ai.core.customproviders.model.StudioScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StudioDashboardPanel(
    state: StudioUiState,
    palette: StudioPalette,
    onNavigate: (StudioScreen) -> Unit,
    onNewProvider: () -> Unit,
    onOpenInPlayground: (String) -> Unit,
    onDiscoverModels: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val connectedCount = remember(state.providers) {
        state.providers.count { it.enabled && it.healthStatus == ProviderHealthStatus.CONNECTED }
    }
    val disconnectedCount = remember(state.providers) {
        state.providers.size - connectedCount
    }
    val activeLyraProvider = remember(state.studioPrefs, state.providers) {
        if (state.studioPrefs.routeLyraToStudioProvider) {
            state.providers.firstOrNull { it.id == state.studioPrefs.activeLyraProviderId }
        } else null
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StudioGlassCard(
                palette = palette,
                accentBorder = palette.violet.copy(alpha = 0.55f),
                contentPadding = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "LYRA Custom Provider Studio",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = palette.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (activeLyraProvider != null) {
                                "Active LYRA Route: ${activeLyraProvider.name} (${state.studioPrefs.activeLyraModelId.ifBlank { "default" }})"
                            } else {
                                "Configure unlimited third-party AI APIs, adapters, models, and live streaming."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeLyraProvider != null) palette.iceBlue else palette.textSecondary
                        )
                    }
                    StudioStatusBadge(
                        label = if (activeLyraProvider != null) "LYRA Routed" else "Studio Ready",
                        color = if (activeLyraProvider != null) palette.mint else palette.violet,
                        palette = palette
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onNewProvider,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("studio_dash_add_provider")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New Custom Provider", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onNavigate(StudioScreen.PLAYGROUND) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("studio_dash_open_playground")
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("API Playground", color = palette.textPrimary)
                    }
                    OutlinedButton(
                        onClick = { onNavigate(StudioScreen.ADAPTERS) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("studio_dash_adapters")
                    ) {
                        Icon(Icons.Outlined.Hub, contentDescription = null, tint = palette.mint, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Adapters", color = palette.textPrimary)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioMetricCard(
                    title = "Connected",
                    value = "$connectedCount",
                    subtitle = "$disconnectedCount waiting / offline",
                    icon = Icons.Outlined.CheckCircle,
                    accent = palette.mint,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
                StudioMetricCard(
                    title = "Registered Models",
                    value = "${state.models.size}",
                    subtitle = "Across ${state.providers.size} providers",
                    icon = Icons.Outlined.ModelTraining,
                    accent = palette.iceBlue,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioMetricCard(
                    title = "API Requests",
                    value = "${state.analytics.totalRequests}",
                    subtitle = "${state.analytics.successRatePercent}% success rate",
                    icon = Icons.Outlined.Bolt,
                    accent = palette.violet,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
                StudioMetricCard(
                    title = "Tokens Logged",
                    value = formatCompactCount(state.analytics.totalTokens),
                    subtitle = "${state.analytics.requestsToday} requests today",
                    icon = Icons.Outlined.AutoAwesome,
                    accent = palette.amber,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            StudioSectionHeader(
                title = "Provider Health Overview",
                subtitle = if (state.providers.isEmpty()) "No custom providers configured yet." else "${state.providers.size} saved configurations",
                palette = palette,
                trailing = {
                    StudioActionChip(
                        label = "Explorer",
                        accent = palette.iceBlue,
                        palette = palette,
                        onClick = { onNavigate(StudioScreen.PROVIDERS) }
                    )
                }
            )
        }

        if (state.providers.isEmpty()) {
            item {
                StudioGlassCard(palette = palette) {
                    Text(
                        text = "Configure your first third-party AI API endpoint",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Use Custom Provider Builder to connect any OpenAI-compatible, Responses, Anthropic, Gemini Native, or proprietary REST/HTTP AI website with isolated Android Keystore secret encryption.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(state.providers.take(6), key = { "dash_${it.id}" }) { p ->
                val healthColor = statusColorFor(p.healthStatus, palette)
                val modelCount = state.models.count { it.providerId == p.id }
                StudioGlassCard(
                    palette = palette,
                    onClick = { onOpenInPlayground(p.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = p.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${p.protocol.badge} · $modelCount models · ${p.baseUrl}",
                                fontSize = 11.5.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StudioStatusBadge(
                            label = if (p.lastLatencyMs > 0L && p.healthStatus == ProviderHealthStatus.CONNECTED) {
                                "${p.healthStatus.label} · ${p.lastLatencyMs}ms"
                            } else p.healthStatus.label,
                            color = healthColor,
                            palette = palette
                        )
                    }
                    if (p.lastErrorSummary.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = p.lastErrorSummary,
                            fontSize = 11.sp,
                            color = palette.coralRed,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioActionChip(
                            label = "Playground",
                            icon = Icons.Outlined.PlayArrow,
                            accent = palette.violet,
                            palette = palette,
                            onClick = { onOpenInPlayground(p.id) }
                        )
                        if (p.modelsEndpoint.isNotBlank()) {
                            StudioActionChip(
                                label = "Sync Models",
                                icon = Icons.Outlined.Refresh,
                                accent = palette.iceBlue,
                                palette = palette,
                                onClick = { onDiscoverModels(p.id) }
                            )
                        }
                    }
                }
            }
        }

        item {
            StudioSectionHeader(
                title = "Recent Execution Activity",
                subtitle = "Redacted request & response history",
                palette = palette,
                trailing = {
                    StudioActionChip(
                        label = "Console",
                        icon = Icons.Outlined.Terminal,
                        accent = palette.mint,
                        palette = palette,
                        onClick = { onNavigate(StudioScreen.CONSOLE) }
                    )
                }
            )
        }

        if (state.consoleLogs.isEmpty()) {
            item {
                StudioGlassCard(palette = palette) {
                    Text(
                        text = "Abhi koi API execution log nahi hai. Playground ya Chat route se request run karein.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(state.consoleLogs.take(5), key = { "dash_log_${it.id}" }) { log ->
                val badgeColor = when (log.status) {
                    "SUCCESS" -> palette.mint
                    "CANCELLED" -> palette.amber
                    else -> palette.coralRed
                }
                StudioGlassCard(palette = palette, onClick = { onNavigate(StudioScreen.CONSOLE) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${log.providerName} · ${log.modelId}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${timeFmt.format(Date(log.timestampMs))} · ${log.latencyMs}ms · ${log.totalTokens} tok",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                        StudioStatusBadge(
                            label = log.httpStatus?.let { "HTTP $it" } ?: log.status,
                            color = badgeColor,
                            palette = palette
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StudioProviderExplorerPanel(
    state: StudioUiState,
    palette: StudioPalette,
    hasVaultKey: (String) -> Boolean,
    onSearchChange: (String) -> Unit,
    onFilterChange: (ProviderFilterMode) -> Unit,
    onNewProvider: () -> Unit,
    onEditProvider: (CustomProviderConfig) -> Unit,
    onDuplicateProvider: (String) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onSyncModels: (String) -> Unit,
    onOpenPlayground: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    val filtered = remember(state.providers, state.providerSearch, state.providerFilter) {
        val q = state.providerSearch.trim().lowercase()
        state.providers.filter { p ->
            val matchesQuery = q.isEmpty() ||
                p.name.lowercase().contains(q) ||
                p.baseUrl.lowercase().contains(q) ||
                p.protocol.label.lowercase().contains(q)
            val matchesFilter = when (state.providerFilter) {
                ProviderFilterMode.ALL -> true
                ProviderFilterMode.CONNECTED -> p.enabled && p.healthStatus == ProviderHealthStatus.CONNECTED
                ProviderFilterMode.DISCONNECTED -> p.enabled && p.healthStatus != ProviderHealthStatus.CONNECTED
                ProviderFilterMode.DISABLED -> !p.enabled
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "Provider Explorer",
                subtitle = "${state.providers.size} unlimited custom provider configs",
                palette = palette,
                trailing = {
                    Button(
                        onClick = onNewProvider,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("explorer_add_provider_btn")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        item {
            OutlinedTextField(
                value = state.providerSearch,
                onValueChange = onSearchChange,
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search providers", tint = palette.textSecondary) },
                placeholder = { Text("Search provider name, URL, or protocol...", color = palette.textSecondary) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.violet,
                    unfocusedBorderColor = palette.border,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                ),
                modifier = Modifier.fillMaxWidth().testTag("explorer_search_input")
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProviderFilterMode.entries.forEach { mode ->
                    StudioActionChip(
                        label = mode.label,
                        selected = state.providerFilter == mode,
                        accent = palette.iceBlue,
                        palette = palette,
                        onClick = { onFilterChange(mode) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                StudioGlassCard(palette = palette) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.CloudQueue, contentDescription = null, tint = palette.iceBlue)
                        Text(
                            text = if (state.providers.isEmpty()) {
                                "Abhi koi custom provider add nahi hua hai. 'Add' par tap karke koi bhi AI API configure karein."
                            } else {
                                "Search/filter criteria se koi provider match nahi hua."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { provider ->
                val modelsCount = state.models.count { it.providerId == provider.id }
                val keyPresent = hasVaultKey(provider.id)
                val badgeColor = statusColorFor(provider.healthStatus, palette)
                StudioGlassCard(
                    palette = palette,
                    accentBorder = if (provider.enabled) badgeColor.copy(alpha = 0.4f) else palette.border
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = provider.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                StudioStatusBadge(label = provider.healthStatus.label, color = badgeColor, palette = palette)
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = provider.baseUrl,
                                fontSize = 12.sp,
                                color = palette.iceBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${provider.compatibilityBadge()} · ${provider.authType.label} · ${if (keyPresent) "Vault Key Set" else "No Key"} · $modelsCount models",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = provider.enabled,
                            onCheckedChange = { onToggleEnabled(provider.id, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = palette.violet)
                        )
                    }

                    if (!provider.endpointTrustConfirmed) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = palette.amber, modifier = Modifier.size(14.dp))
                            Text(
                                text = "Endpoint trust confirmation required before sending API key.",
                                fontSize = 11.sp,
                                color = palette.amber
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioActionChip(
                            label = "Playground",
                            icon = Icons.Outlined.PlayArrow,
                            accent = palette.violet,
                            palette = palette,
                            onClick = { onOpenPlayground(provider.id) }
                        )
                        if (provider.modelsEndpoint.isNotBlank()) {
                            StudioActionChip(
                                label = "Sync Models",
                                icon = Icons.Outlined.Refresh,
                                accent = palette.iceBlue,
                                palette = palette,
                                onClick = { onSyncModels(provider.id) }
                            )
                        }
                        IconButton(onClick = { onEditProvider(provider) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit ${provider.name}", tint = palette.textPrimary)
                        }
                        IconButton(onClick = { onDuplicateProvider(provider.id) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Duplicate ${provider.name}", tint = palette.textSecondary)
                        }
                        IconButton(onClick = { pendingDeleteId = provider.id }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete ${provider.name}", tint = palette.coralRed)
                        }
                    }
                }
            }
        }
    }

    val deleteTarget = pendingDeleteId?.let { id -> state.providers.firstOrNull { it.id == id } }
    if (deleteTarget != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            containerColor = palette.surface,
            title = { Text("Delete Provider?", color = palette.textPrimary) },
            text = {
                Text(
                    "Delete '${deleteTarget.name}'? Iska Vault secret aur registered models bhi remove ho jayenge.",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        onDeleteProvider(deleteTarget.id)
                        pendingDeleteId = null
                    }
                ) {
                    Text("Delete", color = palette.coralRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingDeleteId = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

internal fun statusColorFor(status: ProviderHealthStatus, palette: StudioPalette): Color = when (status) {
    ProviderHealthStatus.CONNECTED -> palette.mint
    ProviderHealthStatus.ERROR -> palette.coralRed
    ProviderHealthStatus.NEEDS_TRUST_CONFIRM -> palette.amber
    ProviderHealthStatus.DISABLED -> palette.textSecondary
    ProviderHealthStatus.UNTESTED -> palette.iceBlue
}

internal fun formatCompactCount(count: Long): String = when {
    count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
    else -> count.toString()
}
