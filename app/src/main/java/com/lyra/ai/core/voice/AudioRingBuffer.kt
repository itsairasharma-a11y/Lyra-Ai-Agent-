package com.lyra.ai.core.voice

/**
 * Thread-safe 1.5-second circular PCM ring buffer at 16 kHz (24,000 samples).
 * Preserves brief pre-roll audio so the start of a user's first word isn't clipped on Live reconnect.
 */
class AudioRingBuffer(
    private val capacitySamples: Int = SAMPLE_RATE_16K * 3 / 2
) {
    private val buffer = ShortArray(capacitySamples)
    private var writePos = 0
    private var filled = 0

    @Synchronized
    fun write(samples: ShortArray, length: Int = samples.size) {
        val count = length.coerceAtMost(samples.size)
        for (i in 0 until count) {
            buffer[writePos] = samples[i]
            writePos = (writePos + 1) % capacitySamples
            if (filled < capacitySamples) filled++
        }
    }

    @Synchronized
    fun readAllOrdered(): ShortArray {
        val out = ShortArray(filled)
        val start = if (filled < capacitySamples) 0 else writePos
        for (i in 0 until filled) {
            out[i] = buffer[(start + i) % capacitySamples]
        }
        return out
    }

    @Synchronized
    fun readAllAsPcm16Bytes(): ByteArray {
        val samples = readAllOrdered()
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            bytes[i * 2] = (s and 0xFF).toByte()
            bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return bytes
    }

    @Synchronized
    fun clear() {
        writePos = 0
        filled = 0
    }

    companion object {
        const val SAMPLE_RATE_16K = 16_000
    }
}
