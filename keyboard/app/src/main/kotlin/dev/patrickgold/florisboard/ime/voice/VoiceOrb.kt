package dev.patrickgold.florisboard.ime.voice

import android.animation.ValueAnimator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val FULL_PERCENT = 100f
private const val FULL_CIRCLE_DEGREES = 360f
private const val START_ANGLE_TOP = -90f
private const val SPINNER_SWEEP_DEGREES = 90f
private const val LEVEL_ANIM_MS = 100
private const val BREATH_ANIM_MS = 1400
private const val SPIN_ANIM_MS = 950
private const val PRESS_SCALE = 0.92f
private const val PRESS_DAMPING = 0.5f
private const val PRESS_STIFFNESS = 650f
private const val HALO_BASE_SCALE = 1.18f
private const val HALO_LEVEL_SCALE = 0.28f
private const val HALO_BREATH_SCALE = 0.05f
private const val HALO_BASE_ALPHA = 0.14f
private const val HALO_LEVEL_ALPHA = 0.08f
private const val ORB_PULSE_SCALE = 0.04f
private const val RING_BASE_ALPHA = 0.30f
private const val RING_BREATH_ALPHA = 0.25f
private const val RING_GAP_DP = 4f
private const val RING_BREATH_DP = 4f
private const val RING_STROKE_DP = 2f
private const val ARC_GAP_DP = 5f
private const val ARC_STROKE_DP = 3f
private const val FULL_ROTATION = 2.0 * PI
private const val TOP_OFFSET_RAD = -PI / 2.0

private data class OrbMetrics(
    val boxSize: Dp,
    val orbRadius: Dp,
    val radialGap: Dp,
    val minBarLen: Dp,
    val maxBarAdd: Dp,
    val strokeWidth: Dp,
    val stopIconSize: Dp,
    val micIconSize: Dp,
)

private class OrbMotion(
    val animatorsEnabled: Boolean,
    val level: State<Float>,
    val breath: State<Float>,
    val spin: State<Float>,
)

private val NormalOrb = OrbMetrics(
    boxSize = 108.dp,
    orbRadius = 30.dp,
    radialGap = 4.dp,
    minBarLen = 2.dp,
    maxBarAdd = 14.dp,
    strokeWidth = 2.5.dp,
    stopIconSize = 26.dp,
    micIconSize = 30.dp,
)

private val CompactOrb = OrbMetrics(
    boxSize = 88.dp,
    orbRadius = 24.dp,
    radialGap = 3.dp,
    minBarLen = 2.dp,
    maxBarAdd = 10.dp,
    strokeWidth = 2.dp,
    stopIconSize = 22.dp,
    micIconSize = 26.dp,
)

@Composable
internal fun imeHeightState(orientation: Int): MutableIntState = remember(orientation) { mutableIntStateOf(0) }

@Composable
private fun rememberOrbFrame(feedback: VoiceFeedback, stateLevel: Float): OrbMotion {
    val animatorsEnabled = ValueAnimator.areAnimatorsEnabled()
    val listening = feedback == VoiceFeedback.LISTENING
    val needsLoop = animatorsEnabled &&
        (listening || feedback == VoiceFeedback.PREPARING || feedback == VoiceFeedback.PROCESSING)
    val level = animateFloatAsState(
        targetValue = if (listening) stateLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(LEVEL_ANIM_MS, easing = LinearEasing),
        label = "voiceOrbLevel",
    )
    val breath: State<Float>
    val spin: State<Float>
    if (needsLoop) {
        val infinite = rememberInfiniteTransition(label = "voiceOrbMotion")
        breath = infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BREATH_ANIM_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "voiceOrbBreath",
        )
        spin = infinite.animateFloat(
            initialValue = 0f,
            targetValue = FULL_CIRCLE_DEGREES,
            animationSpec = infiniteRepeatable(tween(SPIN_ANIM_MS, easing = LinearEasing)),
            label = "voiceOrbSpin",
        )
    } else {
        breath = remember { mutableFloatStateOf(0f) }
        spin = remember { mutableFloatStateOf(0f) }
    }
    return OrbMotion(animatorsEnabled, level, breath, spin)
}

@Composable
internal fun voiceMicOrb(
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val metrics = if (compact) CompactOrb else NormalOrb
    val listening = feedback == VoiceFeedback.LISTENING
    val motion = rememberOrbFrame(feedback, state.level)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed && feedback.canAct) PRESS_SCALE else 1f,
        animationSpec = spring(dampingRatio = PRESS_DAMPING, stiffness = PRESS_STIFFNESS),
        label = "voiceOrbPress",
    )
    val tapModifier = if (feedback.canAct) {
        Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .size(metrics.boxSize)
            .graphicsLayer {
                scaleX = scaleState.value
                scaleY = scaleState.value
            }
            .semantics {
                contentDescription = feedback.primaryAction
                role = Role.Button
            }
            .then(tapModifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawVoiceOrbScene(metrics, state, feedback, colors, motion)
        }
        Icon(
            imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(if (listening) metrics.stopIconSize else metrics.micIconSize),
        )
    }
}

