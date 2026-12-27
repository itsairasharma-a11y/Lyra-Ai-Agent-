package com.lyra.ai.core.assistant

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Minimal RecognitionService companion declared in voice_interaction_service.xml
 * so strict OEM Android ROMs allow selecting LYRA as the Default Digital Assistant.
 */
class LyraRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) {
        listener?.endOfSpeech()
    }

    override fun onStopListening(listener: Callback?) {
        listener?.endOfSpeech()
    }
}
