@file:Suppress("FunctionNaming", "ktlint:standard:function-naming") // Compose UI functions use PascalCase.

package dev.patrickgold.florisboard.ime.voice

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

private const val FULL_PERCENT = 100
private const val SECONDS_PER_MINUTE = 60L
private const val BAR_MIDPOINT = 0.5f

// The shared Humming visual language is local to dictation, not the user's keyboard theme.
private data class VoicePanelPalette(
    val canvas: Color,
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val rose: Color,
)

@Suppress("MagicNumber") // Design token literals.
private val LightVoicePanel = VoicePanelPalette(
    canvas = Color(0xFFF6F3EE),
    surface = Color(0xFFFFFCF8),
    ink = Color(0xFF191719),
    muted = Color(0xFF61585A),
    line = Color(0xFFDDD5CE),
    rose = Color(0xFF963D56),
)

@Suppress("MagicNumber") // Design token literals.
private val DarkVoicePanel = VoicePanelPalette(
    canvas = Color(0xFF171519),
    surface = Color(0xFF211F23),
    ink = Color(0xFFF5F0E9),
    muted = Color(0xFFBDB2AE),
    line = Color(0xFF3B343A),
    rose = Color(0xFFE8A3B3),
)

/** Fits the existing IME height, with a scrollable draft and distinct actions and status. */
@Composable
fun VoiceInputLayout(isNight: Boolean, height: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by HummingVoice.state.collectAsState()
    val palette = if (isNight) DarkVoicePanel else LightVoicePanel
    val feedback = VoiceFeedback.from(state.phase, state.downloadPct)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(palette.canvas)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VoiceOptions(palette, state, Modifier.fillMaxWidth()) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            HummingVoice.toggleClean(context)
        }
        VoiceTranscript(
            palette = palette,
            state = state,
            feedback = feedback,
            modifier = Modifier.weight(1f),
            onSettings = { openVoiceSettings(context) },
        )
        VoiceControls(
            palette = palette,
            state = state,
            feedback = feedback,
            onCancel = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                HummingVoice.cancel()
            },
            onPrimaryAction = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (feedback == VoiceFeedback.LISTENING) HummingVoice.done() else HummingVoice.start(context)
            },
        )
    }
}

@Composable
private fun VoiceOptions(palette: VoicePanelPalette, state: VoiceState, modifier: Modifier, onToggle: () -> Unit) {
    val option = if (state.clean) "Clean" else "Verbatim"
    val privacy = when {
        state.incognito && state.offline -> "Private"
        state.incognito -> "No history"
        else -> null
    }
    val audioSource = when {
        state.offline && state.headset != null -> "Offline · headset"
        state.offline -> "Offline"
        else -> null
    }
    val badges = listOfNotNull(privacy, audioSource).joinToString(" · ")

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = option,
            modifier = Modifier
                .border(1.dp, if (state.clean) palette.rose else palette.muted, RoundedCornerShape(10.dp))
                .clickable(role = Role.Switch, onClick = onToggle)
                .semantics { stateDescription = "$option mode" }
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            color = if (state.clean) palette.rose else palette.ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 20.sp,
        )
        Text(
            text = badges,
            color = palette.muted,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VoiceTranscript(
    palette: VoicePanelPalette,
    state: VoiceState,
    feedback: VoiceFeedback,
    modifier: Modifier,
    onSettings: () -> Unit,
) {
    val scroll = rememberScrollState()
    // An immediate scroll keeps the latest draft in view without animating reflow over the user's text.
    LaunchedEffect(state.transcript) { scroll.scrollTo(scroll.maxValue) }

    val placeholder = when {
        state.message.isNotBlank() -> state.message
        feedback == VoiceFeedback.LISTENING -> "Start speaking when you're ready. Tap Stop to finish."
        feedback == VoiceFeedback.PROCESSING -> "Finishing your transcript…"
        feedback == VoiceFeedback.READY -> "Tap the mic to start voice typing."
        else -> ""
    }
    val showSettings = state.transcript.isBlank() && state.message.isNotBlank() && !state.offline &&
        feedback != VoiceFeedback.LISTENING && feedback != VoiceFeedback.PROCESSING

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = state.transcript.ifEmpty { placeholder },
            color = if (state.transcript.isEmpty()) palette.muted else palette.ink,
            fontSize = if (state.transcript.isEmpty()) 15.sp else 19.sp,
            lineHeight = if (state.transcript.isEmpty()) 20.sp else 26.sp,
        )
        if (showSettings) {
            Text(
                text = "Open Voice settings",
                modifier = Modifier.clickable(role = Role.Button, onClick = onSettings).padding(vertical = 14.dp),
                color = palette.rose,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun VoiceControls(
    palette: VoicePanelPalette,
    state: VoiceState,
    feedback: VoiceFeedback,
    onCancel: () -> Unit,
    onPrimaryAction: () -> Unit,
) {
    val listening = feedback == VoiceFeedback.LISTENING
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onCancel,
            modifier = Modifier.size(52.dp),
            enabled = feedback != VoiceFeedback.PROCESSING,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = palette.surface,
                contentColor = palette.ink,
            ),
        ) {
            val label = if (listening) "Cancel and remove these words" else "Close"
            Icon(Icons.Rounded.Close, contentDescription = label)
        }
        VoiceSignalBed(palette, state, feedback, Modifier.weight(1f))
        IconButton(
            onClick = onPrimaryAction,
            modifier = Modifier.size(52.dp),
            enabled = feedback.canAct,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = palette.rose,
                contentColor = palette.canvas,
                disabledContainerColor = palette.surface,
                disabledContentColor = palette.muted,
            ),
        ) {
            Icon(
                imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                contentDescription = feedback.primaryAction,
            )
        }
    }
}

