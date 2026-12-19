/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package dev.patrickgold.florisboard.ime.voice

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

internal enum class ScopeMode {
    IDLE,
    PREPARING,
    LISTENING,
    FINISHING,
}

/** Pure dot-matrix waveform math for the Atelier Smartbar voice strip. */
internal object DotScopeMath {
    const val ROWS = 7
    const val HALF_ROWS = 3

    private const val WAVE_FREQ = 0.55f
    private const val WAVE_AMPLITUDE = 3.1f
    private const val BASE_ALPHA = 20f
    private const val EDGE_ALPHA = 235f
    private const val ALPHA_SCALE = 255f
    private const val CENTER_IDLE = 0.35f
    private const val RIPPLE_BASE = 0.72f
    private const val RIPPLE_AMP = 0.28f
    private const val EDGE_BIAS = 0.85f
    private const val EDGE_SPREAD = 1.85f
    private const val BREATH_BASE = 0.25f
    private const val BREATH_RANGE = 0.55f
    private const val BREATH_SIDE = 0.08f
    private const val SWEEP_WIDTH_FACTOR = 4f
    private const val SWEEP_ROW_FALLOFF = 0.3f

    @Suppress("LongParameterList") // Matches canonical pure dot shader signature.
    fun dotAlpha(
        col: Int,
        cols: Int,
        rowOffset: Int,
        levels: List<Float>,
        tick: Long,
        mode: ScopeMode,
        sweepPos: Float,
        breath: Float,
    ): Float = dotAlphaFloat(col, cols, rowOffset, levels, tick.toFloat(), mode, sweepPos, breath)

    @Suppress("LongParameterList") // Matches canonical pure dot shader signature.
    fun dotAlphaFloat(
        col: Int,
        cols: Int,
        rowOffset: Int,
        levels: List<Float>,
        tick: Float,
        mode: ScopeMode,
        sweepPos: Float,
        breath: Float,
    ): Float {
        val invalidCol = cols <= 0 || col !in 0 until cols
        if (invalidCol || abs(rowOffset) > HALF_ROWS) return 0f
        return when (mode) {
            ScopeMode.IDLE -> 0f
            ScopeMode.LISTENING -> listeningAlpha(col, cols, rowOffset, levels, tick)
            ScopeMode.PREPARING -> preparingAlpha(rowOffset, breath)
            ScopeMode.FINISHING -> finishingAlpha(col, cols, rowOffset, sweepPos)
        }.coerceIn(0f, 1f)
    }

    private fun listeningAlpha(col: Int, cols: Int, rowOffset: Int, levels: List<Float>, tick: Float): Float {
        val raw = levels.getOrNull(levels.size - cols + col)
        val level = if (raw != null && raw.isFinite()) raw.coerceIn(0f, 1f) else 0f
        val safeTick = if (tick.isFinite()) tick else 0f
        val ripple = RIPPLE_BASE + RIPPLE_AMP * sin((col.toFloat() + safeTick) * WAVE_FREQ)
        val span = level * WAVE_AMPLITUDE * ripple
        val lit = if (rowOffset == 0) {
            CENTER_IDLE + (1f - CENTER_IDLE) * (level * ripple).coerceIn(0f, 1f)
        } else {
            ((span - abs(rowOffset).toFloat() + EDGE_BIAS) / EDGE_SPREAD).coerceIn(0f, 1f)
        }
        return (BASE_ALPHA + EDGE_ALPHA * lit) / ALPHA_SCALE
    }

    private fun preparingAlpha(rowOffset: Int, breath: Float): Float {
        val b = if (breath.isFinite()) breath.coerceIn(0f, 1f) else 0f
        return if (rowOffset == 0) {
            BREATH_BASE + BREATH_RANGE * b
        } else {
            BREATH_SIDE * b
        }
    }

