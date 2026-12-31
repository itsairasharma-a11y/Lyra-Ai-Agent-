package com.lyra.ai.core.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.lyra.ai.LyraApplication
import com.lyra.ai.core.data.PauseAfterSpeak
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class LiveServiceSnapshot(
    val isServiceRunning: Boolean = false,
    val state: LiveVoiceState = LiveVoiceState.IDLE,
    val muted: Boolean = false,
    val activeModelId: String = "",
    val lastTranscript: String = "",
    val lastUserTranscript: String = "",
    val statusDetail: String = "Live Voice ready — connecting...",
    val amplitude: Float = 0f,
    val overlayPermissionGranted: Boolean = false,
    val audioRouteLabel: String = "Idle",
    val audioSourceLabel: String = "Idle",
    val isBluetoothActive: Boolean = false,
    val aecEnabled: Boolean = false,
    val nsEnabled: Boolean = false,
    val agcEnabled: Boolean = false,
    val softwareEchoDuckingActive: Boolean = false,
    val sessionResumable: Boolean = false,
    val pttActive: Boolean = false,
    val framesSent: Long = 0L,
    val zeroSignalWarning: Boolean = false,
    val playbackDrainActive: Boolean = false,
    val fallbackNotice: String? = null
)

/**
 * Foreground microphone service keeping LYRA's Unified Gemini Live Brain running over other apps.
 * - Zero Sherpa/ONNX overhead: instant pre-warmed Gemini Live connect + fast 20ms audio chunks.
 * - Shares ONE brain (`LyraUnifiedBrain`) with Text Chat (same prompt, session, memory, and tools).
 * - Supports Push-to-Talk (`ACTION_PTT_START` / `ACTION_PTT_END`) for `PauseAfterSpeak.OFF`.
 * - Handles `START_STICKY` null-intent safely on Android 8–15, screen-off overlay pause,
 *   and `NetworkCallback` auto-reconnect with session resumption + bounded exponential backoff.
 */
