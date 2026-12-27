package com.lyra.ai.core.wakeword

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Adaptive RMS Voice Activity Detection gate:
 * - Tracks rolling ambient noise floor during quiet frames.
 * - Uses a dynamic threshold above the noise floor (clamped safely).
 * - Applies a configurable hangover window so brief pauses inside a sentence stay active.
 */
class EnergyGate(
    private var rmsThreshold: Float = 0.015f,
    private val hangoverMs: Long = 360L
) {
    private var noiseFloor: Float = 0.008f
    private var lastSpeechActiveMs: Long = 0L

    fun setThreshold(threshold: Float) {
        rmsThreshold = threshold.coerceIn(0.005f, 0.25f)
    }

    fun currentNoiseFloor(): Float = noiseFloor

    fun effectiveThreshold(): Float = max(rmsThreshold, noiseFloor * 2.6f).coerceIn(0.008f, 0.30f)

    fun reset() {
        noiseFloor = 0.008f
        lastSpeechActiveMs = 0L
    }

    fun computeNormalizedRms(pcm: ShortArray, length: Int = pcm.size): Float {
        if (length <= 0) return 0f
        var sumSq = 0.0
        val count = length.coerceAtMost(pcm.size)
        for (i in 0 until count) {
            val norm = pcm[i] / 32768.0
            sumSq += norm * norm
        }
        return sqrt(sumSq / count).toFloat().coerceIn(0f, 1f)
    }

    fun updateAndIsSpeech(
        rms: Float,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val threshold = effectiveThreshold()
        val above = rms >= threshold
        if (above) {
            lastSpeechActiveMs = nowMs
            // Slow upward drift prevents a loud environment from locking permanently.
            noiseFloor = (noiseFloor * 0.995f + rms * 0.005f).coerceIn(0.003f, 0.08f)
            return true
        }
        // Adapt noise floor quickly downward and moderately upward on quiet frames.
        val alpha = if (rms < noiseFloor) 0.15f else 0.04f
        noiseFloor = (noiseFloor * (1f - alpha) + rms * alpha).coerceIn(0.003f, 0.08f)
        return (nowMs - lastSpeechActiveMs) in 0..hangoverMs
    }

    fun isSpeechActive(pcm: ShortArray, length: Int = pcm.size): Boolean =
        updateAndIsSpeech(computeNormalizedRms(pcm, length))
}
