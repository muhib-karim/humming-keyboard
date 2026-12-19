/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

/** Accelerating repeat cadence for held word-delete: 500ms -> 400ms -> 320ms -> ... -> 90ms floor. */
object HeldDeleteWords {
    const val INITIAL_INTERVAL_MS = 500L
    const val MIN_INTERVAL_MS = 90L
    private const val DECAY = 0.8

    fun delayForRepeat(repeatIndex: Int): Long {
        if (repeatIndex <= 0) return INITIAL_INTERVAL_MS
        var interval = INITIAL_INTERVAL_MS.toDouble()
        var i = 0
        while (i < repeatIndex && interval > MIN_INTERVAL_MS) {
            interval *= DECAY
            i++
        }
        return interval.toLong().coerceAtLeast(MIN_INTERVAL_MS)
    }
}
