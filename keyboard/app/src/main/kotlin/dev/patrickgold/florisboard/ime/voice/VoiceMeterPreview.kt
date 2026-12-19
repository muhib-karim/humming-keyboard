package dev.patrickgold.florisboard.ime.voice

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sin

/** Synthetic debug/screenshot state only; never represents captured audio. */
internal object VoiceMeterPreview {
    private const val FLOOR = 0.25f
    private const val RANGE = 0.6f
    private const val PHASE = 0.55f
    private const val DRIFT = 37
    private const val PATTERN = 11
    private const val STEPS = 10f
    private const val BLEND = 0.5f
    private const val SAMPLE_LEVEL = 0.62f
    private const val ELAPSED_MS = 14_000L

    fun state(text: String, clean: Boolean, history: Int): VoiceState {
        val levels = List(history) { i ->
            val wave = abs(sin(i * PHASE))
            val weight = BLEND + BLEND * ((i * DRIFT) % PATTERN) / STEPS
            (FLOOR + RANGE * wave * weight).coerceIn(0f, 1f)
        }
        return VoiceState(
            open = true,
            phase = VoiceState.Phase.LISTENING,
            transcript = text,
            level = SAMPLE_LEVEL,
            routeLabel = "Test mode",
            levels = levels,
            startedAt = SystemClock.elapsedRealtime() - ELAPSED_MS,
            clean = clean,
            levelTick = levels.size.toLong(),
        )
    }
}
