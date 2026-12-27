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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class LiveServiceSnapshot(
    val isServiceRunning: Boolean = false,
    val state: LiveVoiceState = LiveVoiceState.IDLE,
    val muted: Boolean = false,
    val activeModelId: String = "",
    val lastTranscript: String = "",
    val lastUserTranscript: String = "",
    val statusDetail: String = "Mic mute hai — unmute ya live tap karo",
    val amplitude: Float = 0f,
    val overlayPermissionGranted: Boolean = false,
    val audioRouteLabel: String = "Idle",
    val isBluetoothActive: Boolean = false,
    val aecEnabled: Boolean = false,
    val nsEnabled: Boolean = false,
    val agcEnabled: Boolean = false,
    val sessionResumable: Boolean = false,
    val pttActive: Boolean = false
)

/**
 * Foreground microphone service keeping LYRA Live Voice running over other apps.
 * - Wires affectiveVoice (with safe fallback on 1007 rejection), speakingSpeed, manualMicMode, and wakePhrases.
 * - Runs low-power wake-word-only AudioRecord capture during sleep when Sherpa-ONNX is ready.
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
    private var reconnectJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val lastOverlayUpdateMs = AtomicLong(0L)
    private val transcriptBuffer = StringBuilder()
    private val userTranscriptBuffer = StringBuilder()
    private var shouldResetTranscript = false
    private val reconnectAttempts = AtomicInteger(0)
    private var retriedWithoutAffectiveField = false
    private var screenReceiverRegistered = false
    private var networkCallbackRegistered = false
    private var connectivityManager: ConnectivityManager? = null

    @Volatile
    private var intentionalSleepOrStop = false
    @Volatile
    private var pttTalking = false
    @Volatile
    private var lastManualMode = false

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
        registerScreenReceiver()
        registerNetworkCallback()

        val app = (application as LyraApplication).container
        app.wakeWordEngine.setListener { phrase, _ ->
            if (_snapshot.value.state == LiveVoiceState.SLEEPING) {
                serviceScope.launch {
                    updateSnapshot { it.copy(statusDetail = "Woke by '$phrase' — reconnecting...") }
                    startLiveSession(replayPreRoll = true, useAffectiveField = true)
                }
            }
        }

        serviceScope.launch {
            audioManager.routeStatus.collect { route ->
                updateSnapshot {
                    it.copy(
                        audioRouteLabel = route.routeLabel,
                        isBluetoothActive = route.isBluetoothActive,
                        aecEnabled = route.aecEnabled,
                        nsEnabled = route.nsEnabled,
                        agcEnabled = route.agcEnabled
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
            VoiceDiagnosticsLog.warn("Service", "Restarted with null intent — entering safe sleep state")
            enterSleepMode("Service recovered — Tap Wake ya 'Hey LYRA'.")
            return START_STICKY
        }

        when (intent.action) {
            ACTION_START, ACTION_WAKE -> {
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
                retriedWithoutAffectiveField = false
                val replay = intent.action == ACTION_WAKE
                sessionJob?.cancel()
                reconnectJob?.cancel()
                sessionJob = serviceScope.launch {
                    startLiveSession(replayPreRoll = replay, useAffectiveField = true)
                }
            }
            ACTION_TOGGLE_MUTE -> {
                val newMuted = !audioManager.isMuted()
                audioManager.setMuted(newMuted)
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
            ACTION_SLEEP -> {
                enterSleepMode("Sleeping — zero API cost. Tap Wake ya 'Hey LYRA'.")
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

    private suspend fun startLiveSession(replayPreRoll: Boolean, useAffectiveField: Boolean) {
        val app = (application as LyraApplication).container
        val apiKey = app.apiKeyStore.getGeminiKey().orEmpty()
        if (apiKey.isBlank()) {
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

        val prefs = app.prefsRepo.getSnapshot()
        app.wakeWordEngine.setSensitivity(prefs.wakeWordSensitivity)
        app.wakeWordEngine.setKeywords(prefs.wakePhrases)
        lastManualMode = prefs.manualMicMode || prefs.pauseAfterSpeak == PauseAfterSpeak.OFF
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
                muted = false,
                pttActive = false,
                statusDetail = "Live model dhoondh rahi hoon...",
                overlayPermissionGranted = overlayController.canDrawOverlay(),
                sessionResumable = liveClient.hasResumptionHandle()
            )
        }
        audioManager.setMuted(false)
        refreshNotification(force = true)

        val resolution = liveClient.resolveWorkingLiveModel(
            apiKey = apiKey,
            preferredModelId = prefs.liveVoiceModelId,
            voiceName = prefs.voiceName,
            affectiveVoice = prefs.affectiveVoice
        ).getOrElse { err ->
            releaseWakeLock()
            VoiceDiagnosticsLog.error("Service", "Model discovery failed: ${err.message}")
            updateSnapshot {
                it.copy(
                    state = LiveVoiceState.ERROR,
                    statusDetail = err.message ?: "Live model nahi mila."
                )
            }
            refreshNotification(force = true)
            return
        }
        val modelId = resolution.modelId
        val apiVersion = resolution.apiVersion
        if (resolution.switchedFromPreferred) {
            VoiceDiagnosticsLog.warn(
                "Service",
                "'${resolution.preferredModelId}' unavailable — auto-switched to '$modelId' ($apiVersion)"
            )
        }

        val activeSessionId = app.chatRepo.getOrCreateActiveSession()
        val activeProject = app.codingAssistant.state.value.activeProject
        val memoryCtx = app.unifiedMemory.buildUnifiedContext(
            query = app.codingAssistant.state.value.goal,
            activeProject = activeProject,
            activeSessionId = activeSessionId
        )
        val liveDevCtx = app.codingAssistant.buildLiveContextForChat()
        val speedNote = when {
            prefs.speakingSpeed <= 0.85f -> "Speak at a slightly slower, relaxed pace."
            prefs.speakingSpeed >= 1.2f -> "Speak briskly and energetically at a slightly faster pace."
            else -> ""
        }
        val sysPrompt = buildString {
            appendLine(prefs.persona)
            appendLine(prefs.language.instruction)
            appendLine(prefs.voicePreset.stylePrompt)
            appendLine(prefs.voiceStyle.prompt)
            if (speedNote.isNotBlank()) appendLine(speedNote)
            if (prefs.userName.isNotBlank()) appendLine("User's name: ${prefs.userName}.")
            appendLine("Use dispatch_tasks for phone/Termux actions, get_task_status for progress, stop_all_tasks to cancel, and go_to_sleep when user says bye/sleep.")
            appendLine("You share one unified session with Text Chat. Never re-ask for context already listed below.")
            if (liveDevCtx.isNotBlank()) appendLine(liveDevCtx)
            if (memoryCtx.isNotBlank()) appendLine(memoryCtx)
        }.trim()

        val toolHandler = object : LiveToolHandler {
            override fun dispatchTasks(goal: String): String {
                val devRunning = app.codingAssistant.state.value.running
                app.taskDispatcher.dispatch(goal, cancelExisting = !devRunning)
                return "Tasks started for: $goal"
            }

            override fun getTaskStatus(): String = app.taskDispatcher.getLiveStatusSummary()

            override fun stopAllTasks(): String {
                app.taskDispatcher.stopAll()
                return "All running tasks stopped."
            }

            override fun goToSleep(): String {
                serviceScope.launch { enterSleepMode("Sleeping — Hey LYRA ya Wake tap karo.") }
                return "Going to sleep now."
            }
        }

        val callbacks = object : LiveSessionCallbacks {
            override fun onConnected(modelId: String) {
                reconnectAttempts.set(0)
                val startedAudio = audioManager.start(
                    scope = serviceScope,
                    onMicPcmChunk = { bytes, samples, length, amp, isSpeech ->
                        if (_snapshot.value.state == LiveVoiceState.SLEEPING) {
                            if (isSpeech) app.wakeWordEngine.feed(samples, length)
                        } else if (bytes.isNotEmpty()) {
                            // Gate uplink during silence in auto-VAD mode or when PTT isn't held
                            val allowSend = if (lastManualMode) pttTalking else isSpeech
                            if (allowSend) {
                                liveClient.sendPcm16k(bytes, hasSpeech = isSpeech)
                            }
                            if (_snapshot.value.state == LiveVoiceState.LISTENING) {
                                updateSnapshot { it.copy(amplitude = if (allowSend) amp else amp * 0.25f) }
                                updateOverlayThrottled(LiveVoiceState.LISTENING, amp)
                            }
                        }
                    },
                    onPlaybackAmplitude = { amp ->
                        updateSnapshot { it.copy(amplitude = amp) }
                    }
                )
                if (!startedAudio) {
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

                val modeHint = if (lastManualMode) " · PTT" else ""
                updateSnapshot {
                    it.copy(
                        state = LiveVoiceState.LISTENING,
                        activeModelId = modelId,
                        sessionResumable = liveClient.hasResumptionHandle(),
                        statusDetail = "Sun rahi hoon ($modelId · ${prefs.voiceName}$modeHint)..."
                    )
                }
                serviceScope.launch {
                    overlayController.update(LiveVoiceState.LISTENING, 0.2f, audioManager.isMuted())
                }
                refreshNotification(force = true)
            }

            override fun onAudioChunk24k(pcmBytes: ByteArray) {
                updateSnapshot { it.copy(state = LiveVoiceState.SPEAKING, statusDetail = "LYRA bol rahi hai...") }
                refreshNotification()
                audioManager.playPcm24k(pcmBytes) { amp ->
                    updateSnapshot { it.copy(amplitude = amp) }
                    updateOverlayThrottled(LiveVoiceState.SPEAKING, amp)
                }
            }

            override fun onTranscript(text: String) {
                synchronized(transcriptBuffer) {
                    if (shouldResetTranscript) {
                        transcriptBuffer.setLength(0)
                        shouldResetTranscript = false
                    }
                    if (transcriptBuffer.isNotEmpty() && !transcriptBuffer.endsWith(" ") && !text.startsWith(" ")) {
                        transcriptBuffer.append(' ')
                    }
                    transcriptBuffer.append(text)
                    val display = transcriptBuffer.toString().trim().takeLast(240)
                    updateSnapshot { it.copy(lastTranscript = display) }
                }
            }

            override fun onUserTranscript(text: String) {
                synchronized(userTranscriptBuffer) {
                    if (userTranscriptBuffer.length > 180) userTranscriptBuffer.setLength(0)
                    if (userTranscriptBuffer.isNotEmpty() && !userTranscriptBuffer.endsWith(" ") && !text.startsWith(" ")) {
                        userTranscriptBuffer.append(' ')
                    }
                    userTranscriptBuffer.append(text)
                    val display = userTranscriptBuffer.toString().trim().takeLast(180)
                    updateSnapshot { it.copy(lastUserTranscript = display) }
                }
            }

            override fun onThinking() {
                updateSnapshot { it.copy(state = LiveVoiceState.THINKING, statusDetail = "Soch rahi hoon...") }
                updateOverlayThrottled(LiveVoiceState.THINKING, 0.35f, force = true)
                refreshNotification()
            }

            override fun onInterrupted() {
                audioManager.flushPlayback()
                shouldResetTranscript = true
                updateSnapshot { it.copy(state = LiveVoiceState.LISTENING, statusDetail = "Barge-in — sun rahi hoon...") }
                updateOverlayThrottled(LiveVoiceState.LISTENING, 0.25f, force = true)
                refreshNotification()
            }

            override fun onTurnComplete() {
                shouldResetTranscript = true
                // Persist both finalized voice transcripts into the SAME shared Chat session
                val userSpoken = synchronized(userTranscriptBuffer) {
                    val s = userTranscriptBuffer.toString().trim()
                    userTranscriptBuffer.setLength(0)
                    s
                }
                val modelSpoken = synchronized(transcriptBuffer) {
                    transcriptBuffer.toString().trim()
                }
                if (userSpoken.isNotEmpty() || modelSpoken.isNotEmpty()) {
                    serviceScope.launch {
                        val sid = app.chatRepo.getOrCreateActiveSession()
                        if (userSpoken.isNotEmpty()) {
                            app.chatRepo.addVoiceTurnIfNew(sid, "user", userSpoken)
                        }
                        if (modelSpoken.isNotEmpty()) {
                            app.chatRepo.addVoiceTurnIfNew(sid, "model", modelSpoken)
                        }
                    }
                }
                if (_snapshot.value.state == LiveVoiceState.SPEAKING) {
                    updateSnapshot { it.copy(state = LiveVoiceState.LISTENING, amplitude = 0f, statusDetail = "Sun rahi hoon...") }
                    updateOverlayThrottled(LiveVoiceState.LISTENING, 0.15f, force = true)
                    refreshNotification()
                }
            }

            override fun onIdleTimeout() {
                serviceScope.launch {
                    enterSleepMode("2 min shaanti ke baad sleeping (zero API cost).")
                }
            }

            override fun onDisconnected(reason: String, closeCode: Int) {
                val snap = _snapshot.value
                if (intentionalSleepOrStop) return

                // Automatic fallback if model rejects `enableAffectiveDialog` field with 1007
                if (closeCode == 1007 && useAffectiveField && !retriedWithoutAffectiveField) {
                    retriedWithoutAffectiveField = true
                    VoiceDiagnosticsLog.warn("Service", "Model rejected enableAffectiveDialog — retrying with prompt tone only")
                    serviceScope.launch {
                        startLiveSession(replayPreRoll = false, useAffectiveField = false)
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

        val effectivePause = if (prefs.manualMicMode) PauseAfterSpeak.OFF else prefs.pauseAfterSpeak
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
            includeAffectiveField = prefs.affectiveVoice && useAffectiveField,
            useSessionResumption = true,
            apiVersion = apiVersion
        )
        activeLiveClient = liveClient
    }

    private fun scheduleReconnect(delayMs: Long, replayPreRoll: Boolean) {
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            delay(delayMs)
            if (!intentionalSleepOrStop && _snapshot.value.isServiceRunning) {
                startLiveSession(replayPreRoll = replayPreRoll, useAffectiveField = !retriedWithoutAffectiveField)
            }
        }
    }

    private fun enterSleepMode(reason: String) {
        intentionalSleepOrStop = true
        pttTalking = false
        sessionJob?.cancel()
        sessionJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        activeLiveClient = null
        liveClient.disconnect("Sleep")
        releaseWakeLock()
        overlayController.remove()
        val app = (application as LyraApplication).container
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        if (app.wakeWordEngine.isReady && hasMic) {
            app.wakeWordEngine.startListening()
            audioManager.startWakeWordOnly(serviceScope) { samples, length, _ ->
                if (_snapshot.value.state == LiveVoiceState.SLEEPING) {
                    app.wakeWordEngine.feed(samples, length)
                }
            }
        } else {
            audioManager.stop()
        }
        updateSnapshot {
            it.copy(
                isServiceRunning = true,
                state = LiveVoiceState.SLEEPING,
                amplitude = 0f,
                pttActive = false,
                statusDetail = reason
            )
        }
        refreshNotification(force = true)
    }

    private fun stopEverything() {
        intentionalSleepOrStop = true
        pttTalking = false
        sessionJob?.cancel()
        sessionJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        activeLiveClient = null
        liveClient.clearResumptionHandle()
        liveClient.disconnect("Stopped by user")
        audioManager.stop()
        ttsManager.stop()
        releaseWakeLock()
        overlayController.remove()
        val app = (application as LyraApplication).container
        app.wakeWordEngine.stopListening()
        _snapshot.value = LiveServiceSnapshot(
            isServiceRunning = false,
            state = LiveVoiceState.IDLE,
            muted = false,
            statusDetail = "Mic mute hai — unmute ya live tap karo",
            overlayPermissionGranted = overlayController.canDrawOverlay()
        )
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
        val mutePi = serviceActionPendingIntent(ACTION_TOGGLE_MUTE, 1, foreground = false)
        val wakePi = serviceActionPendingIntent(ACTION_WAKE, 2, foreground = true)
        val stopPi = serviceActionPendingIntent(ACTION_STOP, 3, foreground = false)

        val statusTitle = when {
            muted -> "LYRA · Muted"
            else -> "LYRA · ${state.label}"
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
            .addAction(0, if (muted) "Unmute" else "Mute", mutePi)
            .addAction(0, if (state == LiveVoiceState.ERROR) "Retry" else "Wake", wakePi)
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

        const val ACTION_START = "com.lyra.ai.live.START"
        const val ACTION_WAKE = "com.lyra.ai.live.WAKE"
        const val ACTION_TOGGLE_MUTE = "com.lyra.ai.live.MUTE"
        const val ACTION_PTT_START = "com.lyra.ai.live.PTT_START"
        const val ACTION_PTT_END = "com.lyra.ai.live.PTT_END"
        const val ACTION_SLEEP = "com.lyra.ai.live.SLEEP"
        const val ACTION_STOP = "com.lyra.ai.live.STOP"
        const val ACTION_UPDATE_LANGUAGE = "com.lyra.ai.live.UPDATE_LANGUAGE"
        const val EXTRA_LANGUAGE_INSTRUCTION = "extra_language_instruction"

        @Volatile
        private var activeLiveClient: GeminiLiveClient? = null

        private val _snapshot = MutableStateFlow(LiveServiceSnapshot())
        val snapshot: StateFlow<LiveServiceSnapshot> = _snapshot.asStateFlow()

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
            if (activeLiveClient == null) return
            val intent = Intent(context, LyraLiveService::class.java).apply {
                action = ACTION_UPDATE_LANGUAGE
                putExtra(EXTRA_LANGUAGE_INSTRUCTION, instruction)
            }
            runCatching { context.startService(intent) }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, LyraLiveService::class.java).apply { this.action = action }
            runCatching {
                if (action == ACTION_START || action == ACTION_WAKE) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                VoiceDiagnosticsLog.error("Service", "sendAction($action) blocked: ${err.message}")
                _snapshot.update {
                    it.copy(
                        state = LiveVoiceState.ERROR,
                        statusDetail = "Background voice start blocked: ${err.message ?: "App open karke Start dabao."}"
                    )
                }
            }
        }
    }
}
