package com.lyra.ai.core.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class AudioRouteStatus(
    val capturing: Boolean = false,
    val routeLabel: String = "Idle",
    val audioSourceLabel: String = "Idle",
    val isBluetoothActive: Boolean = false,
    val isHeadsetConnected: Boolean = false,
    val aecEnabled: Boolean = false,
    val nsEnabled: Boolean = false,
    val agcEnabled: Boolean = false,
    val softwareEchoDuckingActive: Boolean = false,
    val framesSent: Long = 0L,
    val zeroSignalWarning: Boolean = false,
    val playbackDrainActive: Boolean = false,
    val lastError: String? = null
)

/**
 * Low-latency full-duplex audio pipeline for LYRA's Unified Gemini Live Brain:
 * - 16 kHz PCM16 mic capture (20 ms chunks) with AEC + NoiseSuppressor + AGC
 * - 24 kHz PCM16 playback with bounded queue + generation-safe flushPlayback()
 * - Smart AudioDeviceCallback routing (Bluetooth SCO/BLE -> Wired/USB headset -> Speakerphone)
 * - Automatic AudioRecord recovery on call/interruption read errors
 * - Restores saved AudioManager mode on stop()
 */
class AudioStreamManager(
    private val context: Context,
    private val ringBuffer: AudioRingBuffer = AudioRingBuffer(),
    val energyGate: EnergyGate = EnergyGate()
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val playbackLock = Any()
    private val playbackGeneration = AtomicInteger(0)

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var gainControl: AutomaticGainControl? = null
    private var captureJob: Job? = null
    private var playbackJob: Job? = null
    private var playbackChannel: Channel<PlaybackPacket>? = null
    private var deviceCallback: AudioDeviceCallback? = null

    private val muted = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val lastModelAudioEndMs = AtomicLong(0L)
    private val estimatedPlaybackEndMs = AtomicLong(0L)
    private val framesSentCounter = AtomicLong(0L)
    @Volatile
    private var lastPlaybackAmplitude: Float = 0f
    @Volatile
    private var currentAudioSource: Int = MediaRecorder.AudioSource.VOICE_COMMUNICATION
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private val focusLostMuted = AtomicBoolean(false)
    private var audioModeModified = false
    private var commModeActive = false
    @Volatile
    private var zeroSignalWarningActive = false

    private val _routeStatus = MutableStateFlow(AudioRouteStatus())
    val routeStatus: StateFlow<AudioRouteStatus> = _routeStatus.asStateFlow()

    private data class PlaybackPacket(
        val pcmBytes: ByteArray,
        val generation: Int,
        val onAmplitude: (Float) -> Unit
    )

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (!muted.get()) {
                    focusLostMuted.set(true)
                    muted.set(true)
                }
                flushPlayback()
                VoiceDiagnosticsLog.warn("Audio", "Audio focus lost — muted & flushed playback")
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (focusLostMuted.getAndSet(false)) {
                    muted.set(false)
                    VoiceDiagnosticsLog.info("Audio", "Audio focus regained — unmuted")
                }
            }
        }
    }

    fun isMuted(): Boolean = muted.get()

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
    }

    fun getPreRollAudioBytes(): ByteArray = ringBuffer.readAllAsPcm16Bytes()

    fun clearPreRoll() = ringBuffer.clear()

    fun isPlaybackDrainActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs < estimatedPlaybackEndMs.get()

    fun framesSentCount(): Long = framesSentCounter.get()

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onMicPcmChunk: (pcmBytes: ByteArray, samples: ShortArray, length: Int, amplitude: Float, isSpeech: Boolean) -> Unit,
        onPlaybackAmplitude: (Float) -> Unit,
        onCaptureError: (String) -> Unit = {}
    ): Boolean {
        if (running.get()) return true
        stop()

        val initResult = AUDIO_SOURCE_ORDER.firstNotNullOfOrNull { src ->
            createInitializedRecorder(src)?.let { rec -> src to rec }
        } ?: run {
            _routeStatus.value = _routeStatus.value.copy(
                capturing = false,
                lastError = "AudioRecord initialize nahi hua (mic busy ya permission denied)."
            )
            VoiceDiagnosticsLog.error("Audio", "AudioRecord initialization failed across all sources")
            return false
        }
        currentAudioSource = initResult.first
        val recorder = initResult.second
        attachAudioEffects(recorder.audioSessionId)

        val playMinBuf = AudioTrack.getMinBufferSize(
            PLAY_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(PLAY_SAMPLE_RATE / 10) // >= 100 ms buffer

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(PLAY_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(playMinBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()

        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            releaseEffects()
            runCatching { recorder.release() }
            runCatching { track?.release() }
            _routeStatus.value = _routeStatus.value.copy(lastError = "AudioTrack initialize nahi hua.")
            return false
        }

        requestAudioFocus()
        previousAudioMode = audioManager.mode
        @Suppress("DEPRECATION")
        previousSpeakerState = audioManager.isSpeakerphoneOn
        audioModeModified = true
        applyAudioModeForSource(currentAudioSource)
        registerDeviceCallback()
        applySmartAudioRouting()

        audioRecord = recorder
        audioTrack = track
        energyGate.reset()
        framesSentCounter.set(0L)
        estimatedPlaybackEndMs.set(0L)
        lastModelAudioEndMs.set(0L)
        zeroSignalWarningActive = false
        running.set(true)

        val startedOk = startRecorderVerified(recorder)
        if (!startedOk) {
            VoiceDiagnosticsLog.warn(
                "Audio",
                "${audioSourceLabel(currentAudioSource)} did not enter RECORDSTATE_RECORDING — trying fallback source"
            )
            val fallbackSrc = nextAudioSourceFallback(currentAudioSource)
            if (fallbackSrc != null) {
                val fallbackRec = createInitializedRecorder(fallbackSrc)
                if (fallbackRec != null && startRecorderVerified(fallbackRec)) {
                    releaseEffects()
                    runCatching { recorder.release() }
                    currentAudioSource = fallbackSrc
                    audioRecord = fallbackRec
                    attachAudioEffects(fallbackRec.audioSessionId)
                    applyAudioModeForSource(currentAudioSource)
                    applySmartAudioRouting()
                } else {
                    runCatching { fallbackRec?.release() }
                }
            }
        }
        runCatching { track.play() }

        val channel = Channel<PlaybackPacket>(capacity = PLAYBACK_QUEUE_CAPACITY)
        playbackChannel = channel
        playbackJob = scope.launch(Dispatchers.IO) {
            for (packet in channel) {
                if (!running.get() || packet.pcmBytes.isEmpty()) continue
                if (packet.generation != playbackGeneration.get()) continue
                val startPlayMs = System.currentTimeMillis()
                lastModelAudioEndMs.set(startPlayMs)
                val chunkDurationMs = (packet.pcmBytes.size / BYTES_PER_MS_24K).coerceAtLeast(10L)
                estimatedPlaybackEndMs.updateAndGet { prev ->
                    maxOf(startPlayMs, prev) + chunkDurationMs + PLAYBACK_DRAIN_PAD_MS
                }
                val pAmp = computePcmByteAmplitude(packet.pcmBytes)
                lastPlaybackAmplitude = pAmp
                packet.onAmplitude(pAmp)
                synchronized(playbackLock) {
                    val currentTrack = audioTrack ?: return@synchronized
                    if (packet.generation != playbackGeneration.get()) return@synchronized
                    runCatching {
                        if (currentTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                            currentTrack.play()
                        }
                        currentTrack.write(packet.pcmBytes, 0, packet.pcmBytes.size, AudioTrack.WRITE_BLOCKING)
                    }
                }
                lastModelAudioEndMs.set(System.currentTimeMillis())
            }
        }

        captureJob = scope.launch(Dispatchers.IO) {
            val frameSamples = ShortArray(CHUNK_SAMPLES)
            var pcmScratch = ByteArray(CHUNK_SAMPLES * 2)
            var activeRecorder = audioRecord ?: recorder
            var consecutiveErrors = 0
            var consecutiveZeroFrames = 0
            var startupZeroGraceUsed = 0
            var fallbackSourcesTried = mutableSetOf(currentAudioSource)

            while (isActive && running.get()) {
                val read = runCatching { activeRecorder.read(frameSamples, 0, frameSamples.size) }.getOrDefault(AudioRecord.ERROR)
                if (read <= 0) {
                    if (read == 0 && startupZeroGraceUsed < STARTUP_ZERO_READ_GRACE_COUNT && framesSentCounter.get() == 0L) {
                        startupZeroGraceUsed++
                        delay(STARTUP_GRACE_DELAY_MS)
                        continue
                    }
                    consecutiveErrors++
                    if (consecutiveErrors == 1 || consecutiveErrors % 5 == 0) {
                        VoiceDiagnosticsLog.warn(
                            "Audio",
                            "AudioRecord read=$read on ${audioSourceLabel(currentAudioSource)} (attempt $consecutiveErrors)"
                        )
                    }
                    if (consecutiveErrors >= MAX_CONSECUTIVE_READ_ERRORS) {
                        val nextSource = AUDIO_SOURCE_ORDER.firstOrNull { it !in fallbackSourcesTried }
                            ?: nextAudioSourceFallback(currentAudioSource)
                        val previousLabel = audioSourceLabel(currentAudioSource)
                        if (nextSource != null && nextSource !in fallbackSourcesTried) {
                            fallbackSourcesTried.add(nextSource)
                            val recovered = recreateRecorder(nextSource)
                            if (recovered != null) {
                                currentAudioSource = nextSource
                                activeRecorder = recovered
                                consecutiveErrors = 0
                                consecutiveZeroFrames = 0
                                startupZeroGraceUsed = 0
                                applyAudioModeForSource(currentAudioSource)
                                applySmartAudioRouting()
                                VoiceDiagnosticsLog.info(
                                    "Audio",
                                    "AudioRecord recovered: $previousLabel -> ${audioSourceLabel(nextSource)}"
                                )
                                updateRouteSnapshot()
                                continue
                            }
                        }
                        val errMsg = "Mic recover nahi hua (read=$read). App restart ya Bluetooth disconnect karke try karo."
                        _routeStatus.value = _routeStatus.value.copy(
                            capturing = false,
                            lastError = errMsg
                        )
                        onCaptureError(errMsg)
                        break
                    }
                    delay(READ_ERROR_BACKOFF_MS)
                    continue
                }
                consecutiveErrors = 0

                val amp = energyGate.computeNormalizedRms(frameSamples, read)
                val isSpeech = energyGate.updateAndIsSpeech(amp)
                if (muted.get()) {
                    consecutiveZeroFrames = 0
                    onMicPcmChunk(EMPTY_BYTES, frameSamples, 0, 0f, false)
                    continue
                }

                // Flatline digital-zero detection: if OEM mic driver delivers pure 0.000 RMS continuously
                // for ~1.8s, warn and rotate to the next capture source automatically.
                if (amp <= FLATLINE_RMS_EPSILON) {
                    consecutiveZeroFrames++
                    if (isFlatlineZero(amp, consecutiveZeroFrames, FLATLINE_ZERO_FRAME_LIMIT)) {
                        zeroSignalWarningActive = true
                        val nextSource = AUDIO_SOURCE_ORDER.firstOrNull { it !in fallbackSourcesTried }
                        if (nextSource != null) {
                            val previousLabel = audioSourceLabel(currentAudioSource)
                            fallbackSourcesTried.add(nextSource)
                            val recovered = recreateRecorder(nextSource)
                            if (recovered != null) {
                                currentAudioSource = nextSource
                                activeRecorder = recovered
                                consecutiveZeroFrames = 0
                                applyAudioModeForSource(currentAudioSource)
                                applySmartAudioRouting()
                                VoiceDiagnosticsLog.warn(
                                    "Audio",
                                    "Flatline 0-RMS detected on $previousLabel — switched to ${audioSourceLabel(nextSource)}"
                                )
                                updateRouteSnapshot()
                                continue
                            }
                        }
                    }
                } else {
                    if (zeroSignalWarningActive) {
                        zeroSignalWarningActive = false
                    }
                    consecutiveZeroFrames = 0
                }

                ringBuffer.write(frameSamples, read)

                // Never drop continuous PCM chunks; when hardware AEC is unavailable,
                // apply gentle software echo-ducking while speaker AudioTrack is draining.
                val hasHardwareAec = echoCanceler?.enabled == true
                val nowMs = System.currentTimeMillis()
                val sinceModelAudio = if (nowMs < estimatedPlaybackEndMs.get()) {
                    0L
                } else {
                    nowMs - lastModelAudioEndMs.get()
                }
                if (shouldDuckForEcho(hasHardwareAec, sinceModelAudio, amp, lastPlaybackAmplitude)) {
                    attenuatePcm16InPlace(frameSamples, read, ECHO_DUCK_FACTOR)
                }

                val byteCount = read * 2
                if (pcmScratch.size != byteCount) {
                    pcmScratch = ByteArray(byteCount)
                }
                writeShortsLittleEndian(frameSamples, read, pcmScratch)
                val count = framesSentCounter.incrementAndGet()
                if (count % 25L == 0L) {
                    updateRouteSnapshot()
                }
                onMicPcmChunk(pcmScratch.copyOf(byteCount), frameSamples, read, amp, isSpeech)
            }
            onPlaybackAmplitude(0f)
        }
        updateRouteSnapshot()
        val snap = _routeStatus.value
        VoiceDiagnosticsLog.info(
            "Audio",
            "Capture active (${snap.audioSourceLabel}, route=${snap.routeLabel}, commMode=$commModeActive, AEC=${snap.aecEnabled}, NS=${snap.nsEnabled}, AGC=${snap.agcEnabled}, softEcho=${snap.softwareEchoDuckingActive})"
        )
        return true
    }

    fun playPcm24k(pcmBytes: ByteArray, onAmplitude: (Float) -> Unit) {
        if (!running.get() || pcmBytes.isEmpty()) return
        val ch = playbackChannel ?: return
        val packet = PlaybackPacket(pcmBytes, playbackGeneration.get(), onAmplitude)
        if (!ch.trySend(packet).isSuccess) {
            // Bounded backpressure: drop oldest queued chunk instead of growing RAM unboundedly
            ch.tryReceive()
            ch.trySend(packet)
        }
    }

    fun flushPlayback() {
        val nextGen = playbackGeneration.incrementAndGet()
        lastPlaybackAmplitude = 0f
        estimatedPlaybackEndMs.set(0L)
        val ch = playbackChannel
        if (ch != null) {
            while (ch.tryReceive().isSuccess) {
                // Drain stale chunks immediately on barge-in
            }
        }
        synchronized(playbackLock) {
            val track = audioTrack ?: return
            if (playbackGeneration.get() != nextGen) return
            runCatching {
                track.pause()
                track.flush()
                track.play()
            }
        }
    }

    fun stop() {
        if (!running.getAndSet(false) && audioRecord == null && audioTrack == null) return
        playbackGeneration.incrementAndGet()
        lastPlaybackAmplitude = 0f

        captureJob?.cancel()
        captureJob = null
        playbackChannel?.close()
        playbackChannel = null
        playbackJob?.cancel()
        playbackJob = null

        unregisterDeviceCallback()
        releaseEffects()

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        synchronized(playbackLock) {
            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.stop()
                audioTrack?.release()
            }
            audioTrack = null
        }

        if (audioModeModified) {
            restoreRoutingAndMode()
            abandonAudioFocus()
            audioModeModified = false
        }
        focusLostMuted.set(false)
        _routeStatus.value = AudioRouteStatus(capturing = false, routeLabel = "Stopped")
    }

    @SuppressLint("MissingPermission")
    private fun createInitializedRecorder(source: Int): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            MIC_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(MIC_SAMPLE_RATE / 10) // >= 100 ms ring

        val recorder = runCatching {
            AudioRecord(
                source,
                MIC_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return null

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return null
        }
        return recorder
    }

    private fun startRecorderVerified(recorder: AudioRecord): Boolean {
        runCatching { recorder.startRecording() }
        return runCatching { recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING }.getOrDefault(false)
    }

    private fun applyAudioModeForSource(source: Int) {
        val wantComm = shouldUseCommunicationMode(source)
        runCatching {
            if (wantComm) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                commModeActive = true
            } else {
                // Release VoIP/telecom mode on fallback sources so OEM routing never mutes capture.
                audioManager.mode = AudioManager.MODE_NORMAL
                commModeActive = false
            }
        }
    }

    private suspend fun recreateRecorder(source: Int): AudioRecord? {
        releaseEffects()
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        delay(200L)
        val fresh = createInitializedRecorder(source) ?: return null
        attachAudioEffects(fresh.audioSessionId)
        audioRecord = fresh
        if (!startRecorderVerified(fresh)) {
            releaseEffects()
            runCatching { fresh.release() }
            audioRecord = null
            return null
        }
        updateRouteSnapshot()
        return fresh
    }

    private fun attachAudioEffects(sessionId: Int) {
        releaseEffects()
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (AutomaticGainControl.isAvailable()) {
            gainControl = runCatching {
                AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
    }

    private fun releaseEffects() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { gainControl?.release() }
        gainControl = null
    }

    private fun registerDeviceCallback() {
        unregisterDeviceCallback()
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                if (running.get()) {
                    applySmartAudioRouting()
                    updateRouteSnapshot()
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                if (running.get()) {
                    applySmartAudioRouting()
                    updateRouteSnapshot()
                }
            }
        }
        deviceCallback = cb
        runCatching { audioManager.registerAudioDeviceCallback(cb, mainHandler) }
    }

    private fun unregisterDeviceCallback() {
        val cb = deviceCallback ?: return
        runCatching { audioManager.unregisterAudioDeviceCallback(cb) }
        deviceCallback = null
    }

    /**
     * Prefers Bluetooth headset (BLE/SCO) -> Wired/USB headset -> Built-in speakerphone.
     */
    private fun applySmartAudioRouting() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val devices = audioManager.availableCommunicationDevices
                val bt = devices.firstOrNull { isBluetoothDevice(it.type) }
                val wired = devices.firstOrNull { isWiredHeadsetDevice(it.type) }
                val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                val preferred = bt ?: wired ?: speaker
                if (preferred != null) {
                    val ok = audioManager.setCommunicationDevice(preferred)
                    if (!ok && bt != null && speaker != null && preferred === bt) {
                        VoiceDiagnosticsLog.warn("Audio", "Bluetooth communication device rejected — falling back to speakerphone")
                        audioManager.setCommunicationDevice(speaker)
                    }
                }
            }
        } else {
            val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
            val hasBt = outputs.any { isBluetoothDevice(it.type) }
            val hasWired = outputs.any { isWiredHeadsetDevice(it.type) }
            @Suppress("DEPRECATION")
            runCatching {
                if (hasBt) {
                    audioManager.isSpeakerphoneOn = false
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                } else if (hasWired) {
                    audioManager.isBluetoothScoOn = false
                    audioManager.stopBluetoothSco()
                    audioManager.isSpeakerphoneOn = false
                } else {
                    audioManager.isBluetoothScoOn = false
                    audioManager.stopBluetoothSco()
                    audioManager.isSpeakerphoneOn = true
                }
            }
        }
    }

    private fun restoreRoutingAndMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
                audioManager.isSpeakerphoneOn = previousSpeakerState
            }
        }
        runCatching { audioManager.mode = previousAudioMode }
    }

    private fun updateRouteSnapshot() {
        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        val hasBt = outputs.any { isBluetoothDevice(it.type) }
        val hasWired = outputs.any { isWiredHeadsetDevice(it.type) }
        val label = when {
            hasBt -> "Bluetooth"
            hasWired -> "Wired/USB headset"
            else -> "Speakerphone"
        }
        val aecOn = echoCanceler?.enabled == true
        val draining = isPlaybackDrainActive()
        _routeStatus.value = AudioRouteStatus(
            capturing = running.get(),
            routeLabel = label,
            audioSourceLabel = if (running.get()) audioSourceLabel(currentAudioSource) else "Idle",
            isBluetoothActive = hasBt,
            isHeadsetConnected = hasWired,
            aecEnabled = aecOn,
            nsEnabled = noiseSuppressor?.enabled == true,
            agcEnabled = gainControl?.enabled == true,
            softwareEchoDuckingActive = running.get() && !aecOn,
            framesSent = framesSentCounter.get(),
            zeroSignalWarning = zeroSignalWarningActive,
            playbackDrainActive = draining,
            lastError = null
        )
    }

    private fun isBluetoothDevice(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    }

    private fun isWiredHeadsetDevice(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun requestAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }
    }

    private fun abandonAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(audioFocusListener)
            }
        }
    }

    private fun writeShortsLittleEndian(samples: ShortArray, length: Int, out: ByteArray) {
        var idx = 0
        for (i in 0 until length) {
            val s = samples[i].toInt()
            out[idx++] = (s and 0xFF).toByte()
            out[idx++] = ((s ushr 8) and 0xFF).toByte()
        }
    }

    private fun computePcmByteAmplitude(bytes: ByteArray): Float {
        if (bytes.size < 2) return 0f
        var sumSq = 0.0
        val count = bytes.size / 2
        for (i in 0 until count) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort() / 32768.0
            sumSq += sample * sample
        }
        return kotlin.math.sqrt(sumSq / count).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        const val MIC_SAMPLE_RATE = 16_000
        const val PLAY_SAMPLE_RATE = 24_000
        const val CHUNK_SAMPLES = 320 // 20 ms @ 16 kHz for ultra-low Live latency
        const val ECHO_TAIL_MS = 380L
        const val ECHO_DUCK_FACTOR = 0.16f
        private const val PLAYBACK_QUEUE_CAPACITY = 48
        private const val MAX_CONSECUTIVE_READ_ERRORS = 10
        private const val READ_ERROR_BACKOFF_MS = 45L
        private const val STARTUP_ZERO_READ_GRACE_COUNT = 5
        private const val STARTUP_GRACE_DELAY_MS = 30L
        private const val FLATLINE_RMS_EPSILON = 0.00005f
        private const val FLATLINE_ZERO_FRAME_LIMIT = 75 // ~1.5s @ 20ms chunks
        private const val BYTES_PER_MS_24K = 48L // 24 kHz mono PCM16
        private const val PLAYBACK_DRAIN_PAD_MS = 120L
        private val EMPTY_BYTES = ByteArray(0)

        internal val AUDIO_SOURCE_ORDER = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )

        internal fun nextAudioSourceFallback(currentSource: Int): Int? {
            val idx = AUDIO_SOURCE_ORDER.indexOf(currentSource)
            return if (idx in 0 until AUDIO_SOURCE_ORDER.lastIndex) {
                AUDIO_SOURCE_ORDER[idx + 1]
            } else {
                null
            }
        }

        internal fun shouldUseCommunicationMode(source: Int): Boolean =
            source == MediaRecorder.AudioSource.VOICE_COMMUNICATION

        internal fun isFlatlineZero(
            rms: Float,
            consecutiveZeroFrames: Int,
            thresholdFrames: Int = FLATLINE_ZERO_FRAME_LIMIT
        ): Boolean = rms <= FLATLINE_RMS_EPSILON && consecutiveZeroFrames >= thresholdFrames

        internal fun audioSourceLabel(source: Int): String = when (source) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMM"
            MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_REC"
            MediaRecorder.AudioSource.MIC -> "MIC"
            else -> "SRC_$source"
        }

        internal fun shouldDuckForEcho(
            aecEnabled: Boolean,
            sinceModelAudioMs: Long,
            inputAmp: Float,
            playbackAmp: Float
        ): Boolean {
            if (aecEnabled) return false
            if (sinceModelAudioMs !in 0..ECHO_TAIL_MS) return false
            // Elevated barge-in threshold proportional to speaker output so echo is attenuated
            // while deliberate human interruption passes straight through untouched.
            val bargeInThreshold = (0.045f + playbackAmp * 0.25f).coerceIn(0.045f, 0.18f)
            return inputAmp < bargeInThreshold
        }

        internal fun attenuatePcm16InPlace(samples: ShortArray, length: Int, factor: Float) {
            val safeLen = length.coerceAtMost(samples.size)
            val safeFactor = factor.coerceIn(0f, 1f)
            for (i in 0 until safeLen) {
                samples[i] = (samples[i] * safeFactor).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }
}
