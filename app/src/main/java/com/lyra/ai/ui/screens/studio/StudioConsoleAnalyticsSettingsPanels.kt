package com.lyra.ai.ui.screens.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.customproviders.model.ConsoleLogItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StudioLiveConsolePanel(
    state: StudioUiState,
    palette: StudioPalette,
    onFilterChange: (String) -> Unit,
    onSelectLog: (ConsoleLogItem?) -> Unit,
    onRetryLog: (ConsoleLogItem) -> Unit,
    onClearLogs: () -> Unit,
    onBuildExportDiagnostics: suspend () -> String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()) }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val payload = onBuildExportDiagnostics()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    exportStatus = "Redacted diagnostic logs safely exported."
                }.onFailure { err ->
                    exportStatus = "Export fail: ${err.message}"
                }
            }
        }
    }

    val filtered = remember(state.consoleLogs, state.consoleFilter) {
        if (state.consoleFilter == "ALL") state.consoleLogs
        else state.consoleLogs.filter { it.status == state.consoleFilter }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "Live API Console",
                subtitle = "Real-time execution logs with automatic secret redaction.",
                palette = palette,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = { exportLauncher.launch("lyra_studio_diagnostics.json") }) {
                            Icon(Icons.Outlined.Download, contentDescription = "Export redacted diagnostics", tint = palette.iceBlue)
                        }
                        IconButton(onClick = onClearLogs) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear console logs", tint = palette.coralRed)
                        }
                    }
                }
            )
        }

        if (exportStatus != null) {
            item {
                Text(exportStatus.orEmpty(), fontSize = 12.sp, color = palette.mint)
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL", "SUCCESS", "ERROR", "CANCELLED").forEach { st ->
                    StudioActionChip(
                        label = st,
                        selected = state.consoleFilter == st,
                        accent = when (st) {
                            "SUCCESS" -> palette.mint
                            "ERROR" -> palette.coralRed
                            "CANCELLED" -> palette.amber
                            else -> palette.iceBlue
                        },
                        palette = palette,
                        onClick = { onFilterChange(st) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                StudioGlassCard(palette = palette) {
                    Text(
                        text = "Koi matching API execution log nahi mila.",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { log ->
                val color = when (log.status) {
                    "SUCCESS" -> palette.mint
                    "CANCELLED" -> palette.amber
                    else -> palette.coralRed
                }
                StudioGlassCard(
                    palette = palette,
                    accentBorder = color.copy(alpha = 0.45f),
                    onClick = { onSelectLog(log) }
                ) {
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
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${log.httpMethod} ${log.redactedUrl}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.iceBlue,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StudioStatusBadge(
                            label = log.httpStatus?.let { "HTTP $it" } ?: log.status,
                            color = color,
                            palette = palette
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${timeFmt.format(Date(log.timestampMs))} · ${log.latencyMs}ms · ${log.totalTokens} tokens",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )
                        if (log.status != "SUCCESS") {
                            StudioActionChip(
                                label = "Retry in Playground",
                                icon = Icons.Outlined.Replay,
                                accent = palette.violet,
                                palette = palette,
                                onClick = { onRetryLog(log) }
                            )
                        }
                    }
                    if (log.errorDetail.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = log.errorDetail,
                            fontSize = 11.5.sp,
                            color = palette.coralRed,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    val selected = state.selectedConsoleLog
    if (selected != null) {
        AlertDialog(
            onDismissRequest = { onSelectLog(null) },
            containerColor = palette.surface,
            title = {
                Text("${selected.providerName} · ${selected.httpStatus ?: selected.status}", color = palette.textPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("URL: ${selected.redactedUrl}", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.iceBlue)
                    Text("Headers (Redacted):\n${selected.redactedHeaders}", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = palette.textSecondary)
                    Text("Request:\n${selected.redactedRequestBody}", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = palette.textPrimary)
                    if (selected.redactedResponseBody.isNotBlank()) {
                        Text("Response:\n${selected.redactedResponseBody}", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = palette.mint)
                    }
                    if (selected.errorDetail.isNotBlank()) {
                        Text("Error:\n${selected.errorDetail}", fontSize = 11.5.sp, color = palette.coralRed)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSelectLog(null) }) { Text("Close", color = palette.iceBlue) }
            }
        )
    }
}

@Composable
fun StudioUsageAnalyticsPanel(
    state: StudioUiState,
    palette: StudioPalette,
    onClearUsage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val analytics = state.analytics
    val dailyRatio = (analytics.requestsToday.toFloat() / state.studioPrefs.dailyRequestWarningLimit.coerceAtLeast(1)).coerceIn(0f, 1f)
    val monthlyTokenRatio = (analytics.tokensLast30Days.toFloat() / state.studioPrefs.monthlyTokenWarningLimit.coerceAtLeast(1)).coerceIn(0f, 1f)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "Usage & Analytics",
                subtitle = "Provider/model request counts, token throughput, latency, and documented costs.",
                palette = palette,
                trailing = {
                    IconButton(onClick = onClearUsage) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Reset analytics", tint = palette.coralRed)
                    }
                }
            )
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioMetricCard(
                    title = "Success Rate",
                    value = "${analytics.successRatePercent}%",
                    subtitle = "${analytics.successCount} ok · ${analytics.errorCount} err · ${analytics.cancelledCount} stop",
                    icon = Icons.Outlined.Analytics,
                    accent = palette.mint,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
                StudioMetricCard(
                    title = "Known Cost",
                    value = analytics.totalKnownCostUsd?.let { String.format(Locale.US, "$%.4f", it) } ?: "N/A",
                    subtitle = if (analytics.totalKnownCostUsd != null) "From model pricing" else "Set $/1M in Model Explorer",
                    icon = Icons.Outlined.Analytics,
                    accent = palette.iceBlue,
                    palette = palette,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text("Usage Limits & Warnings", fontWeight = FontWeight.Bold, color = palette.textPrimary, fontSize = 13.5.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Daily Requests", fontSize = 12.sp, color = palette.textSecondary)
                    Text(
                        "${analytics.requestsToday} / ${state.studioPrefs.dailyRequestWarningLimit}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (dailyRatio >= 0.85f) palette.amber else palette.iceBlue
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { dailyRatio },
                    color = if (dailyRatio >= 0.85f) palette.amber else palette.iceBlue,
                    trackColor = palette.bgDeep,
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50))
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("30-Day Tokens", fontSize = 12.sp, color = palette.textSecondary)
                    Text(
                        "${formatCompactCount(analytics.tokensLast30Days)} / ${formatCompactCount(state.studioPrefs.monthlyTokenWarningLimit.toLong())}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (monthlyTokenRatio >= 0.85f) palette.coralRed else palette.violet
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { monthlyTokenRatio },
                    color = if (monthlyTokenRatio >= 0.85f) palette.coralRed else palette.violet,
                    trackColor = palette.bgDeep,
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50))
                )
                if (dailyRatio >= 0.85f || monthlyTokenRatio >= 0.85f) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = palette.amber, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Configured Studio warning threshold ke paas ya upar pahunch chuka hai.",
                            fontSize = 11.5.sp,
                            color = palette.amber
                        )
                    }
                }
            }
        }

        item {
            StudioSectionHeader(title = "Provider-wise Usage", palette = palette)
        }
        if (analytics.byProvider.isEmpty()) {
            item {
                StudioGlassCard(palette = palette) {
                    Text("No usage records yet.", fontSize = 12.sp, color = palette.textSecondary)
                }
            }
        } else {
            items(analytics.byProvider, key = { "u_p_${it.providerId}" }) { p ->
                StudioGlassCard(palette = palette) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(p.providerName, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text("${p.requestCount} reqs · ${p.avgLatencyMs}ms avg", fontSize = 11.5.sp, color = palette.iceBlue)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Tokens: ${formatCompactCount(p.totalTokens)} · OK: ${p.successCount} · Err: ${p.errorCount}" +
                            (p.knownCostUsd?.let { String.format(Locale.US, " · $%.4f", it) } ?: ""),
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }
            }
        }

        item {
            StudioSectionHeader(title = "Model-wise Usage", palette = palette)
        }
        items(analytics.byModel, key = { "u_m_${it.providerId}_${it.modelId}" }) { m ->
            StudioGlassCard(palette = palette) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${m.providerName} · ${m.modelId}", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    Text("${m.successRatePercent}% ok", fontSize = 11.5.sp, color = palette.mint)
                }
                Text(
                    text = "${m.requestCount} runs · ${formatCompactCount(m.totalTokens)} tokens" +
                        (m.knownCostUsd?.let { String.format(Locale.US, " · $%.4f", it) } ?: ""),
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
fun StudioSettingsPanel(
    state: StudioUiState,
    palette: StudioPalette,
    hasVaultKey: (String) -> Boolean,
    maskedVaultKey: (String) -> String?,
    onSetDefaultProviderModel: (String, String) -> Unit,
    onSetLyraRouting: (Boolean, String, String) -> Unit,
    onSetFallbackToGemini: (Boolean) -> Unit,
    onSetSecurityPolicies: (Boolean, Boolean) -> Unit,
    onSetUsageLimits: (Int, Int) -> Unit,
    onSetReducedMotion: (Boolean) -> Unit,
    onSetMidnightTheme: (Boolean) -> Unit,
    onDeleteVaultSecret: (String) -> Unit,
    onBuildSafeExport: suspend () -> String,
    onImportSafeJson: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sp = state.studioPrefs
    var providerMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var selectedRouteProvId by remember(sp.activeLyraProviderId, state.providers) {
        mutableStateOf(sp.activeLyraProviderId.ifBlank { sp.defaultProviderId.ifBlank { state.providers.firstOrNull()?.id.orEmpty() } })
    }
    var selectedRouteModelId by remember(sp.activeLyraModelId, selectedRouteProvId, state.models) {
        mutableStateOf(
            sp.activeLyraModelId.ifBlank {
                state.models.firstOrNull { it.providerId == selectedRouteProvId }?.modelId.orEmpty()
            }
        )
    }
    var dailyLimitInput by remember(sp.dailyRequestWarningLimit) { mutableStateOf(sp.dailyRequestWarningLimit.toString()) }
    var monthlyTokenInput by remember(sp.monthlyTokenWarningLimit) { mutableStateOf(sp.monthlyTokenWarningLimit.toString()) }
    var fileFeedback by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = onBuildSafeExport()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }.onSuccess {
                    fileFeedback = "Provider configurations exported cleanly (0 secrets included)."
                }.onFailure { err ->
                    fileFeedback = "Export failed: ${err.message}"
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.onSuccess { raw ->
                if (raw.isNotBlank()) onImportSafeJson(raw)
            }.onFailure { err ->
                fileFeedback = "Import read error: ${err.message}"
            }
        }
    }

    val selectedProvider = state.providers.firstOrNull { it.id == selectedRouteProvId }
    val modelsForSelected = state.models.filter { it.providerId == selectedRouteProvId }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "Studio Settings",
                subtitle = "LYRA integration, optional Gemini fallback, isolated credential vault, security & config portability.",
                palette = palette
            )
        }

        item {
            StudioGlassCard(palette = palette, accentBorder = palette.violet.copy(alpha = 0.45f)) {
                Text("LYRA Unified Brain Integration", fontWeight = FontWeight.Bold, color = palette.iceBlue, fontSize = 14.sp)
                Text(
                    text = "Jab enabled ho, LYRA Chat, Agents, Coding Assistant aur Skill Instructions selected Custom Provider use karengi (Voice Live aur existing Gemini keys bilkul intact rahenge).",
                    fontSize = 11.5.sp,
                    color = palette.textSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(onClick = { providerMenu = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(selectedProvider?.name ?: "Select Provider", color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                            state.providers.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.name) },
                                    onClick = {
                                        selectedRouteProvId = p.id
                                        selectedRouteModelId = state.models.firstOrNull { it.providerId == p.id }?.modelId.orEmpty()
                                        providerMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(onClick = { modelMenu = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(selectedRouteModelId.ifBlank { "Select Model" }, color = palette.iceBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                            modelsForSelected.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m.modelId) },
                                    onClick = {
                                        selectedRouteModelId = m.modelId
                                        modelMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Route LYRA to Custom Studio Provider", color = palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Current: ${if (sp.routeLyraToStudioProvider) "${selectedProvider?.name ?: "?"} · $selectedRouteModelId" else "Built-in Voice Engine"}", fontSize = 11.sp, color = palette.textSecondary)
                    }
                    Switch(
                        checked = sp.routeLyraToStudioProvider,
                        onCheckedChange = { enabled ->
                            onSetLyraRouting(enabled, selectedRouteProvId, selectedRouteModelId)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.violet),
                        modifier = Modifier.testTag("studio_settings_route_lyra_switch")
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Optional Gemini Fallback on Error", color = palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("OFF by default taaki custom provider errors clearly dikhein. ON karne par error pe Gemini try hoga.", fontSize = 11.sp, color = palette.textSecondary)
                    }
                    Switch(
                        checked = sp.fallbackToGeminiOnError,
                        onCheckedChange = onSetFallbackToGemini,
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.amber),
                        modifier = Modifier.testTag("studio_settings_gemini_fallback_switch")
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                StudioActionChip(
                    label = "Set as Studio Default Provider & Model",
                    accent = palette.iceBlue,
                    palette = palette,
                    onClick = { onSetDefaultProviderModel(selectedRouteProvId, selectedRouteModelId) }
                )
            }
        }

        item {
            StudioGlassCard(palette = palette, accentBorder = palette.mint.copy(alpha = 0.4f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = palette.mint, modifier = Modifier.size(18.dp))
                    Text("Security & Network Policies", fontWeight = FontWeight.Bold, color = palette.mint, fontSize = 13.5.sp)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enforce HTTPS Only (recommended)", color = palette.textPrimary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = sp.enforceHttpsOnly,
                        onCheckedChange = { onSetSecurityPolicies(it, sp.blockPrivateNetworks) },
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.mint)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Block Private / Loopback IPs (SSRF guard)", color = palette.textPrimary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = sp.blockPrivateNetworks,
                        onCheckedChange = { onSetSecurityPolicies(sp.enforceHttpsOnly, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.mint)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Studio Dark Midnight Theme (#080B15)", color = palette.textPrimary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = sp.useStudioDarkMidnightTheme,
                        onCheckedChange = onSetMidnightTheme,
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.violet)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Reduced Motion Animations", color = palette.textPrimary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = sp.reducedMotion,
                        onCheckedChange = onSetReducedMotion,
                        colors = SwitchDefaults.colors(checkedTrackColor = palette.violet)
                    )
                }
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text("Usage Warning Thresholds", fontWeight = FontWeight.Bold, color = palette.textPrimary, fontSize = 13.5.sp)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dailyLimitInput,
                        onValueChange = { dailyLimitInput = it },
                        label = { Text("Daily Requests") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = palette.textPrimary, unfocusedTextColor = palette.textPrimary),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = monthlyTokenInput,
                        onValueChange = { monthlyTokenInput = it },
                        label = { Text("Monthly Tokens") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = palette.textPrimary, unfocusedTextColor = palette.textPrimary),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        onSetUsageLimits(
                            monthlyTokenInput.toIntOrNull() ?: sp.monthlyTokenWarningLimit,
                            dailyLimitInput.toIntOrNull() ?: sp.dailyRequestWarningLimit
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.violet),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Save Thresholds")
                }
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Key, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(18.dp))
                    Text("Studio Credential Vault (Isolated from Gemini)", fontWeight = FontWeight.Bold, color = palette.textPrimary, fontSize = 13.5.sp)
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (state.providers.isEmpty()) {
                    Text("No custom provider secrets stored.", fontSize = 12.sp, color = palette.textSecondary)
                } else {
                    state.providers.forEach { p ->
                        val hasKey = hasVaultKey(p.id)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(
                                    text = if (hasKey) "Encrypted: ${maskedVaultKey(p.id) ?: "••••"}" else "No secret stored",
                                    fontSize = 11.sp,
                                    color = if (hasKey) palette.mint else palette.textSecondary
                                )
                            }
                            if (hasKey) {
                                IconButton(onClick = { onDeleteVaultSecret(p.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Wipe secret for ${p.name}", tint = palette.coralRed)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            StudioGlassCard(palette = palette) {
                Text("Import & Safe Export Configurations", fontWeight = FontWeight.Bold, color = palette.textPrimary, fontSize = 13.5.sp)
                Text(
                    text = "Exports exclude all API keys (`secretsIncluded: false`). Imported providers always require endpoint trust confirmation.",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("lyra_custom_providers.json") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, tint = palette.iceBlue, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export JSON", color = palette.textPrimary)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Upload, contentDescription = null, tint = palette.violet, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import JSON", color = palette.textPrimary)
                    }
                }
                if (fileFeedback != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(fileFeedback.orEmpty(), fontSize = 11.5.sp, color = palette.mint)
                }
            }
        }
    }
}
