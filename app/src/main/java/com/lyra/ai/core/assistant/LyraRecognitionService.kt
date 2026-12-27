package com.lyra.ai.core.assistant

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import com.lyra.ai.core.voice.VoiceDiagnosticsLog

/**
 * Functional RecognitionService companion for Default Digital Assistant (ROLE_ASSISTANT).
 * Safely delegates to the device's system SpeechRecognizer (guarded against self-recursion)
 * instead of immediately failing with ERROR_CLIENT.
 */
class LyraRecognitionService : RecognitionService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        val cb = listener ?: return
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                VoiceDiagnosticsLog.warn("STT", "System SpeechRecognizer unavailable")
                runCatching { cb.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) }
                return@post
            }
            cleanupRecognizer()
            val intent = recognizerIntent ?: Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            // Avoid recursively binding back to ourselves if system picks default recognition service
            if (intent.`package` == packageName) {
                intent.`package` = null
            }

            runCatching {
                val sr = SpeechRecognizer.createSpeechRecognizer(this)
                recognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        runCatching { cb.readyForSpeech(params ?: Bundle()) }
                    }

                    override fun onBeginningOfSpeech() {
                        runCatching { cb.beginningOfSpeech() }
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        runCatching { cb.rmsChanged(rmsdB) }
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {
                        if (buffer != null) runCatching { cb.bufferReceived(buffer) }
                    }

                    override fun onEndOfSpeech() {
                        runCatching { cb.endOfSpeech() }
                    }

                    override fun onError(error: Int) {
                        VoiceDiagnosticsLog.warn("STT", "Recognition error code=$error")
                        runCatching { cb.error(error) }
                        cleanupRecognizer()
                    }

                    override fun onResults(results: Bundle?) {
                        runCatching { cb.results(results ?: Bundle()) }
                        cleanupRecognizer()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        runCatching { cb.partialResults(partialResults ?: Bundle()) }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
                sr.startListening(intent)
            }.onFailure { err ->
                VoiceDiagnosticsLog.error("STT", "Delegate failed: ${err.message}")
                runCatching { cb.error(SpeechRecognizer.ERROR_CLIENT) }
                cleanupRecognizer()
            }
        }
    }

    override fun onCancel(listener: Callback?) {
        mainHandler.post {
            runCatching { recognizer?.cancel() }
            cleanupRecognizer()
            runCatching { listener?.endOfSpeech() }
        }
    }

    override fun onStopListening(listener: Callback?) {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            runCatching { listener?.endOfSpeech() }
        }
    }

    override fun onDestroy() {
        mainHandler.post { cleanupRecognizer() }
        super.onDestroy()
    }

    private fun cleanupRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
