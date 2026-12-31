package com.lyra.ai.core.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.data.VoiceStylePreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

data class NarrationStatus(
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val sourceLabel: String = "Device TTS",
    val activeModelId: String = "",
    val lastError: String? = null
)

/**
 * Plays natural, human-like 24 kHz PCM16 speech streamed from Gemini Live API (`BidiGenerateContent`).
 * - Caches synthesized PCM clips in `cacheDir/lyra_narration/` so revisiting onboarding screens is instant.
 * - Falls back automatically to shared [LyraTtsManager] when no API key exists yet, offline, or Live errors out.
 */
class LiveNarrationPlayer(
    context: Context,
    private val liveClient: GeminiLiveClient = GeminiLiveClient(),
    private val fallbackTts: LyraTtsManager = LyraTtsManager(context.applicationContext)
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cacheDir = File(appContext.cacheDir, "lyra_narration").apply { mkdirs() }
    private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var activeJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null

    private val _status = MutableStateFlow(NarrationStatus())
    val status: StateFlow<NarrationStatus> = _status.asStateFlow()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stop()
        }
    }

    init {
        fallbackTts.ensureInitialized()
    }

    fun speak(
        text: String,
        apiKey: String,
        preferredModelId: String = GeminiLiveClient.DEFAULT_LIVE_MODEL,
        voiceName: String = "Aoede",
        style: VoiceStylePreset = VoiceStylePreset.SOFT,
        speakingSpeed: Float = 1.0f,
        affectiveVoice: Boolean = true,
        language: LyraLanguage = LyraLanguage.HINGLISH
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        stop()

        val cleanKey = apiKey.trim()
        val cacheFile = cacheFileFor(
            preferredModelId = preferredModelId,
            language = language,
            voiceName = voiceName,
            style = style,
            speakingSpeed = speakingSpeed,
            affectiveVoice = affectiveVoice,
            text = cleanText
        )

        activeJob = playerScope.launch {
            // 1. Play cached human-like Gemini Live audio immediately if available
            if (cacheFile.exists() && cacheFile.length() > MIN_CACHE_BYTES) {
                val cachedPcm = runCatching { cacheFile.readBytes() }.getOrNull()
                if (cachedPcm != null && cachedPcm.size > MIN_CACHE_BYTES && isActive) {
                    _status.value = NarrationStatus(
                        isLoading = false,
                        isPlaying = true,
                        sourceLabel = "Live Voice (cached)",
                        activeModelId = preferredModelId
                    )
                    playPcmBuffer24k(cachedPcm)
                    _status.value = _status.value.copy(isPlaying = false, isLoading = false)
                    return@launch
                }
            }

            // 2. If user has not saved a Gemini API key yet, gracefully use shared device TTS
            if (cleanKey.isEmpty()) {
                speakWithFallbackTts(
                    text = cleanText,
                    language = language,
                    style = style,
                    speakingSpeed = speakingSpeed,
                    note = null
                )
                return@launch
            }

            // 3. Stream real human-like 24 kHz PCM16 voice from Gemini Live WebSocket
            _status.value = NarrationStatus(
                isLoading = true,
                isPlaying = false,
                sourceLabel = "Connecting Live...",
                activeModelId = preferredModelId
            )

            val track = createAudioTrack24k()
            val trackReady = track?.state == AudioTrack.STATE_INITIALIZED
            val pcmCollector = ByteArrayOutputStream(64 * 1024)
            var startedPlayback = false

            val result = liveClient.streamNarration24k(
                apiKey = cleanKey,
                preferredModelId = preferredModelId,
                voiceName = voiceName,
                text = cleanText,
                stylePrompt = style.prompt,
                affectiveVoice = affectiveVoice,
                speakingSpeed = speakingSpeed,
                onAudioChunk24k = { chunk ->
                    if (!isActive || chunk.isEmpty()) return@streamNarration24k
                    pcmCollector.write(chunk)
                    if (!trackReady || track == null) return@streamNarration24k
                    if (!startedPlayback) {
                        startedPlayback = true
                        requestTransientFocus()
                        synchronized(this@LiveNarrationPlayer) {
                            activeTrack = track
                        }
                        runCatching { track.play() }
                        _status.value = _status.value.copy(
                            isLoading = false,
                            isPlaying = true,
                            sourceLabel = "Gemini Live Voice"
                        )
                    }
                    runCatching { track.write(chunk, 0, chunk.size) }
                }
            )

            if (startedPlayback && track != null) {
                runCatching { track.stop() }
                runCatching { track.release() }
                synchronized(this@LiveNarrationPlayer) {
                    if (activeTrack === track) activeTrack = null
                }
                abandonFocus()
            } else {
                runCatching { track?.release() }
            }

            result.fold(
                onSuccess = { resolvedModel ->
                    val pcmBytes = pcmCollector.toByteArray()
                    if (pcmBytes.size > MIN_CACHE_BYTES) {
                        runCatching { cacheFile.writeBytes(pcmBytes) }
                    }
                    _status.value = NarrationStatus(
                        isLoading = false,
                        isPlaying = false,
                        sourceLabel = "Live · ${shortModelBadge(resolvedModel)}",
                        activeModelId = resolvedModel,
                        lastError = null
                    )
                    VoiceDiagnosticsLog.info("LiveNarration", "Spoke via Gemini Live ($resolvedModel, ${pcmBytes.size}B)")
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    VoiceDiagnosticsLog.warn("LiveNarration", "Live narration failed (${err.message}) — falling back to TTS")
                    if (isActive && !startedPlayback) {
                        speakWithFallbackTts(
                            text = cleanText,
                            language = language,
                            style = style,
                            speakingSpeed = speakingSpeed,
                            note = err.message
                        )
                    } else {
                        _status.value = NarrationStatus(
                            isLoading = false,
                            isPlaying = false,
                            sourceLabel = "Device TTS",
                            lastError = err.message
                        )
                    }
                }
            )
        }
    }

    private suspend fun playPcmBuffer24k(pcmBytes: ByteArray) {
        val track = createAudioTrack24k() ?: return
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }
        synchronized(this) { activeTrack = track }
        requestTransientFocus()
        try {
            runCatching { track.play() }
            var offset = 0
            val step = 4096
            while (offset < pcmBytes.size && kotlinx.coroutines.currentCoroutineContext().isActive) {
                val len = minOf(step, pcmBytes.size - offset)
                val written = runCatching { track.write(pcmBytes, offset, len) }.getOrDefault(-1)
                if (written <= 0) break
                offset += written
            }
            runCatching { track.stop() }
        } finally {
            synchronized(this) {
                if (activeTrack === track) activeTrack = null
            }
            runCatching { track.release() }
            abandonFocus()
        }
    }

    private suspend fun speakWithFallbackTts(
        text: String,
        language: LyraLanguage,
        style: VoiceStylePreset,
        speakingSpeed: Float,
        note: String?
    ) = withContext(Dispatchers.Main) {
        val ok = fallbackTts.speak(
            text = text,
            language = language,
            style = style,
            speakingSpeed = speakingSpeed,
            flush = true
        )
        _status.value = NarrationStatus(
            isLoading = false,
            isPlaying = false,
            sourceLabel = "Device TTS",
            lastError = if (ok) note else (note ?: fallbackTts.status.value.lastError ?: "Device TTS ready nahi hai.")
        )
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        synchronized(this) {
            activeTrack?.let { tr ->
                runCatching { tr.pause() }
                runCatching { tr.flush() }
                runCatching { tr.stop() }
                runCatching { tr.release() }
            }
            activeTrack = null
        }
        fallbackTts.stop()
        abandonFocus()
        _status.value = _status.value.copy(isLoading = false, isPlaying = false)
    }

    fun shutdown() {
        stop()
        fallbackTts.shutdown()
        playerScope.cancel()
    }

    private fun createAudioTrack24k(): AudioTrack? = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }.getOrNull()

    private fun cacheFileFor(
        preferredModelId: String,
        language: LyraLanguage,
        voiceName: String,
        style: VoiceStylePreset,
        speakingSpeed: Float,
        affectiveVoice: Boolean,
        text: String
    ): File {
        val key = buildCacheKey(
            preferredModelId = preferredModelId,
            language = language,
            voiceName = voiceName,
            style = style,
            speakingSpeed = speakingSpeed,
            affectiveVoice = affectiveVoice,
            text = text
        )
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(cacheDir, "$digest.pcm")
    }

    private fun requestTransientFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        }
    }

    private fun abandonFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(focusListener)
            }
        }
    }

    private fun shortModelBadge(modelId: String): String = when {
        modelId.contains("4-live") -> "4 Live"
        modelId.contains("live-1") -> "Live 1"
        modelId.contains("3.8") -> "3.8"
        modelId.contains("3.5") -> "3.5"
        modelId.contains("3.1") -> "3.1"
        modelId.contains("2.5") -> "2.5"
        else -> modelId.removePrefix("gemini-").take(8)
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 24_000
        private const val MIN_CACHE_BYTES = 2_000

        internal fun buildCacheKey(
            preferredModelId: String,
            language: LyraLanguage,
            voiceName: String,
            style: VoiceStylePreset,
            speakingSpeed: Float,
            affectiveVoice: Boolean,
            text: String
        ): String {
            val speedBucket = ((speakingSpeed * 10f).toInt() / 10f).toString()
            return "v2|${preferredModelId.trim().lowercase()}|${language.name}|${voiceName.lowercase()}|${style.name}|$speedBucket|$affectiveVoice|$text"
        }
    }
}
