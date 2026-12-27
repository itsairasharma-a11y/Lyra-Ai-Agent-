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
import com.lyra.ai.core.wakeword.AudioRingBuffer
import com.lyra.ai.core.wakeword.EnergyGate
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
    val wakeWordOnlyMode: Boolean = false,
    val routeLabel: String = "Idle",
    val isBluetoothActive: Boolean = false,
    val isHeadsetConnected: Boolean = false,
    val aecEnabled: Boolean = false,
    val nsEnabled: Boolean = false,
    val agcEnabled: Boolean = false,
    val lastError: String? = null
)

/**
 * Full-duplex audio pipeline for LYRA Live Voice:
 * - 16 kHz PCM16 mic capture (40 ms chunks) with AEC + NoiseSuppressor + AGC
 * - 24 kHz PCM16 playback with bounded queue + generation-safe flushPlayback()
 * - Smart AudioDeviceCallback routing (Bluetooth SCO/BLE -> Wired/USB headset -> Speakerphone)
 * - Automatic AudioRecord recovery on call/interruption read errors
 * - Restores saved AudioManager mode on stop()
 * - Lightweight wake-word-only capture mode for low-power sleep listening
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
    private val wakeOnlyMode = AtomicBoolean(false)
    private val lastModelAudioEndMs = AtomicLong(0L)
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private val focusLostMuted = AtomicBoolean(false)
    private var audioModeModified = false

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

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onMicPcmChunk: (pcmBytes: ByteArray, samples: ShortArray, length: Int, amplitude: Float, isSpeech: Boolean) -> Unit,
        onPlaybackAmplitude: (Float) -> Unit
    ): Boolean {
        if (running.get() && !wakeOnlyMode.get()) return true
        stop()

        val recorder = createInitializedRecorder(MediaRecorder.AudioSource.VOICE_COMMUNICATION) ?: run {
            _routeStatus.value = _routeStatus.value.copy(
                capturing = false,
                lastError = "AudioRecord initialize nahi hua (mic busy ya permission denied)."
            )
            VoiceDiagnosticsLog.error("Audio", "AudioRecord initialization failed")
            return false
        }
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
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioModeModified = true
        registerDeviceCallback()
        applySmartAudioRouting()

        audioRecord = recorder
        audioTrack = track
        wakeOnlyMode.set(false)
        energyGate.reset()
        running.set(true)

        runCatching { recorder.startRecording() }
        runCatching { track.play() }

        val channel = Channel<PlaybackPacket>(capacity = PLAYBACK_QUEUE_CAPACITY)
        playbackChannel = channel
        playbackJob = scope.launch(Dispatchers.IO) {
            for (packet in channel) {
                if (!running.get() || packet.pcmBytes.isEmpty()) continue
                if (packet.generation != playbackGeneration.get()) continue
                lastModelAudioEndMs.set(System.currentTimeMillis())
                packet.onAmplitude(computePcmByteAmplitude(packet.pcmBytes))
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
            var activeRecorder = recorder
            var consecutiveErrors = 0

            while (isActive && running.get()) {
                val read = runCatching { activeRecorder.read(frameSamples, 0, frameSamples.size) }.getOrDefault(AudioRecord.ERROR)
                if (read <= 0) {
                    consecutiveErrors++
                    if (consecutiveErrors == 1 || consecutiveErrors % 10 == 0) {
                        VoiceDiagnosticsLog.warn("Audio", "AudioRecord read error=$read (attempt $consecutiveErrors)")
                    }
                    if (consecutiveErrors >= MAX_CONSECUTIVE_READ_ERRORS) {
                        val recovered = recreateRecorder(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                        if (recovered != null) {
                            activeRecorder = recovered
                            consecutiveErrors = 0
                            VoiceDiagnosticsLog.info("Audio", "AudioRecord recovered after interruption")
                            continue
                        } else {
                            _routeStatus.value = _routeStatus.value.copy(
                                capturing = false,
                                lastError = "Mic recover nahi hua (error $read)."
                            )
                            break
                        }
                    }
                    delay(READ_ERROR_BACKOFF_MS)
                    continue
                }
                consecutiveErrors = 0

                val amp = energyGate.computeNormalizedRms(frameSamples, read)
                val isSpeech = energyGate.updateAndIsSpeech(amp)
                if (muted.get()) {
                    onMicPcmChunk(EMPTY_BYTES, frameSamples, 0, 0f, false)
                    continue
                }

                ringBuffer.write(frameSamples, read)

                // Soft post-speech barge-in echo gate so quiet user speech isn't dropped
                val sinceModelAudio = System.currentTimeMillis() - lastModelAudioEndMs.get()
                if (sinceModelAudio in 0..BARGE_IN_GATE_MS && amp < 0.045f) {
                    continue
                }

                val byteCount = read * 2
                if (pcmScratch.size != byteCount) {
                    pcmScratch = ByteArray(byteCount)
                }
                writeShortsLittleEndian(frameSamples, read, pcmScratch)
                // Copy slice only when forwarding downstream to avoid aliasing across coroutine frames
                onMicPcmChunk(pcmScratch.copyOf(byteCount), frameSamples, read, amp, isSpeech)
            }
            onPlaybackAmplitude(0f)
        }
        updateRouteSnapshot()
        return true
    }

    /**
     * Low-power microphone capture loop strictly for on-device Wake Word listening during sleep.
     * Avoids holding AudioTrack, audio mode, or audio focus.
     */
    @SuppressLint("MissingPermission")
    fun startWakeWordOnly(
        scope: CoroutineScope,
        onSamples: (samples: ShortArray, length: Int, amplitude: Float) -> Unit
    ): Boolean {
        if (running.get() && wakeOnlyMode.get()) return true
        stop()

        val recorder = createInitializedRecorder(MediaRecorder.AudioSource.VOICE_RECOGNITION) ?: run {
            VoiceDiagnosticsLog.warn("Audio", "Wake-word-only AudioRecord unavailable")
            return false
        }
        attachAudioEffects(recorder.audioSessionId)
        audioRecord = recorder
        wakeOnlyMode.set(true)
        energyGate.reset()
        running.set(true)
        runCatching { recorder.startRecording() }

        captureJob = scope.launch(Dispatchers.IO) {
            val frameSamples = ShortArray(CHUNK_SAMPLES)
            var activeRecorder = recorder
            var consecutiveErrors = 0
            while (isActive && running.get()) {
                val read = runCatching { activeRecorder.read(frameSamples, 0, frameSamples.size) }.getOrDefault(AudioRecord.ERROR)
                if (read <= 0) {
                    consecutiveErrors++
                    if (consecutiveErrors >= MAX_CONSECUTIVE_READ_ERRORS) {
                        val recovered = recreateRecorder(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                        if (recovered != null) {
                            activeRecorder = recovered
                            consecutiveErrors = 0
                            continue
                        } else {
                            break
                        }
                    }
                    delay(WAKE_READ_ERROR_BACKOFF_MS)
                    continue
                }
                consecutiveErrors = 0
                val amp = energyGate.computeNormalizedRms(frameSamples, read)
                ringBuffer.write(frameSamples, read)
                if (energyGate.updateAndIsSpeech(amp)) {
                    onSamples(frameSamples, read, amp)
                }
            }
        }
        updateRouteSnapshot()
        VoiceDiagnosticsLog.info("Audio", "Wake-word-only capture started")
        return true
    }

    fun playPcm24k(pcmBytes: ByteArray, onAmplitude: (Float) -> Unit) {
        if (!running.get() || wakeOnlyMode.get() || pcmBytes.isEmpty()) return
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
        wakeOnlyMode.set(false)
        playbackGeneration.incrementAndGet()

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

    private suspend fun recreateRecorder(source: Int): AudioRecord? {
        releaseEffects()
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        delay(250L)
        val fresh = createInitializedRecorder(source) ?: return null
        attachAudioEffects(fresh.audioSessionId)
        audioRecord = fresh
        runCatching { fresh.startRecording() }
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
                if (running.get() && !wakeOnlyMode.get()) {
                    applySmartAudioRouting()
                    updateRouteSnapshot()
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                if (running.get() && !wakeOnlyMode.get()) {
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
                val preferred = devices.firstOrNull { isBluetoothDevice(it.type) }
                    ?: devices.firstOrNull { isWiredHeadsetDevice(it.type) }
                    ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (preferred != null) {
                    audioManager.setCommunicationDevice(preferred)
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
            wakeOnlyMode.get() -> "Wake-word mic"
            hasBt -> "Bluetooth"
            hasWired -> "Wired/USB headset"
            else -> "Speakerphone"
        }
        _routeStatus.value = AudioRouteStatus(
            capturing = running.get(),
            wakeWordOnlyMode = wakeOnlyMode.get(),
            routeLabel = label,
            isBluetoothActive = hasBt,
            isHeadsetConnected = hasWired,
            aecEnabled = echoCanceler?.enabled == true,
            nsEnabled = noiseSuppressor?.enabled == true,
            agcEnabled = gainControl?.enabled == true,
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
        const val CHUNK_SAMPLES = 640 // 40 ms @ 16 kHz for lower latency
        const val BARGE_IN_GATE_MS = 160L
        private const val PLAYBACK_QUEUE_CAPACITY = 48
        private const val MAX_CONSECUTIVE_READ_ERRORS = 12
        private const val READ_ERROR_BACKOFF_MS = 60L
        private const val WAKE_READ_ERROR_BACKOFF_MS = 120L
        private val EMPTY_BYTES = ByteArray(0)
    }
}
