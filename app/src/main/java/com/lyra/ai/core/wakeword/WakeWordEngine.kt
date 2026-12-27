package com.lyra.ai.core.wakeword

/**
 * Wake word detection contract.
 * Keeps manual mic working smoothly whenever model files are absent (isReady = false).
 */
interface WakeWordEngine {
    val engineName: String
    val isReady: Boolean
    val statusMessage: String

    fun startListening()
    fun stopListening()
    fun feed(pcm16k: ShortArray, length: Int = pcm16k.size)
    fun setSensitivity(sensitivity: Float)
    fun setListener(onWakeWordDetected: (phrase: String, confidence: Float) -> Unit)
    fun setKeywords(rawPhrases: String) {}
    fun refreshStatus() {}
    fun release() {}
}