    private fun finishingAlpha(col: Int, cols: Int, rowOffset: Int, sweepPos: Float): Float {
        val pos = if (sweepPos.isFinite()) sweepPos.coerceIn(0f, 1f) else 0f
        val normCol = if (cols <= 1) 0f else col.toFloat() / (cols - 1).toFloat()
        val glow = (1f - abs(normCol - pos) * SWEEP_WIDTH_FACTOR).coerceIn(0f, 1f)
        val rowFalloff = (1f - abs(rowOffset) * SWEEP_ROW_FALLOFF).coerceIn(0f, 1f)
        return (BASE_ALPHA + EDGE_ALPHA * glow * rowFalloff) / ALPHA_SCALE
    }
}

private const val DOT_STEP_X_DP = 4.8f
private const val DOT_STEP_Y_DP = 4.2f
private const val DOT_RADIUS_DP = 1.45f
private const val RADIUS_MIN_SCALE = 0.72f
private const val RADIUS_ALPHA_BOOST = 0.38f
private const val HALF = 0.5f
private const val BREATH_MS = 1400
private const val SWEEP_MS = 1100
private const val PHASE_CYCLE_MS = 1800
private const val PHASE_TICKS = 11.423973f // 2 * PI / 0.55 for seamless wrap.
private const val TWO_PI = 2f * PI.toFloat()

private class ScopeAnimations(val breath: State<Float>, val sweep: State<Float>, val phase: State<Float>)

@Composable
private fun rememberScopeAnimations(mode: ScopeMode): ScopeAnimations {
    val staticZero = remember { mutableFloatStateOf(0f) }
    val shouldAnimate = ValueAnimator.areAnimatorsEnabled() && mode != ScopeMode.IDLE
    if (!shouldAnimate) return ScopeAnimations(staticZero, staticZero, staticZero)
    val transition = rememberInfiniteTransition(label = "voiceDotScope")
    val breath = if (mode == ScopeMode.PREPARING) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = TWO_PI,
            animationSpec = infiniteRepeatable(tween(BREATH_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "dotBreath",
        )
    } else {
        staticZero
    }
    val sweep = if (mode == ScopeMode.FINISHING) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(SWEEP_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "dotSweep",
        )
    } else {
        staticZero
    }
    val phase = if (mode == ScopeMode.LISTENING) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = PHASE_TICKS,
            animationSpec = infiniteRepeatable(tween(PHASE_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "dotPhase",
        )
    } else {
        staticZero
    }
    return ScopeAnimations(breath, sweep, phase)
}

@Composable
internal fun voiceDotScopeCanvas(
    mode: ScopeMode,
    levels: List<Float>,
    tick: Long,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    val animations = rememberScopeAnimations(mode)
    Canvas(modifier = modifier.semantics { contentDescription = "Voice waveform" }) {
        if (!ValueAnimator.areAnimatorsEnabled() || mode == ScopeMode.IDLE) return@Canvas
        val stepXPx = DOT_STEP_X_DP.dp.toPx()
        val stepYPx = DOT_STEP_Y_DP.dp.toPx()
        val radiusPx = DOT_RADIUS_DP.dp.toPx()
        val cols = floor(size.width / stepXPx).toInt().coerceAtLeast(0)
        if (cols == 0) return@Canvas
        val startX = (size.width - (cols - 1) * stepXPx) * HALF
        val centerY = size.height * HALF
        val breathValue = (sin(animations.breath.value) + 1f) * HALF
        val sweepValue = animations.sweep.value
        val effectiveTick = tick.toFloat() + animations.phase.value
        for (col in 0 until cols) {
            val x = startX + col * stepXPx
            for (rowOffset in -DotScopeMath.HALF_ROWS..DotScopeMath.HALF_ROWS) {
                val alpha = DotScopeMath.dotAlphaFloat(
                    col = col,
                    cols = cols,
                    rowOffset = rowOffset,
                    levels = levels,
                    tick = effectiveTick,
                    mode = mode,
                    sweepPos = sweepValue,
                    breath = breathValue,
                )
                if (alpha > 0f) {
                    drawCircle(
                        color = dotColor.copy(alpha = alpha),
                        radius = radiusPx * (RADIUS_MIN_SCALE + RADIUS_ALPHA_BOOST * alpha),
                        center = Offset(x, centerY + rowOffset * stepYPx),
                    )
                }
            }
        }
    }
}