class LyraLiveService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var audioManager: AudioStreamManager
    private lateinit var liveClient: GeminiLiveClient
    private lateinit var overlayController: RainbowGlowOverlayController
    private lateinit var ttsManager: LyraTtsManager

    private var lastNotifiedState: LiveVoiceState? = null
    private var lastNotifiedMuted: Boolean? = null
    private var lastNotifiedDetail: String? = null
    private var sessionJob: Job? = null
    private var refreshDebounceJob: Job? = null
    private var reconnectJob: Job? = null
    private var sessionHealthJob: Job? = null
    private var drainClearJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val lastOverlayUpdateMs = AtomicLong(0L)
    private val transcriptBuffer = StringBuilder()
    private val userTranscriptBuffer = StringBuilder()
    private var shouldResetTranscript = false
    private val reconnectAttempts = AtomicInteger(0)
    private val excludedModelsThisRun = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val sessionHealthyMarked = AtomicBoolean(false)
    private val sessionGeneration = AtomicInteger(0)
    private val loudSpeechFramesSinceReply = AtomicInteger(0)
    private val firstLoudSpeechMs = AtomicLong(0L)
    private val silentRotationTriggered = AtomicBoolean(false)
    @Volatile
    private var lastAttemptedModelId: String? = null
    private var retriedWithoutAffectiveField = false
    private var retriedWithoutTunedVadFields = false
    private var screenReceiverRegistered = false
    private var networkCallbackRegistered = false
    private var connectivityManager: ConnectivityManager? = null

    @Volatile
    private var intentionalSleepOrStop = false
    @Volatile
    private var pttTalking = false
    @Volatile
    private var lastManualMode = false
    private val wasSendingSpeech = AtomicBoolean(false)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    overlayController.setScreenPaused(true)
                    VoiceDiagnosticsLog.info("Service", "Screen off — overlay paused (audio active)")
                }
                Intent.ACTION_SCREEN_ON -> {
                    overlayController.setScreenPaused(false)
                    val snap = _snapshot.value
                    if (snap.isServiceRunning && !snap.muted) {
                        overlayController.update(snap.state, snap.amplitude, false)
                    }
                    VoiceDiagnosticsLog.info("Service", "Screen on — overlay resumed")
                }
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val snap = _snapshot.value
            if (!intentionalSleepOrStop &&
                snap.isServiceRunning &&
                snap.state == LiveVoiceState.ERROR &&
                reconnectAttempts.get() < MAX_RECONNECT_ATTEMPTS
            ) {
                VoiceDiagnosticsLog.info("Service", "Network restored — scheduling reconnect")
                scheduleReconnect(delayMs = 800L, replayPreRoll = false)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = AudioStreamManager(this)
        liveClient = GeminiLiveClient()
        overlayController = RainbowGlowOverlayController(this)
        ttsManager = LyraTtsManager(this)
        createNotificationChannel()
        hydrateUnsupportedModelCaps()
        registerScreenReceiver()
        registerNetworkCallback()

        val app = (application as LyraApplication).container

        serviceScope.launch {
            audioManager.routeStatus.collect { route ->
                updateSnapshot {
                    it.copy(
                        audioRouteLabel = route.routeLabel,
                        audioSourceLabel = route.audioSourceLabel,
                        isBluetoothActive = route.isBluetoothActive,
                        aecEnabled = route.aecEnabled,
                        nsEnabled = route.nsEnabled,
                        agcEnabled = route.agcEnabled,
                        softwareEchoDuckingActive = route.softwareEchoDuckingActive,
                        framesSent = route.framesSent,
                        zeroSignalWarning = route.zeroSignalWarning,
                        playbackDrainActive = route.playbackDrainActive
                    )
                }
            }
        }

        serviceScope.launch {
            app.taskDispatcher.batchCompletionEvents.collect { event ->
                val state = _snapshot.value.state
                if (state in setOf(LiveVoiceState.LISTENING, LiveVoiceState.THINKING, LiveVoiceState.SPEAKING)) {
                    val statusWord = if (event.allOk) "complete" else "kuch issue ke saath update"
                    activeLiveClient?.sendContextAnnouncement(
                        "Task '${event.goal.take(60)}' $statusWord hua: ${event.summary.take(220)}"
                    )
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Safe Android 8+/14+ START_STICKY recovery when system restarts with null intent
        if (intent == null) {
            if (!startMicForegroundSafely(LiveVoiceState.SLEEPING, true)) {
                stopEverything()
                stopSelf()
                return START_NOT_STICKY
            }
            VoiceDiagnosticsLog.warn("Service", "Restarted with null intent — entering safe standby state")
            enterSleepMode("Standby — zero battery & API cost. Tap Wake to talk.")
            return START_STICKY
        }

        when (intent.action) {
            ACTION_START, ACTION_WAKE, ACTION_START_IF_IDLE -> {
                val curState = _snapshot.value.state
                val alreadyActive = _snapshot.value.isServiceRunning && curState in setOf(
                    LiveVoiceState.CONNECTING,
                    LiveVoiceState.LISTENING,
                    LiveVoiceState.THINKING,
                    LiveVoiceState.SPEAKING
                )
                if (intent.action == ACTION_START_IF_IDLE && alreadyActive) {
                    return START_STICKY
                }
                if (!startMicForegroundSafely(LiveVoiceState.CONNECTING, false)) {
                    updateSnapshot {
                        it.copy(
                            isServiceRunning = false,
                            state = LiveVoiceState.ERROR,
                            statusDetail = "Microphone permission missing hai. Pehle permission allow karo."
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                reconnectAttempts.set(0)
                excludedModelsThisRun.clear()
                lastAttemptedModelId = null
                retriedWithoutAffectiveField = false
                retriedWithoutTunedVadFields = false
                val replay = intent.action == ACTION_WAKE
                refreshDebounceJob?.cancel()
                refreshDebounceJob = null
                sessionJob?.cancel()
                reconnectJob?.cancel()
                sessionHealthJob?.cancel()
                drainClearJob?.cancel()
                sessionJob = serviceScope.launch {
                    startLiveSession(replayPreRoll = replay, useAffectiveField = true, useTunedVadFields = true)
                }
            }
            ACTION_TOGGLE_MUTE -> {
                val newMuted = !audioManager.isMuted()
                audioManager.setMuted(newMuted)
                if (newMuted) {
                    wasSendingSpeech.set(false)
                    activeLiveClient?.sendAudioStreamEnd()
                }
                updateSnapshot {
                    it.copy(
                        muted = newMuted,
                        statusDetail = if (newMuted) "Mic mute hai — unmute tap karo" else "Listening..."
                    )
                }
                overlayController.update(_snapshot.value.state, 0f, newMuted)
                refreshNotification(force = true)
            }
            ACTION_PTT_START -> {
                pttTalking = true
                audioManager.setMuted(false)
                val sent = activeLiveClient?.sendActivityStart() == true
                updateSnapshot {
                    it.copy(
                        muted = false,
                        pttActive = true,
                        statusDetail = if (sent) "Bol sakte ho (Push-to-Talk)..." else "Connecting mic..."
                    )
                }
                refreshNotification(force = true)
            }
            ACTION_PTT_END -> {
                pttTalking = false
                activeLiveClient?.sendActivityEnd()
                updateSnapshot {
                    it.copy(
                        pttActive = false,
                        statusDetail = "Turn bheja — LYRA jawab de rahi hai..."
                    )
                }
                refreshNotification(force = true)
            }
            ACTION_UPDATE_LANGUAGE -> {
                val instruction = intent.getStringExtra(EXTRA_LANGUAGE_INSTRUCTION).orEmpty()
                if (instruction.isNotBlank()) {
                    activeLiveClient?.sendLanguageHint(instruction)
                }
            }
            ACTION_REFRESH_CONFIG -> {
                val resetSession = intent.getBooleanExtra(EXTRA_RESET_SESSION, false)
                val snap = _snapshot.value
                if (!snap.isServiceRunning || snap.state == LiveVoiceState.IDLE) {
                    return START_NOT_STICKY
                }
                if (resetSession) {
                    liveClient.clearResumptionHandle()
                    if (snap.state in setOf(
                            LiveVoiceState.CONNECTING,
                            LiveVoiceState.LISTENING,
                            LiveVoiceState.THINKING,
                            LiveVoiceState.SPEAKING,
                            LiveVoiceState.ERROR
                        )
                    ) {
                        reconnectAttempts.set(0)
                        excludedModelsThisRun.clear()
                        lastAttemptedModelId = null
                        retriedWithoutAffectiveField = false
                        retriedWithoutTunedVadFields = false
                        sessionGeneration.incrementAndGet()
                        resetSilentWatchdog()
                        refreshDebounceJob?.cancel()
                        sessionJob?.cancel()
                        reconnectJob?.cancel()
                        sessionHealthJob?.cancel()
                        drainClearJob?.cancel()
                        // Stop stale audio & socket immediately while debouncing rapid preset taps
                        audioManager.stop()
                        activeLiveClient = null
                        liveClient.disconnect("Switching preset")
                        updateSnapshot {
                            it.copy(
                                state = LiveVoiceState.CONNECTING,
                                activeModelId = "",
                                amplitude = 0f,
                                zeroSignalWarning = false,
                                fallbackNotice = null,
                                lastTranscript = "",
                                lastUserTranscript = "",
                                statusDetail = "Nayi voice settings apply ho rahi hain..."
                            )
                        }
                        refreshNotification(force = true)
                        refreshDebounceJob = serviceScope.launch {
                            delay(PRESET_SWITCH_DEBOUNCE_MS)
                            if (!intentionalSleepOrStop && _snapshot.value.isServiceRunning) {
                                sessionJob = serviceScope.launch {
                                    startLiveSession(replayPreRoll = false, useAffectiveField = true, useTunedVadFields = true)
                                }
                            }
                        }
                    }
                } else {
                    lastManualMode = false
                }
            }
            ACTION_SLEEP -> {
                enterSleepMode("Standby — zero API cost. Tap Wake to speak instantly.")
            }
            ACTION_STOP -> {
                stopEverything()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return if (_snapshot.value.isServiceRunning) START_STICKY else START_NOT_STICKY
    }

    private fun startMicForegroundSafely(state: LiveVoiceState, muted: Boolean): Boolean {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) return false
        val notif = buildNotification(state, muted)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            true
        }.onFailure { err ->
            VoiceDiagnosticsLog.error("Service", "startForeground failed: ${err.message}")
        }.getOrDefault(false)
    }

    private suspend fun startLiveSession(
        replayPreRoll: Boolean,
        useAffectiveField: Boolean,
        useTunedVadFields: Boolean = true
    ) {
        val app = (application as LyraApplication).container
        val apiKey = app.apiKeyStore.getGeminiKey().orEmpty()
        if (apiKey.isBlank()) {
            app.unifiedBrain.onLiveDisconnected()
            updateSnapshot {
                it.copy(
                    isServiceRunning = true,
                    state = LiveVoiceState.ERROR,
                    statusDetail = "Gemini API key missing hai. Voice engine me add karo."
                )
            }
            refreshNotification(force = true)
            return
        }

        val gen = sessionGeneration.incrementAndGet()
        resetSilentWatchdog()
        wasSendingSpeech.set(false)
        // Always stop previous capture & stale WS before starting discovery so old frames/routes never leak
        audioManager.stop()
        activeLiveClient = null
        liveClient.disconnect("Starting session")

        val prefs = app.prefsRepo.getSnapshot()
        // Always run hands-free continuous auto-VAD streaming in Live Voice.
        lastManualMode = false
        intentionalSleepOrStop = false
        pttTalking = false
        acquireWakeLock()
        transcriptBuffer.setLength(0)
        userTranscriptBuffer.setLength(0)
        shouldResetTranscript = false

        updateSnapshot {
            it.copy(
                isServiceRunning = true,
                state = LiveVoiceState.CONNECTING,
                activeModelId = "",
                muted = false,
                pttActive = false,
                amplitude = 0f,
                zeroSignalWarning = false,
                fallbackNotice = null,
                statusDetail = "Live model dhoondh rahi hoon...",
                overlayPermissionGranted = overlayController.canDrawOverlay(),
                sessionResumable = liveClient.hasResumptionHandle()
            )
        }
        audioManager.setMuted(false)
        refreshNotification(force = true)

        val resolution = liveClient.resolveWorkingLiveModel(
            apiKey = apiKey,
            preferredModelId = prefs.effectiveLiveModelId(),
            voiceName = prefs.voiceName,
            affectiveVoice = prefs.affectiveVoice,
            excludedModels = excludedModelsThisRun.toSet(),
            onProgress = { msg ->
                if (gen == sessionGeneration.get()) {
                    updateSnapshot { it.copy(statusDetail = msg) }
                }
            }
        ).getOrElse { err ->
            if (gen != sessionGeneration.get()) return
            releaseWakeLock()
            app.unifiedBrain.onLiveDisconnected()
            VoiceDiagnosticsLog.error("Service", "Model discovery failed: ${err.message}")
            updateSnapshot {
                it.copy(
                    state = LiveVoiceState.ERROR,
                    fallbackNotice = null,
                    statusDetail = err.message ?: "Live model nahi mila."
                )
            }
            refreshNotification(force = true)
            return
        }
        if (gen != sessionGeneration.get()) return
        persistDiscoveredUnsupportedCaps()
        val modelId = resolution.modelId
        val apiVersion = resolution.apiVersion
        if (lastAttemptedModelId != modelId) {
            retriedWithoutAffectiveField = false
            retriedWithoutTunedVadFields = false
            lastAttemptedModelId = modelId
        }
        val fallbackNoticeText = if (resolution.switchedFromPreferred) {
            VoiceDiagnosticsLog.warn(
                "Service",
                "'${resolution.preferredModelId}' unavailable — auto-switched to '$modelId' ($apiVersion)"
            )
            "Switched to $modelId (auto-fallback)"
        } else {
            null
        }

        val activeSessionId = app.unifiedBrain.ensureActiveSessionId()
        val sysPrompt = app.unifiedBrain.buildSystemPrompt(
            prefs = prefs,
            query = app.codingAssistant.state.value.goal,
            sessionId = activeSessionId,
            forVoice = true
        )

        val toolHandler = object : LiveToolHandler {
            override fun dispatchTasks(goal: String): String =
                app.unifiedBrain.dispatchGoalFromAnyChannel(goal)

            override fun getTaskStatus(): String = app.unifiedBrain.getLiveTaskStatus()

            override fun stopAllTasks(): String = app.unifiedBrain.stopAllTasksFromAnyChannel()

            override fun rememberFact(fact: String): String {
                val clean = fact.trim()
                if (clean.length < 3) return "Fact too short."
                serviceScope.launch { app.unifiedBrain.rememberFactFromAnyChannel(clean) }
                return "Saved to unified memory: $clean"
            }

            override fun goToSleep(): String {
                serviceScope.launch { enterSleepMode("Standby — Tap Wake ya Live mic dabao.") }
                return "Going to standby now."
            }
        }

        val callbacks = object : LiveSessionCallbacks {
            override fun onConnected(modelId: String) {
                if (gen != sessionGeneration.get()) return
                wasSendingSpeech.set(false)
                sessionHealthyMarked.set(false)
                resetSilentWatchdog()
                scheduleSessionHealthReset()
                val startedAudio = audioManager.start(
                    scope = serviceScope,
                    onMicPcmChunk = { bytes, _, _, amp, isSpeech ->
                        if (gen != sessionGeneration.get()) return@start
                        if (_snapshot.value.state != LiveVoiceState.SLEEPING) {
                            if (bytes.isEmpty()) {
                                if (wasSendingSpeech.getAndSet(false)) {
                                    liveClient.sendAudioStreamEnd()
                                }
                            } else {
                                // Continuous 16 kHz PCM stream with server-side tuned VAD:
                                // never drop quiet Hinglish/Hindi speech starts with a local RMS gate.
                                wasSendingSpeech.set(true)
                                liveClient.sendPcm16k(bytes, hasSpeech = isSpeech)
                                if (_snapshot.value.state == LiveVoiceState.LISTENING) {
                                    updateSnapshot { it.copy(amplitude = amp) }
                                    updateOverlayThrottled(LiveVoiceState.LISTENING, amp)
                                    // Silent/deaf-model watchdog: rotate automatically if model ignores loud speech
                                    if (!audioManager.isMuted() && amp >= SILENT_WATCHDOG_RMS_THRESHOLD) {
                                        val nowMs = System.currentTimeMillis()
                                        firstLoudSpeechMs.compareAndSet(0L, nowMs)
                                        val loudFrames = loudSpeechFramesSinceReply.incrementAndGet()
                                        if (shouldRotateSilentModel(loudFrames, firstLoudSpeechMs.get(), nowMs) &&
                                            excludedModelsThisRun.size < MAX_MODEL_ROTATIONS &&
                                            silentRotationTriggered.compareAndSet(false, true)
                                        ) {
                                            serviceScope.launch {
                                                if (gen != sessionGeneration.get() ||
                                                    intentionalSleepOrStop ||
                                                    _snapshot.value.state != LiveVoiceState.LISTENING
                                                ) {
                                                    return@launch
                                                }
                                                excludedModelsThisRun.add(modelId.trim().lowercase())
                                                sessionGeneration.incrementAndGet()
                                                sessionHealthJob?.cancel()
                                                drainClearJob?.cancel()
                                                liveClient.clearResumptionHandle()
                                                liveClient.disconnect("Silent model rotation")
                                                audioManager.stop()
                                                VoiceDiagnosticsLog.warn(
                                                    "Service",
                                                    "Model '$modelId' stayed silent after $loudFrames loud speech frames — auto-rotating (${excludedModelsThisRun.size}/$MAX_MODEL_ROTATIONS)"
                                                )
                                                updateSnapshot {
                                                    it.copy(
                                                        state = LiveVoiceState.CONNECTING,
                                                        activeModelId = "",
                                                        amplitude = 0f,
                                                        fallbackNotice = "Switching from $modelId (no reply)",
                                                        statusDetail = "$modelId se jawab nahi mila — stable model par switch ho rahi hoon..."
                                                    )
                                                }
                                                refreshNotification(force = true)
                                                sessionJob?.cancel()
                                                sessionJob = serviceScope.launch {
                                                    startLiveSession(
                                                        replayPreRoll = false,
                                                        useAffectiveField = true,
                                                        useTunedVadFields = true
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    onPlaybackAmplitude = { amp ->
                        if (gen != sessionGeneration.get()) return@start
                        updateSnapshot { it.copy(amplitude = amp) }
                    },
                    onCaptureError = { errMsg ->
                        if (gen != sessionGeneration.get()) return@start
                        serviceScope.launch {
                            if (gen != sessionGeneration.get()) return@launch
                            app.unifiedBrain.onLiveDisconnected()
                            updateSnapshot {
                                it.copy(
                                    state = LiveVoiceState.ERROR,
                                    amplitude = 0f,
                                    statusDetail = errMsg
                                )
                            }
                            refreshNotification(force = true)
                        }
                    }
                )
                if (!startedAudio) {
                    app.unifiedBrain.onLiveDisconnected()
                    updateSnapshot {
                        it.copy(state = LiveVoiceState.ERROR, statusDetail = "Microphone permission ya AudioRecord error.")
                    }
                    refreshNotification(force = true)
                    return
                }

                if (replayPreRoll) {
                    val preRoll = audioManager.getPreRollAudioBytes()
                    if (preRoll.isNotEmpty()) liveClient.sendPcm16k(preRoll)
                }

                app.unifiedBrain.onLiveConnected(modelId, resolution.rttMs)
                updateSnapshot {
                    it.copy(
                        state = LiveVoiceState.LISTENING,
                        activeModelId = modelId,
                        sessionResumable = liveClient.hasResumptionHandle(),
                        fallbackNotice = fallbackNoticeText,
                        statusDetail = "Sun rahi hoon ($modelId · ${resolution.rttMs}ms · Live)"
                    )
                }
                serviceScope.launch {
                    overlayController.update(LiveVoiceState.LISTENING, 0.2f, audioManager.isMuted())
                }
                refreshNotification(force = true)
            }

            override fun onAudioChunk24k(pcmBytes: ByteArray) {
                if (gen != sessionGeneration.get()) return
                resetSilentWatchdog()
                markSessionHealthy()
                drainClearJob?.cancel()
                drainClearJob = null
                updateSnapshot { it.copy(state = LiveVoiceState.SPEAKING, statusDetail = "LYRA bol rahi hai...") }
                refreshNotification()
                audioManager.playPcm24k(pcmBytes) { amp ->
                    if (gen != sessionGeneration.get()) return@playPcm24k
                    updateSnapshot { it.copy(amplitude = amp) }
                    updateOverlayThrottled(LiveVoiceState.SPEAKING, amp)
                }
            }

            override fun onTranscript(text: String) {
                if (gen != sessionGeneration.get()) return
                resetSilentWatchdog()
                markSessionHealthy()
                synchronized(transcriptBuffer) {
                    if (shouldResetTranscript) {
                        transcriptBuffer.setLength(0)
                        shouldResetTranscript = false
                    }
                    if (transcriptBuffer.isNotEmpty() && !transcriptBuffer.endsWith(" ") && !text.startsWith(" ")) {
                        transcriptBuffer.append(' ')
                    }
                    transcriptBuffer.append(text)
                    val display = transcriptBuffer.toString().trim().takeLast(280)
                    app.unifiedBrain.updateLiveModelPartial(display)
                    updateSnapshot { it.copy(lastTranscript = display) }
                }
            }

            override fun onUserTranscript(text: String) {
                if (gen != sessionGeneration.get()) return
                resetSilentWatchdog()
                markSessionHealthy()
                synchronized(userTranscriptBuffer) {
                    if (userTranscriptBuffer.length > 220) userTranscriptBuffer.setLength(0)
                    if (userTranscriptBuffer.isNotEmpty() && !userTranscriptBuffer.endsWith(" ") && !text.startsWith(" ")) {
                        userTranscriptBuffer.append(' ')
                    }
                    userTranscriptBuffer.append(text)
                    val display = userTranscriptBuffer.toString().trim().takeLast(220)
                    app.unifiedBrain.updateLiveUserPartial(display)
                    updateSnapshot { it.copy(lastUserTranscript = display) }
                }
            }

            override fun onThinking() {
                if (gen != sessionGeneration.get()) return
                resetSilentWatchdog()
                updateSnapshot { it.copy(state = LiveVoiceState.THINKING, statusDetail = "Soch rahi hoon...") }
                updateOverlayThrottled(LiveVoiceState.THINKING, 0.35f, force = true)
                refreshNotification()
            }

            override fun onInterrupted() {
                if (gen != sessionGeneration.get()) return
                resetSilentWatchdog()
                drainClearJob?.cancel()
                drainClearJob = null
                audioManager.flushPlayback()
                shouldResetTranscript = true
                updateSnapshot { it.copy(state = LiveVoiceState.LISTENING, statusDetail = "Barge-in — sun rahi hoon...") }
                updateOverlayThrottled(LiveVoiceState.LISTENING, 0.25f, force = true)
                refreshNotification()
            }

            override fun onTurnComplete() {
                if (gen != sessionGeneration.get()) return
                resetSilentWatchdog()
                shouldResetTranscript = true
                // Persist both finalized voice transcripts into the SAME shared Chat session and clear buffers
                val userSpoken = synchronized(userTranscriptBuffer) {
                    val s = userTranscriptBuffer.toString().trim()
                    userTranscriptBuffer.setLength(0)
                    s
                }
                val modelSpoken = synchronized(transcriptBuffer) {
                    val s = transcriptBuffer.toString().trim()
                    transcriptBuffer.setLength(0)
                    s
                }
                if (userSpoken.isNotEmpty() || modelSpoken.isNotEmpty()) {
                    val liveModelUsed = _snapshot.value.activeModelId.ifBlank { modelId }
                    serviceScope.launch {
                        app.unifiedBrain.persistVoiceTurn(userSpoken, modelSpoken, modelId = liveModelUsed)
                    }
                } else {
                    app.unifiedBrain.clearLivePartials()
                }
                if (_snapshot.value.state == LiveVoiceState.SPEAKING) {
                    if (!audioManager.isPlaybackDrainActive()) {
                        updateSnapshot { it.copy(state = LiveVoiceState.LISTENING, amplitude = 0f, statusDetail = "Sun rahi hoon...") }
                        updateOverlayThrottled(LiveVoiceState.LISTENING, 0.15f, force = true)
                        refreshNotification()
                    } else {
                        drainClearJob?.cancel()
                        drainClearJob = serviceScope.launch {
                            var waited = 0L
                            while (audioManager.isPlaybackDrainActive() && waited < 2_500L) {
                                delay(120L)
                                waited += 120L
                            }
                            if (!intentionalSleepOrStop && _snapshot.value.state == LiveVoiceState.SPEAKING) {
                                updateSnapshot { it.copy(state = LiveVoiceState.LISTENING, amplitude = 0f, statusDetail = "Sun rahi hoon...") }
                                updateOverlayThrottled(LiveVoiceState.LISTENING, 0.15f, force = true)
                                refreshNotification()
                            }
                        }
                    }
                }
            }

            override fun onIdleTimeout() {
                if (gen != sessionGeneration.get()) return
                serviceScope.launch {
                    enterSleepMode("2 min shaanti ke baad sleeping (zero API cost).")
                }
            }

            override fun onDisconnected(reason: String, closeCode: Int) {
                if (gen != sessionGeneration.get()) return
                val snap = _snapshot.value
                if (intentionalSleepOrStop) return

                // Automatic fallback if model rejects `enableAffectiveDialog` field with 1007
                val lowerReason = reason.lowercase()
                val looksAffectiveReject = lowerReason.contains("emotion") || lowerReason.contains("affective")
                if (closeCode == 1007 && (looksAffectiveReject || (useAffectiveField && !retriedWithoutAffectiveField))) {
                    retriedWithoutAffectiveField = true
                    GeminiLiveClient.markAffectiveUnsupported(modelId)
                    persistUnsupportedAffectiveModel(modelId)
                    liveClient.clearResumptionHandle()
                    VoiceDiagnosticsLog.warn("Service", "Model '$modelId' rejected enableAffectiveDialog — cached & retrying with prompt tone only")
                    serviceScope.launch {
                        startLiveSession(
                            replayPreRoll = false,
                            useAffectiveField = false,
                            useTunedVadFields = !retriedWithoutTunedVadFields
                        )
                    }
                    return
                }

                // Automatic fallback if a Live model rejects tuned VAD sensitivity/prefixPadding fields
                if (closeCode == 1007 && useTunedVadFields && !retriedWithoutTunedVadFields) {
                    retriedWithoutTunedVadFields = true
                    GeminiLiveClient.markTunedVadUnsupported(modelId)
                    persistUnsupportedTunedVadModel(modelId)
                    liveClient.clearResumptionHandle()
                    VoiceDiagnosticsLog.warn("Service", "Model '$modelId' rejected tuned VAD fields — retrying with standard VAD")
                    serviceScope.launch {
                        startLiveSession(
                            replayPreRoll = false,
                            useAffectiveField = !retriedWithoutAffectiveField,
                            useTunedVadFields = false
                        )
                    }
                    return
                }

                if (closeCode == 1007 || closeCode == 1008) {
                    liveClient.clearResumptionHandle()
                }

                // Forward-only model rotation when 1007 persists after stripping affective & tuned VAD flags
                if (closeCode == 1007 && excludedModelsThisRun.size < MAX_MODEL_ROTATIONS) {
                    excludedModelsThisRun.add(modelId.trim().lowercase())
                    sessionHealthJob?.cancel()
                    VoiceDiagnosticsLog.warn(
                        "Service",
                        "Model '$modelId' still rejected with 1007 — rotating forward (${excludedModelsThisRun.size}/$MAX_MODEL_ROTATIONS)"
                    )
                    updateSnapshot {
                        it.copy(
                            state = LiveVoiceState.CONNECTING,
                            fallbackNotice = "Switching from $modelId to next stable model...",
                            statusDetail = "Stable Live model par switch ho rahi hoon..."
                        )
                    }
                    refreshNotification(force = true)
                    serviceScope.launch {
                        startLiveSession(
                            replayPreRoll = false,
                            useAffectiveField = true,
                            useTunedVadFields = true
                        )
                    }
                    return
                }

                // Auto-reconnect on server goAway rotation or transient drops using sessionResumption handle
                if (closeCode == GeminiLiveClient.GO_AWAY_CODE ||
                    (closeCode in setOf(0, 1006, 1011, 408) && reconnectAttempts.get() < MAX_RECONNECT_ATTEMPTS)
                ) {
                    val attempt = reconnectAttempts.incrementAndGet()
                    val backoffMs = (1_000L shl (attempt - 1).coerceAtMost(3)).coerceAtMost(8_000L)
                    updateSnapshot {
                        it.copy(
                            state = LiveVoiceState.CONNECTING,
                            sessionResumable = liveClient.hasResumptionHandle(),
                            statusDetail = "Reconnect ho raha hai ($attempt/$MAX_RECONNECT_ATTEMPTS)..."
                        )
                    }
                    refreshNotification(force = true)
                    scheduleReconnect(delayMs = backoffMs, replayPreRoll = false)
                    return
                }

                if (snap.isServiceRunning && snap.state != LiveVoiceState.SLEEPING && snap.state != LiveVoiceState.IDLE) {
                    releaseWakeLock()
                    audioManager.stop()
                    app.unifiedBrain.onLiveDisconnected()
                    val isNormalSleep = reason.equals("Sleep", ignoreCase = true) ||
                        reason.equals("Idle auto-sleep", ignoreCase = true)
                    val nextState = if (isNormalSleep) LiveVoiceState.SLEEPING else LiveVoiceState.ERROR
                    updateSnapshot {
                        it.copy(state = nextState, amplitude = 0f, statusDetail = reason)
                    }
                    serviceScope.launch { overlayController.remove() }
                    refreshNotification(force = true)
                }
            }
        }

        val effectivePause = if (prefs.pauseAfterSpeak == PauseAfterSpeak.OFF) PauseAfterSpeak.AUTO else prefs.pauseAfterSpeak
        val allowAffectiveField = prefs.affectiveVoice &&
            useAffectiveField &&
            !GeminiLiveClient.isAffectiveUnsupported(modelId)
        val allowTunedVad = useTunedVadFields && !GeminiLiveClient.isTunedVadUnsupported(modelId)
        activeLiveClient = liveClient
        liveClient.connect(
            scope = serviceScope,
            apiKey = apiKey,
            modelId = modelId,
            voiceName = prefs.voiceName,
            pauseAfterSpeak = effectivePause,
            systemInstruction = sysPrompt,
            toolHandler = toolHandler,
            callbacks = callbacks,
            affectiveVoice = prefs.affectiveVoice,
            includeAffectiveField = allowAffectiveField,
            includeTunedVadFields = allowTunedVad,
            useSessionResumption = true,
            apiVersion = apiVersion
        )
    }

    private fun scheduleReconnect(delayMs: Long, replayPreRoll: Boolean) {
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            delay(delayMs)
            if (!intentionalSleepOrStop && _snapshot.value.isServiceRunning) {
                startLiveSession(
                    replayPreRoll = replayPreRoll,
                    useAffectiveField = !retriedWithoutAffectiveField,
                    useTunedVadFields = !retriedWithoutTunedVadFields
                )
            }
        }
    }

    private fun scheduleSessionHealthReset() {
        sessionHealthJob?.cancel()
        sessionHealthJob = serviceScope.launch {
            delay(SESSION_HEALTH_STABLE_MS)
            val st = _snapshot.value.state
            if (!intentionalSleepOrStop &&
                st in setOf(LiveVoiceState.LISTENING, LiveVoiceState.THINKING, LiveVoiceState.SPEAKING)
            ) {
                markSessionHealthy()
            }
        }
    }

    private fun markSessionHealthy() {
        if (sessionHealthyMarked.compareAndSet(false, true)) {
            reconnectAttempts.set(0)
            excludedModelsThisRun.clear()
            VoiceDiagnosticsLog.info("Service", "Session healthy — reconnect & fallback counters reset")
        }
    }

    private fun resetSilentWatchdog() {
        loudSpeechFramesSinceReply.set(0)
        firstLoudSpeechMs.set(0L)
        silentRotationTriggered.set(false)
    }

    private fun enterSleepMode(reason: String) {
        intentionalSleepOrStop = true
        pttTalking = false
        sessionGeneration.incrementAndGet()
        resetSilentWatchdog()
        refreshDebounceJob?.cancel()
        refreshDebounceJob = null
        sessionJob?.cancel()
        sessionJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        sessionHealthJob?.cancel()
        sessionHealthJob = null
        drainClearJob?.cancel()
        drainClearJob = null
        activeLiveClient = null
        liveClient.disconnect("Sleep")
        releaseWakeLock()
        overlayController.remove()
        audioManager.stop()
        val app = (application as LyraApplication).container
        app.unifiedBrain.onLiveDisconnected()
        updateSnapshot {
            it.copy(
                isServiceRunning = true,
                state = LiveVoiceState.SLEEPING,
                amplitude = 0f,
                pttActive = false,
                fallbackNotice = null,
                statusDetail = reason
            )
        }
        refreshNotification(force = true)
    }

    private fun stopEverything() {
        intentionalSleepOrStop = true
        pttTalking = false
        sessionGeneration.incrementAndGet()
        resetSilentWatchdog()
        refreshDebounceJob?.cancel()
        refreshDebounceJob = null
        sessionJob?.cancel()
        sessionJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        sessionHealthJob?.cancel()
        sessionHealthJob = null
        drainClearJob?.cancel()
        drainClearJob = null
        excludedModelsThisRun.clear()
        lastAttemptedModelId = null
        activeLiveClient = null
        liveClient.clearResumptionHandle()
        liveClient.disconnect("Stopped by user")
        audioManager.stop()
        ttsManager.stop()
        releaseWakeLock()
        overlayController.remove()
        val app = (application as LyraApplication).container
        app.unifiedBrain.onLiveDisconnected()
        _snapshot.value = LiveServiceSnapshot(
            isServiceRunning = false,
            state = LiveVoiceState.IDLE,
            muted = false,
            statusDetail = "Live Voice band hai",
            overlayPermissionGranted = overlayController.canDrawOverlay()
        )
    }

    private fun hydrateUnsupportedModelCaps() {
        runCatching {
            val sp = getSharedPreferences(CAPS_PREFS_NAME, Context.MODE_PRIVATE)
            sp.getStringSet(KEY_UNSUPPORTED_AFFECTIVE, emptySet()).orEmpty().forEach {
                GeminiLiveClient.markAffectiveUnsupported(it)
            }
            sp.getStringSet(KEY_UNSUPPORTED_TUNED_VAD, emptySet()).orEmpty().forEach {
                GeminiLiveClient.markTunedVadUnsupported(it)
            }
        }
    }

    private fun persistUnsupportedAffectiveModel(modelId: String) {
        runCatching {
            val sp = getSharedPreferences(CAPS_PREFS_NAME, Context.MODE_PRIVATE)
            val updated = sp.getStringSet(KEY_UNSUPPORTED_AFFECTIVE, emptySet()).orEmpty().toMutableSet()
            updated.add(modelId.trim().lowercase())
            sp.edit().putStringSet(KEY_UNSUPPORTED_AFFECTIVE, updated).apply()
        }
    }

    private fun persistUnsupportedTunedVadModel(modelId: String) {
        runCatching {
            val sp = getSharedPreferences(CAPS_PREFS_NAME, Context.MODE_PRIVATE)
            val updated = sp.getStringSet(KEY_UNSUPPORTED_TUNED_VAD, emptySet()).orEmpty().toMutableSet()
            updated.add(modelId.trim().lowercase())
            sp.edit().putStringSet(KEY_UNSUPPORTED_TUNED_VAD, updated).apply()
        }
    }

    private fun persistDiscoveredUnsupportedCaps() {
        runCatching {
            val sp = getSharedPreferences(CAPS_PREFS_NAME, Context.MODE_PRIVATE)
            val aff = sp.getStringSet(KEY_UNSUPPORTED_AFFECTIVE, emptySet()).orEmpty().toMutableSet()
            aff.addAll(GeminiLiveClient.getUnsupportedAffectiveModels())
            val vad = sp.getStringSet(KEY_UNSUPPORTED_TUNED_VAD, emptySet()).orEmpty().toMutableSet()
            vad.addAll(GeminiLiveClient.getUnsupportedTunedVadModels())
            sp.edit()
                .putStringSet(KEY_UNSUPPORTED_AFFECTIVE, aff)
                .putStringSet(KEY_UNSUPPORTED_TUNED_VAD, vad)
                .apply()
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager = cm
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, networkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    private fun updateOverlayThrottled(state: LiveVoiceState, amp: Float, force: Boolean = false) {
        val now = System.currentTimeMillis()
        val prev = lastOverlayUpdateMs.get()
        if (!force && now - prev < OVERLAY_THROTTLE_MS) return
        lastOverlayUpdateMs.set(now)
        serviceScope.launch {
            overlayController.update(state, amp, audioManager.isMuted())
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val existing = wakeLock
            if (existing?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lyra:live_voice_wakelock").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
    }

    private fun updateSnapshot(transform: (LiveServiceSnapshot) -> LiveServiceSnapshot) {
        _snapshot.update(transform)
    }

    private fun refreshNotification(force: Boolean = false) {
        val snap = _snapshot.value
        if (!force &&
            lastNotifiedState == snap.state &&
            lastNotifiedMuted == snap.muted &&
            lastNotifiedDetail == snap.statusDetail
        ) {
            return
        }
        lastNotifiedState = snap.state
        lastNotifiedMuted = snap.muted
        lastNotifiedDetail = snap.statusDetail
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(snap.state, snap.muted))
    }

    private fun buildNotification(state: LiveVoiceState, muted: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPi = serviceActionPendingIntent(ACTION_STOP, 3, foreground = false)

        val statusTitle = when {
            muted -> "LYRA · Background Mic Paused"
            state == LiveVoiceState.IDLE -> "LYRA · Live Voice"
            else -> "LYRA · ${state.label} (Background Mic)"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(statusTitle)
            .setContentText(_snapshot.value.statusDetail)
            .setContentIntent(openAppIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, "Stop", stopPi)
            .build()
    }

    private fun serviceActionPendingIntent(action: String, code: Int, foreground: Boolean): PendingIntent {
        val intent = Intent(this, LyraLiveService::class.java).apply { this.action = action }
        return if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this, code, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getService(
                this, code, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "LYRA Live Voice",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        unregisterNetworkCallback()
        stopEverything()
        ttsManager.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "lyra_live_voice_channel"
        const val NOTIFICATION_ID = 2002
        private const val OVERLAY_THROTTLE_MS = 60L
        private const val WAKE_LOCK_TIMEOUT_MS = 30 * 60 * 1000L
        private const val MAX_RECONNECT_ATTEMPTS = 4
        private const val MAX_MODEL_ROTATIONS = 4
        private const val SESSION_HEALTH_STABLE_MS = 3_000L
        private const val PRESET_SWITCH_DEBOUNCE_MS = 250L

        internal const val SILENT_WATCHDOG_RMS_THRESHOLD = 0.06f
        internal const val SILENT_WATCHDOG_MIN_LOUD_FRAMES = 25
        internal const val SILENT_WATCHDOG_MIN_ELAPSED_MS = 9_000L

        internal fun shouldRotateSilentModel(
            loudSpeechFrames: Int,
            firstLoudSpeechMs: Long,
            nowMs: Long
        ): Boolean = firstLoudSpeechMs > 0L &&
            loudSpeechFrames >= SILENT_WATCHDOG_MIN_LOUD_FRAMES &&
            (nowMs - firstLoudSpeechMs) >= SILENT_WATCHDOG_MIN_ELAPSED_MS

        private const val CAPS_PREFS_NAME = "lyra_live_caps"
        private const val KEY_UNSUPPORTED_AFFECTIVE = "unsupported_affective_models"
        private const val KEY_UNSUPPORTED_TUNED_VAD = "unsupported_tuned_vad_models"

        const val ACTION_START = "com.lyra.ai.live.START"
        const val ACTION_START_IF_IDLE = "com.lyra.ai.live.START_IF_IDLE"
        const val ACTION_WAKE = "com.lyra.ai.live.WAKE"
        const val ACTION_TOGGLE_MUTE = "com.lyra.ai.live.MUTE"
        const val ACTION_PTT_START = "com.lyra.ai.live.PTT_START"
        const val ACTION_PTT_END = "com.lyra.ai.live.PTT_END"
        const val ACTION_SLEEP = "com.lyra.ai.live.SLEEP"
        const val ACTION_STOP = "com.lyra.ai.live.STOP"
        const val ACTION_UPDATE_LANGUAGE = "com.lyra.ai.live.UPDATE_LANGUAGE"
        const val ACTION_REFRESH_CONFIG = "com.lyra.ai.live.REFRESH_CONFIG"
        const val EXTRA_LANGUAGE_INSTRUCTION = "extra_language_instruction"
        const val EXTRA_RESET_SESSION = "extra_reset_session"

        @Volatile
        private var activeLiveClient: GeminiLiveClient? = null

        private val _snapshot = MutableStateFlow(LiveServiceSnapshot())
        val snapshot: StateFlow<LiveServiceSnapshot> = _snapshot.asStateFlow()

        fun isLiveConnected(): Boolean {
            val client = activeLiveClient ?: return false
            val st = _snapshot.value.state
            return client.isSessionReady() &&
                st in setOf(LiveVoiceState.LISTENING, LiveVoiceState.THINKING, LiveVoiceState.SPEAKING)
        }

        fun sendTextTurn(text: String): Boolean {
            if (!isLiveConnected()) return false
            return activeLiveClient?.sendTextTurn(text) == true
        }

        fun syncBackgroundMessage(role: String, text: String): Boolean {
            if (!isLiveConnected()) return false
            return activeLiveClient?.syncBackgroundMessage(role, text) == true
        }

        fun sendLiveFrame(jpegBytes: ByteArray): Boolean {
            val client = activeLiveClient ?: return false
            val st = _snapshot.value.state
            if (st !in setOf(LiveVoiceState.LISTENING, LiveVoiceState.THINKING, LiveVoiceState.SPEAKING)) {
                return false
            }
            client.sendImageJpeg(jpegBytes)
            return true
        }

        fun sendLanguageUpdate(context: Context, instruction: String) {
            if (!isLiveConnected()) return
            val intent = Intent(context, LyraLiveService::class.java).apply {
                action = ACTION_UPDATE_LANGUAGE
                putExtra(EXTRA_LANGUAGE_INSTRUCTION, instruction)
            }
            runCatching { context.startService(intent) }
        }

        fun notifyConfigChanged(context: Context, resetSession: Boolean) {
            if (!_snapshot.value.isServiceRunning) return
            val intent = Intent(context, LyraLiveService::class.java).apply {
                action = ACTION_REFRESH_CONFIG
                putExtra(EXTRA_RESET_SESSION, resetSession)
            }
            runCatching { context.startService(intent) }
        }

        fun sendActionIfIdle(context: Context) {
            sendAction(context, ACTION_START_IF_IDLE)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, LyraLiveService::class.java).apply { this.action = action }
            runCatching {
                if (action == ACTION_START || action == ACTION_WAKE || action == ACTION_START_IF_IDLE) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                VoiceDiagnosticsLog.error("Service", "sendAction($action) blocked: ${err.message}")
                _snapshot.update {
                    it.copy(
                        state = LiveVoiceState.ERROR,
                        statusDetail = "Background voice start blocked: ${err.message ?: "App open karke Live Voice dabao."}"
                    )
                }
            }
        }
    }
}
