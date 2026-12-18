package dev.patrickgold.florisboard.ime.voice

import kotlin.math.sqrt

/** Accumulates PCM until there is enough audio to update the mic level. */
internal class VoiceLevelMeter {
    private var total = 0.0
    private var count = 0

    fun reset() {
        total = 0.0
        count = 0
    }

    fun accept(samples: ShortArray, size: Int): Float? {
        var sum = 0.0
        for (i in 0 until size) {
            val value = samples[i] / PCM_SCALE
            sum += value * value
        }
        total += sum
        count += size
        if (count < UPDATE_SAMPLES) return null
        val rms = sqrt(total / count)
        reset()
        return sqrt(rms * LEVEL_GAIN).coerceIn(0.0, 1.0).toFloat()
    }

    private companion object {
        const val PCM_SCALE = 32768.0
        const val UPDATE_SAMPLES = 1600
        const val LEVEL_GAIN = 12.0
    }
}
