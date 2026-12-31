package com.lyra.ai.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.outlined.Key
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lyra.ai.core.config.FeatureFlags
import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.data.PauseAfterSpeak
import com.lyra.ai.core.data.VoicePreset
import com.lyra.ai.core.data.VoiceStylePreset
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmProviderType
import com.lyra.ai.core.voice.GeminiLiveClient
import com.lyra.ai.core.voice.LiveNarrationPlayer
import com.lyra.ai.core.voice.LiveVoiceState
import com.lyra.ai.core.voice.LyraLiveService
import com.lyra.ai.core.voice.LyraTtsManager
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import com.lyra.ai.core.voice.VoiceLogLevel
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.SelectableRow
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlin.math.roundToInt

@Composable
fun VoiceEngineScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenAgenticMode: () -> Unit = {},
    onOpenProviderStudio: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val activeProvider = state.prefs.activeProvider
    val activeModel = state.prefs.modelFor(activeProvider)

    var modelInput by remember(activeProvider, activeModel) { mutableStateOf(activeModel) }
    var customUrlInput by remember(state.prefs.customBaseUrl) { mutableStateOf(state.prefs.customBaseUrl) }
    var apiKeyInput by remember(activeProvider) { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var showProviderMenu by remember { mutableStateOf(false) }
    var speedSlider by remember(state.prefs.speakingSpeed) {
        mutableFloatStateOf(state.prefs.speakingSpeed)
    }
    var showDiagnostics by remember { mutableStateOf(false) }
    var logsCopiedHint by remember { mutableStateOf(false) }
    var previewBlockedNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(logsCopiedHint) {
        if (logsCopiedHint) {
            delay(2_000L)
            logsCopiedHint = false
        }
    }

    val liveSnapshot by LyraLiveService.snapshot.collectAsStateWithLifecycle()
    val diagnosticsEntries by VoiceDiagnosticsLog.entries.collectAsStateWithLifecycle()
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
    }
    LifecycleResumeEffect(context) {
        hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose {}
    }

    LaunchedEffect(customUrlInput) {
        val trimmed = customUrlInput.trim()
        if (trimmed != state.prefs.customBaseUrl.trim()) {
            delay(500L)
            viewModel.setCustomBaseUrl(trimmed)
        }
    }

    val ttsManager = remember { LyraTtsManager(context.applicationContext).apply { ensureInitialized() } }
    val ttsStatus by ttsManager.status.collectAsStateWithLifecycle()
    val liveNarrationPlayer = remember {
        LiveNarrationPlayer(
            context = context.applicationContext,
            fallbackTts = ttsManager
        )
    }
    val narrationStatus by liveNarrationPlayer.status.collectAsStateWithLifecycle()
    val previewScope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        onDispose { liveNarrationPlayer.shutdown() }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Voice engine",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back to Settings",
            onLeftClick = onBack
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (state.maskedKey != null) palette.success else palette.yellowBadge)
                    )
                    Text(
                        text = if (state.maskedKey != null) {
                            "Ready — ${activeProvider.label} ($activeModel) · ${state.prefs.voicePreset.title}"
                        } else {
                            "${activeProvider.label} key missing — neeche add karo"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }

            // Live Voice Engine health status strip
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusBadgeChip(
                        label = if (hasMicPermission) "Mic OK" else "Mic Denied",
                        tone = if (hasMicPermission) BadgeTone.OK else BadgeTone.ERROR
                    )
                    StatusBadgeChip(
                        label = "Source: ${liveSnapshot.audioSourceLabel}",
                        tone = when {
                            liveSnapshot.zeroSignalWarning -> BadgeTone.ERROR
                            liveSnapshot.audioSourceLabel != "Idle" && liveSnapshot.audioSourceLabel != "Stopped" -> BadgeTone.OK
                            else -> BadgeTone.WARN
                        }
                    )
                    StatusBadgeChip(
                        label = if (liveSnapshot.zeroSignalWarning) "Mic flatline!" else "Frames: ${liveSnapshot.framesSent}",
                        tone = when {
                            liveSnapshot.zeroSignalWarning -> BadgeTone.ERROR
                            liveSnapshot.framesSent > 0L -> BadgeTone.OK
                            else -> BadgeTone.WARN
                        }
                    )
                    StatusBadgeChip(
                        label = "Route: ${liveSnapshot.audioRouteLabel}",
                        tone = when {
                            liveSnapshot.isBluetoothActive || liveSnapshot.audioRouteLabel != "Stopped" -> BadgeTone.OK
                            else -> BadgeTone.WARN
                        }
                    )
                    StatusBadgeChip(
                        label = when {
                            state.maskedKey == null -> "Unified Brain: No Key"
                            liveSnapshot.state == LiveVoiceState.ERROR -> "Unified Brain: Err"
                            state.unifiedLiveSynced -> "Unified Brain Synced"
                            else -> "Unified Brain Ready"
                        },
                        tone = when {
                            state.maskedKey == null || liveSnapshot.state == LiveVoiceState.ERROR -> BadgeTone.ERROR
                            state.unifiedLiveSynced -> BadgeTone.OK
                            else -> BadgeTone.WARN
                        }
                    )
                    StatusBadgeChip(
                        label = when (state.liveWsTestOk) {
                            true -> "Live WS OK"
                            false -> "Live WS Err"
                            null -> "Live: ${liveSnapshot.state.label}"
                        },
                        tone = when {
                            state.liveWsTestOk == true -> BadgeTone.OK
                            state.liveWsTestOk == false || liveSnapshot.state == LiveVoiceState.ERROR -> BadgeTone.ERROR
                            liveSnapshot.state in setOf(LiveVoiceState.LISTENING, LiveVoiceState.SPEAKING, LiveVoiceState.THINKING) -> BadgeTone.OK
                            else -> BadgeTone.WARN
                        }
                    )
                }
                val isLiveRunningNow = liveSnapshot.isServiceRunning &&
                    liveSnapshot.state in setOf(
                        LiveVoiceState.CONNECTING,
                        LiveVoiceState.LISTENING,
                        LiveVoiceState.THINKING,
                        LiveVoiceState.SPEAKING
                    )
                AnimatedVisibility(visible = isLiveRunningNow) {
                    val smoothAmp by animateFloatAsState(
                        targetValue = liveSnapshot.amplitude.coerceIn(0f, 1f),
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
                        label = "voice_engine_mic_meter"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (liveSnapshot.zeroSignalWarning) palette.error.copy(alpha = 0.14f)
                                else palette.cardSurface
                            )
                            .border(
                                1.dp,
                                if (liveSnapshot.zeroSignalWarning) palette.error.copy(alpha = 0.55f)
                                else palette.outline.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when {
                                    liveSnapshot.zeroSignalWarning -> "Mic silent detected — auto-switching source..."
                                    liveSnapshot.state == LiveVoiceState.SPEAKING -> "LYRA audio output"
                                    liveSnapshot.state == LiveVoiceState.LISTENING -> "Live mic input (${liveSnapshot.audioSourceLabel})"
                                    else -> "Live ${liveSnapshot.state.label}"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (liveSnapshot.zeroSignalWarning) palette.error else palette.textPrimary
                            )
                            Text(
                                text = "${(smoothAmp * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (liveSnapshot.zeroSignalWarning) palette.error else palette.cyanGlow
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(palette.iconTile)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction = smoothAmp.coerceAtLeast(0.03f))
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (liveSnapshot.zeroSignalWarning) Brush.horizontalGradient(listOf(palette.error, palette.error))
                                        else Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                                    )
                            )
                        }
                    }
                }
                if (!hasMicPermission || liveSnapshot.state == LiveVoiceState.ERROR) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!hasMicPermission) {
                            OutlinedNeumorphicButton(
                                text = "Allow Mic",
                                leadingIcon = Icons.Rounded.Mic,
                                onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                modifier = Modifier.weight(1f),
                                testTag = "voice_engine_allow_mic_button"
                            )
                        }
                        if (liveSnapshot.state == LiveVoiceState.ERROR) {
                            OutlinedNeumorphicButton(
                                text = "Retry Live",
                                leadingIcon = Icons.Rounded.Refresh,
                                onClick = { LyraLiveService.sendAction(context, LyraLiveService.ACTION_START) },
                                modifier = Modifier.weight(1f),
                                testTag = "voice_engine_retry_live_button"
                            )
                        }
                    }
                }
            }

            // Active mode cards
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd)))
                            .padding(14.dp)
                    ) {
                        Column {
                            Text("Normal Mode", style = MaterialTheme.typography.titleMedium, color = Color.White)
                            Text("Active · Voice & Tools", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                    if (FeatureFlags.ENABLE_AGENTIC_MODE) {
                        NeumorphicCard(
                            cornerRadius = 20.dp,
                            contentPadding = 14.dp,
                            onClick = onOpenAgenticMode,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("voice_engine_agentic_card")
                        ) {
                            Column {
                                Text("Agentic Mode", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text("Multi-app · Tap to open", style = MaterialTheme.typography.bodyMedium, color = palette.accentEnd)
                            }
                        }
                    }
                }
            }

            item {
                NeumorphicCard(
                    cornerRadius = 18.dp,
                    contentPadding = 14.dp,
                    onClick = onOpenProviderStudio,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_engine_provider_studio_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Custom AI Provider Studio", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("Connect unlimited custom APIs without touching Gemini keys", style = MaterialTheme.typography.bodySmall, color = palette.accentEnd)
                        }
                        Text("Open →", color = palette.cyanGlow, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            // Normal mode preset panel
            item { SectionHeader("NORMAL MODE PRESETS") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    VoicePreset.entries.forEach { preset ->
                        val icon = when (preset) {
                            VoicePreset.SWIFT -> Icons.Outlined.Bolt
                            VoicePreset.SOUL -> Icons.Outlined.FavoriteBorder
                            VoicePreset.MIND -> Icons.Outlined.Psychology
                        }
                        SelectableRow(
                            title = preset.title,
                            subtitle = "${preset.subtitle} · ${preset.shortModelLabel} · ${when (preset) {
                                VoicePreset.SWIFT -> "Fast"
                                VoicePreset.SOUL -> "Balanced"
                                VoicePreset.MIND -> "Reasoning"
                            }}",
                            icon = icon,
                            badgeText = preset.badge,
                            selected = state.prefs.voicePreset == preset,
                            onClick = { viewModel.setVoicePreset(preset) },
                            testTag = "preset_${preset.name.lowercase()}"
                        )
                    }
                }
            }

            item {
                ToggleRow(
                    title = "Uski awaaz me emotion (affective)",
                    subtitle = "Live voice ke liye expressive tone active rakhega",
                    checked = state.prefs.affectiveVoice,
                    onCheckedChange = viewModel::setAffectiveVoice,
                    icon = Icons.Rounded.AutoAwesome,
                    testTag = "affective_toggle"
                )
            }

            // Compact Live Model Picker linked to Swift / Soul / Mind preset
            item {
                val effectiveModel = state.prefs.effectiveLiveModelId()
                val isOverride = state.prefs.liveModelManualOverride
                val connectedModel = liveSnapshot.activeModelId.takeIf { it.isNotBlank() }
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text("Live voice model", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                    Text(
                                        text = if (isOverride) "Manual override active"
                                        else "Auto (from ${state.prefs.voicePreset.title})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (isOverride) palette.yellowBadge else palette.success
                                    )
                                }
                            }
                            if (isOverride) {
                                StatusBadgeChip(label = "Manual", tone = BadgeTone.WARN)
                            } else {
                                StatusBadgeChip(label = "Auto", tone = BadgeTone.OK)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Reset chip: follow current preset recommendation
                            Column(
                                modifier = Modifier
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (!isOverride) palette.success.copy(alpha = 0.22f)
                                        else palette.iconTile
                                    )
                                    .border(
                                        width = if (!isOverride) 1.5.dp else 1.dp,
                                        color = if (!isOverride) palette.success else palette.outline.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable(role = Role.RadioButton) { viewModel.usePresetAutoLiveModel() }
                                    .padding(horizontal = 14.dp)
                                    .testTag("live_model_preset_auto_chip"),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "Auto (${state.prefs.voicePreset.title.removePrefix("LYRA ")})",
                                    color = if (!isOverride) palette.success else palette.textPrimary,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    maxLines = 1
                                )
                                Text(
                                    text = state.prefs.voicePreset.shortModelLabel,
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }

                            GeminiLiveClient.LIVE_VOICE_MODELS.forEachIndexed { idx, opt ->
                                val selected = isOverride && effectiveModel.equals(opt.id, ignoreCase = true)
                                val chipColor = when (idx % 5) {
                                    0 -> palette.accentMint
                                    1 -> palette.accentPurple
                                    2 -> palette.accentEnd
                                    3 -> palette.accentPink
                                    else -> palette.accentOrange
                                }
                                Column(
                                    modifier = Modifier
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            if (selected) chipColor.copy(alpha = 0.24f)
                                            else palette.iconTile
                                        )
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) chipColor else palette.outline.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .clickable(role = Role.RadioButton) { viewModel.setLiveVoiceModelId(opt.id) }
                                        .padding(horizontal = 14.dp)
                                        .testTag("live_model_chip_${opt.id.replace('-', '_')}"),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = opt.label,
                                        color = if (selected) chipColor else palette.textPrimary,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                        maxLines = 1
                                    )
                                    Text(
                                        text = opt.subtitle,
                                        color = palette.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedNeumorphicButton(
                                text = "Live models fetch",
                                enabled = !state.isBusy,
                                onClick = viewModel::fetchLiveModels,
                                modifier = Modifier.weight(1f),
                                testTag = "fetch_live_models_button"
                            )
                            OutlinedNeumorphicButton(
                                text = if (state.isTestingLiveWs) "Testing..." else "Test Live WS",
                                enabled = !state.isTestingLiveWs,
                                onClick = viewModel::testLiveWebSocket,
                                modifier = Modifier.weight(1f),
                                testTag = "test_live_ws_button"
                            )
                        }

                        if (state.liveWsStatus != null) {
                            Text(
                                text = state.liveWsStatus.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = when (state.liveWsTestOk) {
                                    true -> palette.success
                                    false -> palette.error
                                    null -> palette.textSecondary
                                }
                            )
                        }

                        Text(
                            text = buildString {
                                append("Selected: $effectiveModel")
                                if (connectedModel != null) append(" · Running: $connectedModel")
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.cyanGlow
                        )
                        if (liveSnapshot.fallbackNotice != null) {
                            Text(
                                text = liveSnapshot.fallbackNotice.orEmpty(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.yellowBadge
                            )
                        }
                    }
                }
            }

            // Fast Live Voice & Unified Brain Card (Sherpa removed)
            item { SectionHeader("FAST LIVE VOICE & UNIFIED BRAIN") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Hearing, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Pause after I speak", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PauseAfterSpeak.entries.filter { it != PauseAfterSpeak.OFF }.forEach { pause ->
                                val selected = state.prefs.pauseAfterSpeak == pause
                                Box(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                                            else Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) Color.Transparent else palette.outline.copy(alpha = 0.45f),
                                            RoundedCornerShape(50)
                                        )
                                        .clickable(role = Role.RadioButton) { viewModel.setPauseAfterSpeak(pause) }
                                        .padding(horizontal = 16.dp)
                                        .testTag("pause_${pause.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = pause.label,
                                        color = if (selected) Color.White else palette.textPrimary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        // Unified Brain & Fast Connect status
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.success.copy(alpha = 0.14f))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = palette.success,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Single Brain · ${state.unifiedBrainChannel}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = buildString {
                                        append("Hands-free continuous Live streaming active. Chat aur Gemini Live ek hi memory, prompt aur tools share karte hain.")
                                        if (state.lastLiveRttMs > 0L) append(" Last connect: ${state.lastLiveRttMs}ms.")
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Voice Card (Phase 2)
            item { SectionHeader("VOICE & STYLE") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Gemini live voice (12 voices)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GeminiLiveClient.LIVE_VOICES.forEach { voice ->
                                val selected = state.prefs.voiceName.equals(voice.name, ignoreCase = true)
                                Column(
                                    modifier = Modifier
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentEnd))
                                            else Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) Color.Transparent else palette.outline.copy(alpha = 0.45f),
                                            RoundedCornerShape(18.dp)
                                        )
                                        .clickable(role = Role.RadioButton) { viewModel.setVoiceName(voice.name) }
                                        .padding(horizontal = 15.dp)
                                        .testTag("voice_chip_${voice.name.lowercase()}"),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = voice.name,
                                        color = if (selected) Color.White else palette.textPrimary,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)
                                    )
                                    Text(
                                        text = voice.tone,
                                        color = if (selected) Color.White.copy(alpha = 0.9f) else palette.textSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }

                        Text("Style preset", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoiceStylePreset.entries.forEach { style ->
                                val selected = state.prefs.voiceStyle == style
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                                            else Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) Color.Transparent else palette.outline.copy(alpha = 0.45f),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable(role = Role.RadioButton) { viewModel.setVoiceStyle(style) }
                                        .testTag("style_${style.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = style.label,
                                        color = if (selected) Color.White else palette.textPrimary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        // Speaking speed slider (0.7x - 1.4x)
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Speaking speed", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(
                                    text = "${"%.2f".format(speedSlider)}x",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.accentEnd
                                )
                            }
                            Slider(
                                value = speedSlider,
                                onValueChange = { speedSlider = it },
                                onValueChangeFinished = { viewModel.setSpeakingSpeed(speedSlider) },
                                valueRange = 0.7f..1.4f,
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.accentEnd,
                                    activeTrackColor = palette.accentStart
                                ),
                                modifier = Modifier.testTag("speaking_speed_slider")
                            )
                        }

                        OutlinedNeumorphicButton(
                            text = when {
                                narrationStatus.isLoading -> "Stop preview (connect ho rahi hai...)"
                                narrationStatus.isPlaying -> "Stop (${narrationStatus.sourceLabel})"
                                else -> "Ek test line bulwao (Live Voice)"
                            },
                            leadingIcon = Icons.Rounded.VolumeUp,
                            enabled = true,
                            onClick = {
                                if (narrationStatus.isLoading || narrationStatus.isPlaying) {
                                    liveNarrationPlayer.stop()
                                    return@OutlinedNeumorphicButton
                                }
                                if (LyraLiveService.isLiveConnected()) {
                                    previewBlockedNote = "Live Voice abhi active hai — preview sunne se pehle Live call End karo."
                                    return@OutlinedNeumorphicButton
                                }
                                previewBlockedNote = null
                                val sampleLine = when (state.prefs.language) {
                                    LyraLanguage.HINDI -> "नमस्ते! मैं लायरा हूँ, आपकी मदद के लिए तैयार हूँ।"
                                    LyraLanguage.ENGLISH -> "Hi there! I am Lyra, ready to help you."
                                    LyraLanguage.HINGLISH -> "Namaste! Main LYRA hoon, ${state.prefs.voiceName} voice aur ${state.prefs.voiceStyle.label} style ke saath taiyaar."
                                }
                                previewScope.launch {
                                    val key = viewModel.getGeminiKeyForPreview()
                                    liveNarrationPlayer.speak(
                                        text = sampleLine,
                                        apiKey = key,
                                        preferredModelId = state.prefs.effectiveLiveModelId(),
                                        voiceName = state.prefs.voiceName,
                                        style = state.prefs.voiceStyle,
                                        speakingSpeed = speedSlider,
                                        affectiveVoice = state.prefs.affectiveVoice,
                                        language = state.prefs.language
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "voice_test_tts_button"
                        )
                        if (previewBlockedNote != null) {
                            Text(
                                text = previewBlockedNote.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.yellowBadge
                            )
                        }
                        if (narrationStatus.sourceLabel.isNotBlank() && !narrationStatus.isLoading) {
                            Text(
                                text = "Voice source: ${narrationStatus.sourceLabel}" +
                                    (if (narrationStatus.activeModelId.isNotBlank()) " (${narrationStatus.activeModelId})" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (narrationStatus.sourceLabel.startsWith("Live") || narrationStatus.sourceLabel.startsWith("Gemini Live")) {
                                    palette.success
                                } else {
                                    palette.textSecondary
                                }
                            )
                        }
                        if (ttsStatus.ready && !ttsStatus.hindiVoiceAvailable) {
                            OutlinedNeumorphicButton(
                                text = "Hindi TTS Voice Pack install karo",
                                onClick = { runCatching { context.startActivity(ttsManager.buildInstallTtsDataIntent()) } },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "install_hindi_tts_button"
                            )
                        }
                        if (ttsStatus.lastError != null || narrationStatus.lastError != null) {
                            Text(
                                text = narrationStatus.lastError ?: ttsStatus.lastError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.error
                            )
                        }
                    }
                }
            }

            // Multi-provider Brain card
            item { SectionHeader("BRAIN PROVIDER") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Provider dropdown
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(palette.insetCircle)
                                    .border(1.dp, palette.outline.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                    .clickable { showProviderMenu = true }
                                    .padding(horizontal = 14.dp, vertical = 14.dp)
                                    .testTag("provider_dropdown"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("Provider", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                    Text(activeProvider.label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                }
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Pick provider", tint = palette.textPrimary)
                            }
                            DropdownMenu(
                                expanded = showProviderMenu,
                                onDismissRequest = { showProviderMenu = false }
                            ) {
                                LlmProviderType.entries.forEach { provider ->
                                    DropdownMenuItem(
                                        text = { Text(provider.label) },
                                        onClick = {
                                            viewModel.setActiveProvider(provider)
                                            showProviderMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        if (activeProvider != LlmProviderType.GEMINI) {
                            Text(
                                text = "Note: Live voice ke liye Gemini default & zaroori rahega.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.yellowBadge
                            )
                        }

                        if (activeProvider == LlmProviderType.CUSTOM) {
                            OutlinedTextField(
                                value = customUrlInput,
                                onValueChange = { customUrlInput = it },
                                label = { Text("Base URL (e.g. https://api.example.com/v1)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("custom_base_url_input")
                            )
                        }

                        if (activeProvider == LlmProviderType.GEMINI) {
                            Text(
                                text = "Gemini Chat Models (Auto-fallback active)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = palette.cyanGlow
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GeminiClient.GEMINI_3_MODELS.forEachIndexed { idx, model ->
                                    val selected = modelInput == model.id
                                    val chipColor = when (idx % 5) {
                                        0 -> palette.accentMint
                                        1 -> palette.accentEnd
                                        2 -> palette.accentStart
                                        3 -> palette.accentPurple
                                        else -> palette.accentPink
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                if (selected) chipColor.copy(alpha = 0.25f)
                                                else palette.insetCircle
                                            )
                                            .border(
                                                width = if (selected) 1.5.dp else 1.dp,
                                                color = if (selected) chipColor else palette.outline.copy(alpha = 0.45f),
                                                shape = RoundedCornerShape(50)
                                            )
                                            .clickable {
                                                modelInput = model.id
                                                viewModel.setModelForActiveProvider(model.id)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = if (model.id == GeminiClient.DEFAULT_MODEL) "${model.displayName.removePrefix("Gemini ")} ★"
                                            else model.displayName.removePrefix("Gemini "),
                                            color = if (selected) chipColor else palette.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = modelInput,
                            onValueChange = { modelInput = it },
                            label = { Text("Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("brain_model_input")
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedNeumorphicButton(
                                text = "Provider ki list se chuno",
                                enabled = !state.isBusy,
                                onClick = { viewModel.fetchModels(baseUrlOverride = customUrlInput) },
                                modifier = Modifier.weight(1f),
                                testTag = "fetch_models_button"
                            )
                            OutlinedNeumorphicButton(
                                text = "Set",
                                enabled = modelInput.isNotBlank() && !state.isBusy,
                                onClick = {
                                    viewModel.setModelForActiveProvider(
                                        modelId = modelInput,
                                        customBaseUrlOverride = customUrlInput
                                    )
                                },
                                testTag = "save_model_button"
                            )
                        }

                        if (state.maskedKey != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.success.copy(alpha = 0.16f))
                                    .border(1.dp, palette.success.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "${activeProvider.label} key saved: ${state.maskedKey}",
                                    color = palette.success,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = {
                                Text(
                                    if (state.maskedKey != null) "Nayi key replace karo (${state.maskedKey})"
                                    else "${activeProvider.label} key (${activeProvider.keyHint})"
                                )
                            },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = palette.accentEnd) },
                            trailingIcon = {
                                IconButton(onClick = { showKey = !showKey }) {
                                    Icon(
                                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle key visibility"
                                    )
                                }
                            },
                            singleLine = true,
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth().testTag("voice_engine_key_input")
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedNeumorphicButton(
                                text = "Paste",
                                leadingIcon = Icons.Outlined.Key,
                                enabled = !state.isBusy,
                                onClick = {
                                    val clip = clipboard.getText()?.text?.trim().orEmpty()
                                    if (clip.isNotEmpty()) apiKeyInput = clip
                                },
                                modifier = Modifier.weight(0.9f),
                                testTag = "voice_engine_paste_key"
                            )
                            GradientButton(
                                text = "Save",
                                enabled = apiKeyInput.isNotBlank() && !state.isBusy,
                                onClick = {
                                    val keyToSave = apiKeyInput
                                    viewModel.saveActiveProviderKey(keyToSave) {
                                        apiKeyInput = ""
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "voice_engine_save_key"
                            )
                            OutlinedNeumorphicButton(
                                text = if (state.isBusy) "..." else "Test",
                                enabled = !state.isBusy && (apiKeyInput.isNotBlank() || state.maskedKey != null),
                                onClick = {
                                    viewModel.testConnection(
                                        rawKeyOverride = apiKeyInput.takeIf { it.isNotBlank() },
                                        modelOverride = modelInput,
                                        baseUrlOverride = customUrlInput
                                    )
                                },
                                modifier = Modifier.weight(0.9f),
                                testTag = "voice_engine_test_key"
                            )
                        }

                        if (state.isBusy) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accentEnd)
                                Text("Processing...", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                            }
                        } else if (state.statusMessage != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background((if (state.keyTestOk == false) palette.error else palette.success).copy(alpha = 0.15f))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (state.keyTestOk == false) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (state.keyTestOk == false) palette.error else palette.success,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(state.statusMessage.orEmpty(), color = palette.textPrimary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            item {
                ToggleRow(
                    title = "Thinking mode",
                    subtitle = "Deep reasoning mode (Gemini 3 thinkingLevel)",
                    checked = state.prefs.thinkingMode,
                    onCheckedChange = viewModel::setThinkingMode,
                    icon = Icons.Outlined.Psychology,
                    testTag = "thinking_mode_toggle"
                )
            }

            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Usage meters", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("Live", style = MaterialTheme.typography.labelLarge, color = palette.success)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            UsageMetricBox("Aaj", "${state.prefs.usageToday} calls", Modifier.weight(1f))
                            UsageMetricBox("Is hafte", "${state.prefs.usageWeek} calls", Modifier.weight(1f))
                        }
                    }
                }
            }

            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clickable { showDiagnostics = !showDiagnostics }
                                .testTag("voice_diagnostics_toggle"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Voice Engine Diagnostics", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(
                                    text = buildString {
                                        append("${diagnosticsEntries.size} logs · ${liveSnapshot.audioSourceLabel} · Frames:${liveSnapshot.framesSent}")
                                        append(" · AEC:${if (liveSnapshot.aecEnabled) "ON" else "-"} NS:${if (liveSnapshot.nsEnabled) "ON" else "-"} AGC:${if (liveSnapshot.agcEnabled) "ON" else "-"}")
                                        if (liveSnapshot.softwareEchoDuckingActive) append(" · SoftEcho")
                                        if (liveSnapshot.fallbackNotice != null) append(" · Fallback")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (liveSnapshot.zeroSignalWarning) palette.error else palette.textSecondary
                                )
                            }
                            if (diagnosticsEntries.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        val report = buildString {
                                            appendLine("LYRA Voice Diagnostics")
                                            appendLine("Preset: ${state.prefs.voicePreset.name} · Selected: ${state.prefs.effectiveLiveModelId()} · Running: ${liveSnapshot.activeModelId.ifBlank { "-" }}")
                                            appendLine("Source: ${liveSnapshot.audioSourceLabel} · Route: ${liveSnapshot.audioRouteLabel} · Frames: ${liveSnapshot.framesSent} · Flatline: ${liveSnapshot.zeroSignalWarning}")
                                            appendLine("AEC:${liveSnapshot.aecEnabled} NS:${liveSnapshot.nsEnabled} AGC:${liveSnapshot.agcEnabled} SoftEcho:${liveSnapshot.softwareEchoDuckingActive}")
                                            if (liveSnapshot.fallbackNotice != null) appendLine("Fallback: ${liveSnapshot.fallbackNotice}")
                                            appendLine("---")
                                            diagnosticsEntries.takeLast(40).asReversed().forEach { entry ->
                                                appendLine("[${entry.formattedTime()}] ${entry.component}: ${entry.message}")
                                            }
                                        }
                                        clipboard.setText(AnnotatedString(report))
                                        logsCopiedHint = true
                                    },
                                    modifier = Modifier.testTag("copy_voice_logs_button")
                                ) {
                                    Icon(
                                        imageVector = if (logsCopiedHint) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy voice diagnostic logs",
                                        tint = if (logsCopiedHint) palette.success else palette.textSecondary
                                    )
                                }
                                IconButton(
                                    onClick = viewModel::clearVoiceDiagnostics,
                                    modifier = Modifier.testTag("clear_voice_logs_button")
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear logs", tint = palette.textSecondary)
                                }
                            }
                            Icon(
                                imageVector = if (showDiagnostics) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (showDiagnostics) "Collapse logs" else "Expand logs",
                                tint = palette.textPrimary
                            )
                        }
                        AnimatedVisibility(visible = showDiagnostics) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (diagnosticsEntries.isEmpty()) {
                                    Text(
                                        text = "Abhi koi error ya voice event log nahi hai.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary
                                    )
                                } else {
                                    diagnosticsEntries.takeLast(25).asReversed().forEach { entry ->
                                        val color = when (entry.level) {
                                            VoiceLogLevel.ERROR -> palette.error
                                            VoiceLogLevel.WARN -> palette.yellowBadge
                                            VoiceLogLevel.INFO -> palette.accentEnd
                                        }
                                        Text(
                                            text = "[${entry.formattedTime()}] ${entry.component}: ${entry.message}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = color
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (state.showModelsDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissModelsDialog,
            containerColor = palette.cardSurface,
            title = {
                Text(
                    if (state.isLiveModelsDialog) "Gemini Live Voice Models" else "${activeProvider.label} Models",
                    color = palette.textPrimary
                )
            },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.availableModels.size) { index ->
                        val model = state.availableModels[index]
                        val selected = if (state.isLiveModelsDialog) {
                            model.id.equals(state.prefs.effectiveLiveModelId(), ignoreCase = true)
                        } else {
                            model.id == activeModel
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) palette.accentStart.copy(alpha = 0.25f) else palette.iconTile)
                                .border(1.dp, if (selected) palette.accentStart else Color.Transparent, RoundedCornerShape(14.dp))
                                .clickable {
                                    if (state.isLiveModelsDialog) {
                                        viewModel.setLiveVoiceModelId(model.id)
                                    } else {
                                        modelInput = model.id
                                        viewModel.setModelForActiveProvider(model.id)
                                    }
                                    viewModel.dismissModelsDialog()
                                }
                                .padding(12.dp)
                        ) {
                            Text(model.displayName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(model.id, style = MaterialTheme.typography.bodyMedium, color = palette.accentEnd)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissModelsDialog) {
                    Text("Band karo", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun UsageMetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LyraThemeTokens.palette
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).background(palette.iconTile).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
    }
}

private enum class BadgeTone { OK, WARN, ERROR }

@Composable
private fun StatusBadgeChip(label: String, tone: BadgeTone) {
    val palette = LyraThemeTokens.palette
    val tint = when (tone) {
        BadgeTone.OK -> palette.success
        BadgeTone.WARN -> palette.yellowBadge
        BadgeTone.ERROR -> palette.error
    }
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(RoundedCornerShape(50))
                .background(tint)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = palette.textPrimary,
            maxLines = 1
        )
    }
}