private fun DrawScope.drawVoiceOrbScene(
    metrics: OrbMetrics,
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
    motion: OrbMotion,
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val orbR = metrics.orbRadius.toPx()
    val listening = feedback == VoiceFeedback.LISTENING
    val level = motion.level.value
    val breath = motion.breath.value
    val spin = motion.spin.value

    if (listening && motion.animatorsEnabled) {
        val haloR = orbR * (HALO_BASE_SCALE + HALO_LEVEL_SCALE * level + HALO_BREATH_SCALE * breath)
        drawCircle(colors.accent.copy(alpha = HALO_BASE_ALPHA + HALO_LEVEL_ALPHA * level), haloR, center)
        if (state.levels.isNotEmpty()) {
            drawRadialBars(center, orbR, metrics, state.levels, colors.accent)
        } else {
            val ringR = orbR + (RING_GAP_DP + RING_BREATH_DP * breath).dp.toPx()
            val alpha = RING_BASE_ALPHA + RING_BREATH_ALPHA * breath
            drawCircle(colors.accent.copy(alpha = alpha), ringR, center, style = Stroke(RING_STROKE_DP.dp.toPx()))
        }
    } else if (feedback == VoiceFeedback.PREPARING && motion.animatorsEnabled) {
        val ringR = orbR + (RING_GAP_DP + RING_BREATH_DP * breath).dp.toPx()
        val alpha = RING_BASE_ALPHA + RING_BREATH_ALPHA * breath
        drawCircle(colors.accent.copy(alpha = alpha), ringR, center, style = Stroke(RING_STROKE_DP.dp.toPx()))
    } else if (feedback == VoiceFeedback.DOWNLOAD) {
        val ringR = orbR + ARC_GAP_DP.dp.toPx()
        val topLeft = Offset(center.x - ringR, center.y - ringR)
        val arcSize = Size(ringR * 2f, ringR * 2f)
        val stroke = Stroke(width = ARC_STROKE_DP.dp.toPx(), cap = StrokeCap.Round)
        val sweep = FULL_CIRCLE_DEGREES * (state.downloadPct.coerceIn(0, FULL_PERCENT.toInt()) / FULL_PERCENT)
        drawCircle(colors.line, ringR, center, style = stroke)
        drawArc(colors.accent, START_ANGLE_TOP, sweep, false, topLeft, arcSize, style = stroke)
    } else if (feedback == VoiceFeedback.PROCESSING && motion.animatorsEnabled) {
        val ringR = orbR + ARC_GAP_DP.dp.toPx()
        val topLeft = Offset(center.x - ringR, center.y - ringR)
        val arcSize = Size(ringR * 2f, ringR * 2f)
        val stroke = Stroke(width = ARC_STROKE_DP.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(colors.line, ringR, center, style = stroke)
        drawArc(colors.accent, spin, SPINNER_SWEEP_DEGREES, false, topLeft, arcSize, style = stroke)
    }

    val coreR = orbR * if (listening && motion.animatorsEnabled) 1f + ORB_PULSE_SCALE * level else 1f
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(colors.accent, colors.accentStrong),
            start = Offset(center.x - orbR, center.y - orbR),
            end = Offset(center.x + orbR, center.y + orbR),
        ),
        radius = coreR,
        center = center,
    )
}

private fun DrawScope.drawRadialBars(
    center: Offset,
    orbR: Float,
    metrics: OrbMetrics,
    levels: List<Float>,
    color: Color,
) {
    val count = VoiceWaveform.RADIAL_BAR_COUNT
    val r0 = orbR + metrics.radialGap.toPx()
    val minLen = metrics.minBarLen.toPx()
    val maxAdd = metrics.maxBarAdd.toPx()
    val strokePx = metrics.strokeWidth.toPx()
    for (i in 0 until count) {
        val value = VoiceWaveform.radialLevel(levels, i, count)
        val angle = TOP_OFFSET_RAD + FULL_ROTATION * i / count
        val r1 = r0 + minLen + value * maxAdd
        val dx = cos(angle).toFloat()
        val dy = sin(angle).toFloat()
        drawLine(
            color = color,
            start = Offset(center.x + r0 * dx, center.y + r0 * dy),
            end = Offset(center.x + r1 * dx, center.y + r1 * dy),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
    }
}