@Composable
private fun VoiceSignalBed(palette: VoicePanelPalette, state: VoiceState, feedback: VoiceFeedback, modifier: Modifier) {
    val tone = when (feedback) {
        VoiceFeedback.LISTENING, VoiceFeedback.ERROR -> palette.rose
        else -> palette.muted
    }
    Column(
        modifier = modifier
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = feedback.label,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = tone,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 17.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // This is a signal meter, not a decorative animation. Respect Android's Remove animations setting.
            val showLevels = feedback == VoiceFeedback.LISTENING && ValueAnimator.areAnimatorsEnabled()
            VoiceSignalBars(
                tone = tone,
                levels = state.levels,
                live = showLevels,
                progress = state.downloadPct.takeIf { feedback == VoiceFeedback.DOWNLOAD },
                modifier = Modifier.weight(1f),
            )
            if (feedback == VoiceFeedback.LISTENING) {
                VoiceElapsed(state.startedAt, palette.muted)
            } else if (feedback == VoiceFeedback.DOWNLOAD) {
                Text(
                    text = "${state.downloadPct.coerceIn(0, FULL_PERCENT)}%",
                    color = palette.muted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun VoiceSignalBars(tone: Color, levels: List<Float>, live: Boolean, progress: Int?, modifier: Modifier) {
    Canvas(modifier.height(20.dp)) {
        val center = size.height / 2
        if (progress != null) {
            drawLine(tone.copy(alpha = 0.28f), Offset(0f, center), Offset(size.width, center), 2.dp.toPx())
            val end = size.width * progress.coerceIn(0, FULL_PERCENT) / FULL_PERCENT
            if (end > 0) drawLine(tone, Offset(0f, center), Offset(end, center), 2.dp.toPx(), StrokeCap.Round)
        } else if (!live) {
            drawLine(
                tone.copy(alpha = 0.6f),
                Offset(0f, center),
                Offset(size.width, center),
                2.dp.toPx(),
                StrokeCap.Round,
            )
        } else {
            val bars = (size.width / 3.dp.toPx()).toInt().coerceIn(1, VoiceWaveform.BAR_COUNT)
            val step = size.width / bars
            for (bar in 0 until bars) {
                val level = VoiceWaveform.barLevel(levels, bar, bars)
                val half = 1.dp.toPx() + level * (center - 3.dp.toPx())
                val x = (bar + BAR_MIDPOINT) * step
                drawLine(tone, Offset(x, center - half), Offset(x, center + half), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun VoiceElapsed(startedAt: Long, tone: Color) {
    var now by remember(startedAt) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1.seconds)
        }
    }
    val seconds = ((now - startedAt) / 1.seconds.inWholeMilliseconds).coerceAtLeast(0)
    Text(
        // Accessible on focus, not a live region: only phase changes need an announcement.
        text = String.format(
            Locale.getDefault(),
            "%d:%02d",
            seconds / SECONDS_PER_MINUTE,
            seconds % SECONDS_PER_MINUTE,
        ),
        fontFamily = FontFamily.Monospace,
        color = tone,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    )
}
