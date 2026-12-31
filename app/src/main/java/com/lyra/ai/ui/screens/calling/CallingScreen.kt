package com.lyra.ai.ui.screens.calling

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.voice.GeminiLiveClient
import com.lyra.ai.core.voice.LiveVoiceState
import com.lyra.ai.core.voice.LyraLiveService
import com.lyra.ai.ui.components.LyraOrb
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.screens.settings.SettingsViewModel
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

@Composable
fun CallingScreen(
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenVoiceEngine: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LyraThemeTokens.palette
    val liveSnapshot by LyraLiveService.snapshot.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var liveCameraOn by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var canDrawOverlay by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true
        )
    }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    var endingSession by remember { mutableStateOf(false) }
    var autoConnectTriggered by remember { mutableStateOf(false) }
    var slowConnect by remember { mutableStateOf(false) }

    val frameExecutor = remember { Executors.newSingleThreadExecutor() }
    val lastFrameSentMs = remember { AtomicLong(0L) }
    val livePreviewView = remember(context) { PreviewView(context) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                val future = ProcessCameraProvider.getInstance(context)
                if (future.isDone) {
                    future.get().unbindAll()
                } else {
                    future.addListener(
                        { runCatching { future.get().unbindAll() } },
                        ContextCompat.getMainExecutor(context)
                    )
                }
            }
            frameExecutor.shutdown()
        }
    }

    LaunchedEffect(liveCameraOn, hasCameraPermission, useFrontCamera, lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        if (!liveCameraOn || !hasCameraPermission) {
            if (future.isDone) {
                runCatching { future.get().unbindAll() }
            } else {
                future.addListener(
                    { runCatching { future.get().unbindAll() } },
                    ContextCompat.getMainExecutor(context)
                )
            }
            return@LaunchedEffect
        }
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(livePreviewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(frameExecutor) { proxy ->
                    val now = System.currentTimeMillis()
                    if (now - lastFrameSentMs.get() >= 1000L) {
                        lastFrameSentMs.set(now)
                        runCatching {
                            val bmp = proxy.toBitmap()
                            val rot = proxy.imageInfo.rotationDegrees
                            val rotated = if (rot != 0) {
                                val m = Matrix().apply { postRotate(rot.toFloat()) }
                                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                            } else bmp
                            val maxDim = max(rotated.width, rotated.height)
                            val scaled = if (maxDim > 768) {
                                val ratio = 768f / maxDim.toFloat()
                                Bitmap.createScaledBitmap(
                                    rotated,
                                    (rotated.width * ratio).toInt().coerceAtLeast(1),
                                    (rotated.height * ratio).toInt().coerceAtLeast(1),
                                    true
                                )
                            } else rotated
                            val out = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 68, out)
                            LyraLiveService.sendLiveFrame(out.toByteArray())
                            if (scaled !== rotated) scaled.recycle()
                            if (rotated !== bmp) rotated.recycle()
                            bmp.recycle()
                        }
                    }
                    proxy.close()
                }
                val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
                else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Stop live camera immediately when app leaves screen or Live session sleeps
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                liveCameraOn = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(liveSnapshot.state) {
        if (liveSnapshot.state in setOf(LiveVoiceState.SLEEPING, LiveVoiceState.IDLE, LiveVoiceState.ERROR)) {
            liveCameraOn = false
        }
        if (liveSnapshot.state == LiveVoiceState.CONNECTING) {
            slowConnect = false
            delay(5_000L)
            slowConnect = true
        } else {
            slowConnect = false
        }
    }

    LifecycleResumeEffect(Unit) {
        hasMicPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        canDrawOverlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else true
        onPauseOrDispose {}
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            permissionMessage = null
            if (!endingSession) {
                LyraLiveService.sendActionIfIdle(context)
            }
        } else {
            permissionMessage = "Live voice ke liye Microphone permission zaroori hai."
        }
    }

    val camPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            liveCameraOn = true
        } else {
            permissionMessage = "Live frame ke liye Camera permission zaroori hai."
        }
    }

    // Instant hands-free auto-connect when entering Live Voice (keeps active background session untouched).
    LaunchedEffect(Unit) {
        if (!autoConnectTriggered && !endingSession) {
            autoConnectTriggered = true
            if (hasMicPermission) {
                LyraLiveService.sendActionIfIdle(context)
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val activeScale by animateFloatAsState(
        targetValue = when (liveSnapshot.state) {
            LiveVoiceState.SPEAKING -> 1f + (liveSnapshot.amplitude * 0.14f)
            LiveVoiceState.LISTENING -> 1f + (liveSnapshot.amplitude * 0.08f)
            LiveVoiceState.THINKING -> 1.04f
            else -> 0.96f
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 220f),
        label = "calling_orb_scale"
    )

    val stateColor = when {
        liveSnapshot.muted -> palette.yellowBadge
        liveSnapshot.state == LiveVoiceState.LISTENING -> palette.success
        liveSnapshot.state == LiveVoiceState.SPEAKING -> palette.accentEnd
        liveSnapshot.state == LiveVoiceState.THINKING -> palette.yellowBadge
        liveSnapshot.state == LiveVoiceState.ERROR -> palette.error
        liveSnapshot.state == LiveVoiceState.SLEEPING -> palette.textSecondary
        else -> palette.accentStart
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Live Voice",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = {
                liveCameraOn = false
                onBack()
            },
            rightContent = {
                RoundIconButton(
                    icon = Icons.Rounded.RecordVoiceOver,
                    contentDescription = "Open Voice Engine settings",
                    onClick = onOpenVoiceEngine,
                    testTag = "calling_voice_settings_button"
                )
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Status pill + optional camera on badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.cardSurface)
                            .border(1.dp, stateColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(stateColor))
                        Text(
                            text = if (liveSnapshot.muted) "Muted" else liveSnapshot.state.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary
                        )
                    }
                    if (liveCameraOn) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.error.copy(alpha = 0.22f))
                                .border(1.dp, palette.error, RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(palette.error))
                            Text("camera on", color = palette.error, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                // Active Live Voice model & voice badge (shows actually connected model + fallback status)
                val shownModelId = liveSnapshot.activeModelId.ifBlank { settingsState.prefs.effectiveLiveModelId() }
                val shortLiveModel = shownModelId
                    .removePrefix("gemini-")
                    .replace("-preview", "")
                    .replace("-", " ")
                    .replaceFirstChar { it.uppercase() }
                val isFallbackActive = liveSnapshot.fallbackNotice != null
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                (if (isFallbackActive) palette.yellowBadge else palette.accentPurple)
                                    .copy(alpha = if (palette.isDark) 0.2f else 0.12f)
                            )
                            .border(
                                1.dp,
                                (if (isFallbackActive) palette.yellowBadge else palette.accentPurple).copy(alpha = 0.5f),
                                RoundedCornerShape(50)
                            )
                            .clickable(onClick = onOpenVoiceEngine)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                            .testTag("calling_model_badge"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = buildString {
                                append("$shortLiveModel · ${settingsState.prefs.voiceName}")
                                if (isFallbackActive) append(" · Fallback")
                            },
                            color = if (isFallbackActive) palette.yellowBadge else palette.cyanGlow,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (liveSnapshot.zeroSignalWarning) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.error.copy(alpha = 0.2f))
                                .border(1.dp, palette.error.copy(alpha = 0.65f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("calling_mic_flatline_badge"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Mic silent · Switching",
                                color = palette.error,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    } else if (liveSnapshot.audioSourceLabel != "Idle" && liveSnapshot.audioSourceLabel != "Stopped") {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.cardSurface)
                                .border(1.dp, palette.outline.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("calling_audio_source_badge"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = liveSnapshot.audioSourceLabel,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Language chips synced with text & voice
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    LyraLanguage.entries.forEach { lang ->
                        val selected = settingsState.prefs.language == lang
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                                    else Brush.horizontalGradient(listOf(palette.cardSurface, palette.cardSurface))
                                )
                                .border(1.dp, if (selected) Color.Transparent else palette.outline.copy(alpha = 0.5f), RoundedCornerShape(50))
                                .clickable(role = Role.RadioButton) {
                                    settingsViewModel.setLanguage(lang)
                                    LyraLiveService.sendLanguageUpdate(context, lang.instruction)
                                }
                                .padding(horizontal = 16.dp)
                                .testTag("calling_lang_${lang.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lang.label, color = if (selected) Color.White else palette.textSecondary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            // Small live camera preview (never saved to disk)
            if (liveCameraOn && hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .padding(vertical = 8.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .border(1.5.dp, palette.accentEnd.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { livePreviewView }
                    )
                    RoundIconButton(
                        icon = Icons.Rounded.Cameraswitch,
                        contentDescription = "Flip live camera",
                        onClick = { useFrontCamera = !useFrontCamera },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        testTag = "calling_flip_camera"
                    )
                }
            }

            // Orb + transcript
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.scale(activeScale)) {
                    LyraOrb(
                        size = if (liveCameraOn) 150.dp else 230.dp,
                        isBurst = liveSnapshot.state in setOf(
                            LiveVoiceState.CONNECTING,
                            LiveVoiceState.LISTENING,
                            LiveVoiceState.SPEAKING,
                            LiveVoiceState.THINKING
                        ),
                        contentDescription = "LYRA Live Voice status orb",
                        onClick = {},
                        modifier = Modifier.testTag("calling_orb")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = permissionMessage ?: liveSnapshot.statusDetail,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (liveSnapshot.lastUserTranscript.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp, contentPadding = 10.dp) {
                        Text(
                            text = "You: ${liveSnapshot.lastUserTranscript}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.cyanGlow,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (liveSnapshot.lastTranscript.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp, contentPadding = 12.dp) {
                        Text(
                            text = liveSnapshot.lastTranscript,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!hasMicPermission) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedNeumorphicButton(
                        text = "Mic permission allow karo",
                        onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        testTag = "calling_grant_mic_button"
                    )
                }

                val showRecoveryActions = liveSnapshot.state == LiveVoiceState.ERROR ||
                    slowConnect ||
                    liveSnapshot.zeroSignalWarning
                if (showRecoveryActions) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedNeumorphicButton(
                            text = "Retry",
                            onClick = {
                                if (!hasMicPermission) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    LyraLiveService.sendAction(context, LyraLiveService.ACTION_START)
                                }
                            },
                            testTag = "calling_error_reconnect_button"
                        )
                        OutlinedNeumorphicButton(
                            text = "Use Live 1 (GA)",
                            onClick = {
                                settingsViewModel.setLiveVoiceModelId(GeminiLiveClient.DEFAULT_LIVE_MODEL)
                                if (!hasMicPermission) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else if (liveSnapshot.state == LiveVoiceState.ERROR) {
                                    LyraLiveService.sendAction(context, LyraLiveService.ACTION_START)
                                }
                            },
                            testTag = "calling_use_live_1_button"
                        )
                    }
                    if (liveSnapshot.state == LiveVoiceState.ERROR) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedNeumorphicButton(
                            text = "Voice Engine",
                            onClick = onOpenVoiceEngine,
                            testTag = "calling_error_open_voice_engine"
                        )
                    }
                }
            }

            // One-time overlay permission hint
            if (!canDrawOverlay && !settingsState.prefs.overlayTipShown) {
                NeumorphicCard(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    cornerRadius = 18.dp,
                    contentPadding = 12.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Layers, contentDescription = null, tint = palette.yellowBadge, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Background rainbow glow ke liye 'Display over other apps' allow karo. Abhi in-app glow chal raha hai.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textPrimary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedNeumorphicButton(
                                text = "Allow overlay",
                                onClick = {
                                    settingsViewModel.markOverlayTipShown()
                                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "calling_allow_overlay_button"
                            )
                            OutlinedNeumorphicButton(
                                text = "Baad me",
                                onClick = { settingsViewModel.markOverlayTipShown() },
                                testTag = "calling_dismiss_overlay_tip"
                            )
                        }
                    }
                }
            }

            // Minimal hands-free controls: Optional Camera toggle + End (no Start / Mute / PTT)
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 26.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlCircle(
                    icon = if (liveCameraOn) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                    label = if (liveCameraOn) "Cam On" else "Camera",
                    contentDescription = "Toggle live camera frame",
                    background = Brush.verticalGradient(
                        if (liveCameraOn) listOf(palette.success, Color(0xFF1A9E62))
                        else listOf(palette.cardSurface, palette.insetCircle)
                    ),
                    iconTint = if (liveCameraOn) Color.White else palette.textPrimary,
                    sizeDp = 58,
                    testTag = "calling_camera_toggle_button",
                    onClick = {
                        if (!hasCameraPermission) {
                            camPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            liveCameraOn = !liveCameraOn
                        }
                    }
                )

                CallControlCircle(
                    icon = Icons.Rounded.CallEnd,
                    label = "End",
                    contentDescription = "End live voice session",
                    background = Brush.verticalGradient(listOf(palette.error, Color(0xFFB31B36))),
                    iconTint = Color.White,
                    sizeDp = 72,
                    testTag = "calling_end_button",
                    onClick = {
                        endingSession = true
                        liveCameraOn = false
                        LyraLiveService.sendAction(context, LyraLiveService.ACTION_STOP)
                        onBack()
                    }
                )
            }
        }
    }
}

@Composable
private fun CallControlCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    contentDescription: String,
    background: Brush,
    iconTint: Color,
    sizeDp: Int,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .shadow(
                    elevation = if (enabled) 10.dp else 2.dp,
                    shape = CircleShape,
                    ambientColor = palette.cardShadow,
                    spotColor = palette.cardShadow
                )
                .clip(CircleShape)
                .background(background, alpha = if (enabled) 1f else 0.45f)
                .border(1.dp, Color.White.copy(alpha = if (enabled) 0.25f else 0.1f), CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { this.contentDescription = contentDescription }
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint.copy(alpha = if (enabled) 1f else 0.45f), modifier = Modifier.size((sizeDp * 0.42f).dp))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = palette.textSecondary.copy(alpha = if (enabled) 1f else 0.5f)
        )
    }
}
