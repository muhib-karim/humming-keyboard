package com.humming.keyboard

/** Configurable key repeat and double-tap timings (KeyTimingTest). */
object KeyTiming {
    const val DEFAULT_REPEAT_MS = 50
    const val MIN_REPEAT_MS = 20
    const val MAX_REPEAT_MS = 200
    const val DEFAULT_DOUBLE_TAP_MS = 300
    const val MIN_DOUBLE_TAP_MS = 150
    const val MAX_DOUBLE_TAP_MS = 800
    fun repeatDelay(settingMs: Int, factor: Float = 1f): Long =
        (settingMs.coerceIn(MIN_REPEAT_MS, MAX_REPEAT_MS) * factor).toLong()
    fun isDoubleTap(elapsedMs: Long, settingMs: Int): Boolean =
        elapsedMs >= 0 && elapsedMs < settingMs.coerceIn(MIN_DOUBLE_TAP_MS, MAX_DOUBLE_TAP_MS)
}
