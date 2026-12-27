package com.lyra.ai.core.wakeword

import kotlin.math.sqrt

/**
 * Simple RMS energy gate to skip quiet background frames before wake word inference
 * and compute live audio amplitude (0f..1f) for orb/glow pulsing.
 */
class EnergyGate(
    private var rmsThreshold: Float = 0.015f
) {
    fun setThreshold(threshold: Float) {
        rmsThreshold = threshold.coerceIn(0.005f, 0.25f)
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

    fun isSpeechActive(pcm: ShortArray, length: Int = pcm.size): Boolean =
        computeNormalizedRms(pcm, length) >= rmsThreshold
}
