package com.lyra.ai.core.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.data.VoiceStylePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class TtsStatus(
    val ready: Boolean = false,
    val speaking: Boolean = false,
    val hindiVoiceAvailable: Boolean = false,
    val activeLocaleLabel: String = "",
    val lastError: String? = null
)

/**
 * Shared Text-to-Speech manager with:
 * - AudioFocus integration (ducking / transient focus)
 * - Sentence-chunked streaming speech queue
 * - Verified Hindi/English/Hinglish voice selection via `tts.voices`
 * - Speaking speed + VoiceStylePreset pitch/rate tuning
 * - Missing voice-pack detection with ACTION_INSTALL_TTS_DATA helper
 */
class LyraTtsManager(
    context: Context
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val initialized = AtomicBoolean(false)
    private var engine: TextToSpeech? = null
    private var focusRequest: AudioFocusRequest? = null

    private val _status = MutableStateFlow(TtsStatus())
    val status: StateFlow<TtsStatus> = _status.asStateFlow()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stop()
        }
    }

    fun ensureInitialized() {
        if (engine != null || initialized.getAndSet(true)) return
        runCatching {
            engine = TextToSpeech(appContext) { initStatus ->
                if (initStatus == TextToSpeech.SUCCESS) {
                    val tts = engine ?: return@TextToSpeech
                    attachProgressListener(tts)
                    val hindiOk = hasInstalledLocale(tts, Locale("hi", "IN"))
                    val defaultLocale = if (hindiOk) Locale("hi", "IN") else Locale("en", "IN")
                    applyBestLocale(tts, defaultLocale)
                    _status.value = TtsStatus(
                        ready = true,
                        speaking = false,
                        hindiVoiceAvailable = hindiOk,
                        activeLocaleLabel = defaultLocale.toLanguageTag(),
                        lastError = null
                    )
                    VoiceDiagnosticsLog.info("TTS", "Ready (locale=${defaultLocale.toLanguageTag()}, hiInstalled=$hindiOk)")
                } else {
                    _status.value = TtsStatus(
                        ready = false,
                        lastError = "Phone ka TTS engine initialize nahi hua."
                    )
                    VoiceDiagnosticsLog.error("TTS", "Init failed (status=$initStatus)")
                }
            }
        }.onFailure { err ->
            initialized.set(false)
            _status.value = TtsStatus(
                ready = false,
                lastError = err.message ?: "TTS engine unavailable."
            )
            VoiceDiagnosticsLog.error("TTS", "Exception during init: ${err.message}")
        }
    }

    fun speak(
        text: String,
        language: LyraLanguage = LyraLanguage.HINGLISH,
        style: VoiceStylePreset = VoiceStylePreset.SOFT,
        speakingSpeed: Float = 1.0f,
        flush: Boolean = true
    ): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        ensureInitialized()
        val tts = engine
        if (tts == null || !_status.value.ready) {
            _status.value = _status.value.copy(lastError = "TTS abhi ready nahi hai.")
            return false
        }

        val targetLocale = selectLocale(tts, language)
        applyBestLocale(tts, targetLocale)

        val basePitch = when (style) {
            VoiceStylePreset.CUTE -> 1.15f
            VoiceStylePreset.SOFT -> 0.96f
            VoiceStylePreset.SMART -> 1.02f
        }
        val baseRate = when (style) {
            VoiceStylePreset.CUTE -> 1.05f
            VoiceStylePreset.SOFT -> 0.93f
            VoiceStylePreset.SMART -> 1.04f
        }
        val clampedSpeed = speakingSpeed.coerceIn(0.7f, 1.4f)
        tts.setPitch(basePitch)
        tts.setSpeechRate((baseRate * clampedSpeed).coerceIn(0.6f, 1.75f))

        requestTransientFocus()
        val chunks = splitIntoSentences(clean)
        var ok = true
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (flush && idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val res = tts.speak(chunk, mode, null, "lyra_tts_${UUID.randomUUID()}")
            if (res == TextToSpeech.ERROR) ok = false
        }

        val hiMissingNote = if (language == LyraLanguage.HINDI && !_status.value.hindiVoiceAvailable) {
            "Hindi voice pack installed nahi hai — system TTS data install karo."
        } else null

        _status.value = _status.value.copy(
            speaking = ok,
            activeLocaleLabel = targetLocale.toLanguageTag(),
            lastError = if (!ok) "TTS speak fail hua." else hiMissingNote
        )
        return ok
    }

    fun stop() {
        runCatching { engine?.stop() }
        abandonFocus()
        _status.value = _status.value.copy(speaking = false)
    }

    fun shutdown() {
        runCatching {
            engine?.stop()
            engine?.shutdown()
        }
        engine = null
        initialized.set(false)
        abandonFocus()
        _status.value = TtsStatus()
    }

    fun buildInstallTtsDataIntent(): Intent =
        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun selectLocale(tts: TextToSpeech, language: LyraLanguage): Locale {
        return when (language) {
            LyraLanguage.ENGLISH -> if (hasInstalledLocale(tts, Locale("en", "IN"))) Locale("en", "IN") else Locale.US
            LyraLanguage.HINDI -> if (hasInstalledLocale(tts, Locale("hi", "IN"))) Locale("hi", "IN") else Locale("en", "IN")
            LyraLanguage.HINGLISH -> {
                // Hinglish reads more smoothly on en-IN when available; falls back to hi-IN / en-US.
                when {
                    hasInstalledLocale(tts, Locale("en", "IN")) -> Locale("en", "IN")
                    hasInstalledLocale(tts, Locale("hi", "IN")) -> Locale("hi", "IN")
                    else -> Locale.US
                }
            }
        }
    }

    private fun applyBestLocale(tts: TextToSpeech, preferred: Locale) {
        var res = runCatching { tts.setLanguage(preferred) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            res = runCatching { tts.setLanguage(Locale.US) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        }
        runCatching {
            val matchingVoice = tts.voices
                ?.filter { !it.isNetworkConnectionRequired && it.locale.language == preferred.language }
                ?.minByOrNull { if (it.locale.country == preferred.country) 0 else 1 }
            if (matchingVoice != null) {
                tts.voice = matchingVoice
            }
        }
    }

    private fun hasInstalledLocale(tts: TextToSpeech, locale: Locale): Boolean {
        val avail = runCatching { tts.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (avail >= TextToSpeech.LANG_AVAILABLE) return true
        return runCatching {
            tts.voices?.any {
                it.locale.language.equals(locale.language, ignoreCase = true) &&
                    (it.locale.country.equals(locale.country, ignoreCase = true) || locale.country.isBlank())
            } == true
        }.getOrDefault(false)
    }

    private fun attachProgressListener(tts: TextToSpeech) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _status.value = _status.value.copy(speaking = true)
            }

            override fun onDone(utteranceId: String?) {
                _status.value = _status.value.copy(speaking = false)
                abandonFocus()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _status.value = _status.value.copy(speaking = false, lastError = "TTS playback error.")
                abandonFocus()
            }
        })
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

    companion object {
        internal fun splitIntoSentences(text: String, maxChunkChars: Int = 220): List<String> {
            val rawParts = text.split(Regex("""(?<=[.!?।])\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
            if (rawParts.isEmpty()) return listOf(text.trim())
            val out = mutableListOf<String>()
            val current = StringBuilder()
            for (part in rawParts) {
                if (current.isNotEmpty() && current.length + part.length + 1 > maxChunkChars) {
                    out.add(current.toString().trim())
                    current.setLength(0)
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(part)
            }
            if (current.isNotEmpty()) out.add(current.toString().trim())
            return out
        }
    }
}
