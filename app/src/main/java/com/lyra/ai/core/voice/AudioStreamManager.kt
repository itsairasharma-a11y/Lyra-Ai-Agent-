package com.lyra.ai.core.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import com.lyra.ai.core.wakeword.AudioRingBuffer
import com.lyra.ai.core.wakeword.EnergyGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Full-duplex audio pipeline for LYRA Live Voice:
 * - 16 kHz PCM mic capture with VOICE_COMMUNICATION & hardware AcousticEchoCanceler
 * - 24 kHz PCM playback with USAGE_VOICE_COMMUNICATION on a non-blocking queue
 * - Loudspeaker routing with MODE_IN_COMMUNICATION (restores MODE_NORMAL on stop)
 * - 300 ms post-speech barge-in gate
 * - Instant flushPlayback() and setMuted()
 */
class AudioStreamManager(
    private val context: Context,
    private val ringBuffer: AudioRingBuffer = AudioRingBuffer(),
    private val energyGate: EnergyGate = EnergyGate()
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var captureJob: Job? = null
    private var playbackJob: Job? = null
    private var playbackChannel: Channel<Pair<ByteArray, (Float) -> Unit>>? = null

    private val muted = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val lastModelAudioEndMs = AtomicLong(0L)
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private val focusLostMuted = AtomicBoolean(false)

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (!muted.get()) {
                    focusLostMuted.set(true)
                    muted.set(true)
                }
                flushPlayback()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (focusLostMuted.getAndSet(false)) {
                    muted.set(false)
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
        onMicPcmChunk: (pcmBytes: ByteArray, samples: ShortArray, length: Int, amplitude: Float) -> Unit,
        onPlaybackAmplitude: (Float) -> Unit
    ): Boolean {
        if (running.get()) return true

        val recMinBuf = AudioRecord.getMinBufferSize(
            MIC_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(MIC_SAMPLE_RATE / 5) // >= 200ms buffer

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MIC_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                recMinBuf
            )
        }.getOrNull() ?: return false

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        // Enable hardware Acoustic Echo Cancellation when supported
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
        }

        val playMinBuf = AudioTrack.getMinBufferSize(
            PLAY_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(PLAY_SAMPLE_RATE / 5)

        val track = AudioTrack.Builder()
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

        // Request audio focus so calls or other media apps interrupt LYRA cleanly
        requestAudioFocus()

        // Configure loudspeaker routing in communication mode
        previousAudioMode = audioManager.mode
        @Suppress("DEPRECATION")
        previousSpeakerState = audioManager.isSpeakerphoneOn
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        routeToSpeakerphone(true)

        audioRecord = recorder
        audioTrack = track
        running.set(true)

        recorder.startRecording()
        track.play()

        val channel = Channel<Pair<ByteArray, (Float) -> Unit>>(capacity = Channel.UNLIMITED)
        playbackChannel = channel
        playbackJob = scope.launch(Dispatchers.IO) {
            for ((pcmBytes, ampCb) in channel) {
                if (!running.get() || pcmBytes.isEmpty()) continue
                val currentTrack = audioTrack ?: continue
                lastModelAudioEndMs.set(System.currentTimeMillis())
                val amp = computePcmByteAmplitude(pcmBytes)
                ampCb(amp)
                runCatching {
                    if (currentTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        currentTrack.play()
                    }
                    currentTrack.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_BLOCKING)
                }
                lastModelAudioEndMs.set(System.currentTimeMillis())
            }
        }

        captureJob = scope.launch(Dispatchers.IO) {
            val frameSamples = ShortArray(CHUNK_SAMPLES)
            while (isActive && running.get()) {
                val read = recorder.read(frameSamples, 0, frameSamples.size)
                if (read <= 0) continue

                val amp = energyGate.computeNormalizedRms(frameSamples, read)
                if (muted.get()) {
                    onMicPcmChunk(ByteArray(0), frameSamples, 0, 0f)
                    continue
                }

                // Always keep 2-second circular pre-roll buffer updated for wake word replay
                ringBuffer.write(frameSamples, read)

                // 300 ms post-speech barge-in gate: ignore echo tail immediately after model audio ends
                val sinceModelAudio = System.currentTimeMillis() - lastModelAudioEndMs.get()
                if (sinceModelAudio in 0..BARGE_IN_GATE_MS && amp < 0.08f) {
                    continue
                }

                val pcmBytes = shortsToLittleEndianBytes(frameSamples, read)
                onMicPcmChunk(pcmBytes, frameSamples, read, amp)
            }
            onPlaybackAmplitude(0f)
        }
        return true
    }

    fun playPcm24k(pcmBytes: ByteArray, onAmplitude: (Float) -> Unit) {
        if (!running.get() || pcmBytes.isEmpty()) return
        playbackChannel?.trySend(pcmBytes to onAmplitude)
    }

    fun flushPlayback() {
        val ch = playbackChannel
        if (ch != null) {
            while (ch.tryReceive().isSuccess) {
                // Drain queued audio chunks immediately on barge-in
            }
        }
        val track = audioTrack ?: return
        runCatching {
            track.pause()
            track.flush()
            track.play()
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        captureJob?.cancel()
        captureJob = null
        playbackChannel?.close()
        playbackChannel = null
        playbackJob?.cancel()
        playbackJob = null

        runCatching { echoCanceler?.release() }
        echoCanceler = null

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null

        // Restore audio mode and abandon audio focus cleanly
        routeToSpeakerphone(previousSpeakerState)
        audioManager.mode = AudioManager.MODE_NORMAL
        abandonAudioFocus()
        focusLostMuted.set(false)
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

    private fun routeToSpeakerphone(enable: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                if (enable) {
                    val speaker = audioManager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) audioManager.setCommunicationDevice(speaker)
                } else {
                    audioManager.clearCommunicationDevice()
                }
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = enable
        }
    }

    private fun shortsToLittleEndianBytes(samples: ShortArray, length: Int): ByteArray {
        val bb = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until length) bb.putShort(samples[i])
        return bb.array()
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
        const val CHUNK_SAMPLES = 1600 // 100 ms @ 16 kHz
        const val BARGE_IN_GATE_MS = 300L
    }
}
