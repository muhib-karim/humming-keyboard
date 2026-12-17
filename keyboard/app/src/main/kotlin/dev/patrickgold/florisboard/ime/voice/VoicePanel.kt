package dev.patrickgold.florisboard.ime.voice

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.text.textInputLayout
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

private const val FULL_PERCENT = 100
private const val SECONDS_PER_MINUTE = 60L
private const val BAR_MIDPOINT = 0.5f

internal data class VoiceStripColors(
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
)

private data class StripAction(val name: String, val enabled: Boolean = true, val run: () -> Unit)

@Suppress("MagicNumber") // Color tokens shared with the app and site.
private val LightVoiceStrip = VoiceStripColors(
    surface = Color(0xFFF6F3EE),
    ink = Color(0xFF191719),
    muted = Color(0xFF61585A),
    line = Color(0xFFDDD5CE),
    accent = Color(0xFF963D56),
)

@Suppress("MagicNumber") // Color tokens shared with the app and site.
private val DarkVoiceStrip = VoiceStripColors(
    surface = Color(0xFF171519),
    ink = Color(0xFFF5F0E9),
    muted = Color(0xFFBDB2AE),
    line = Color(0xFF3B343A),
    accent = Color(0xFFE8A3B3),
)

/** Keep the preceding keyboard height as a floor, with the ordinary keys still visible. */
@Composable
internal fun voiceInputLayout(isNight: Boolean, height: Dp) {
    val voiceState = HummingVoice.state.collectAsState()
    val blocksKeys by remember {
        derivedStateOf { voiceStripBlocksKeys(voiceState.value.phase) }
    }
    textInputLayout(
        modifier = Modifier.heightIn(min = height),
        voiceBar = { voiceInputStrip(isNight) },
        voiceBlocksKeys = blocksKeys,
    )
}

@Composable
private fun voiceInputStrip(isNight: Boolean) {
    val context = LocalContext.current
    val state by HummingVoice.state.collectAsState()
    val colors = if (isNight) DarkVoiceStrip else LightVoiceStrip
    val feedback = VoiceFeedback.from(state.phase, state.downloadPct)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        voiceStripStatus(state, feedback, colors)
        voiceStripSignal(state, feedback, colors)
        voiceStripMessage(state, feedback, colors)
        voiceStripActions(state, feedback, colors)
        if (feedback == VoiceFeedback.ERROR) {
            TextButton(onClick = { openVoiceSettings(context) }) {
                Text("Voice settings", color = colors.accent)
            }
        }
        HorizontalDivider(color = colors.line)
    }
}

@Composable
private fun voiceStripStatus(state: VoiceState, feedback: VoiceFeedback, colors: VoiceStripColors) {
    val waitingForAudio = feedback == VoiceFeedback.LISTENING && state.levels.isEmpty()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (waitingForAudio) "Starting microphone" else feedback.label,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleSmall,
            color = if (feedback == VoiceFeedback.LISTENING && !waitingForAudio) colors.accent else colors.ink,
        )
        if (state.routeLabel.isNotBlank()) {
            Text(state.routeLabel, color = colors.muted, style = MaterialTheme.typography.labelSmall)
        }
        if (feedback == VoiceFeedback.LISTENING && !waitingForAudio) {
            voiceElapsed(state.startedAt, colors.muted)
        }
    }
}

@Composable
private fun voiceStripSignal(state: VoiceState, feedback: VoiceFeedback, colors: VoiceStripColors) {
    if (feedback == VoiceFeedback.DOWNLOAD) {
        LinearProgressIndicator(
            progress = { state.downloadPct.coerceIn(0, FULL_PERCENT).toFloat() / FULL_PERCENT },
            modifier = Modifier.fillMaxWidth(),
            color = colors.accent,
            trackColor = colors.line,
        )
    } else if (
        feedback == VoiceFeedback.LISTENING && state.levels.isNotEmpty() && ValueAnimator.areAnimatorsEnabled()
    ) {
        voiceSignalBars(colors.accent, state.levels)
    }
}

@Composable
private fun voiceStripMessage(state: VoiceState, feedback: VoiceFeedback, colors: VoiceStripColors) {
    val draft = state.transcript.takeIf { feedback == VoiceFeedback.LISTENING && !state.incognito }
    val text = if (feedback == VoiceFeedback.RECOVERY && !state.recoveryCanInsert) {
        "Place the cursor without selecting text to insert dictation."
    } else {
        draft?.takeIf { it.isNotBlank() } ?: state.message.ifBlank {
            when (feedback) {
                VoiceFeedback.LISTENING -> "Tap Stop when you’re done."
                VoiceFeedback.PROCESSING -> "Finishing your words…"
                VoiceFeedback.RECOVERY -> "Nothing was inserted. Choose where to place the result."
                VoiceFeedback.NO_SPEECH -> "Nothing was inserted."
                else -> ""
            }
        }
    }
    if (text.isNotBlank()) {
        Text(
            text = text,
            color = if (draft.isNullOrBlank()) colors.muted else colors.ink,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (draft.isNullOrBlank()) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun voiceStripActions(state: VoiceState, feedback: VoiceFeedback, colors: VoiceStripColors) {
    val context = LocalContext.current
    if (feedback == VoiceFeedback.PROCESSING) return
    if (feedback == VoiceFeedback.RECOVERY) {
        voiceStripButtons(
            colors = colors,
            secondary = "Discard",
            onSecondary = HummingVoice::discardRecoveredDraft,
            primary = StripAction("Insert dictation", state.recoveryCanInsert, HummingVoice::insertRecoveredDraft),
        )
        return
    }

    val listening = feedback == VoiceFeedback.LISTENING
    val name = when {
        listening -> "Stop"
        feedback == VoiceFeedback.READY -> "Start dictation"
        feedback.canAct -> "Try again"
        else -> null
    }
    voiceStripButtons(
        colors = colors,
        secondary = if (listening) "Cancel" else "Close",
        onSecondary = HummingVoice::cancel,
        primary = name?.let { StripAction(it) { if (listening) HummingVoice.done() else HummingVoice.start(context) } },
    )
}

@Composable
private fun voiceStripButtons(
    colors: VoiceStripColors,
    secondary: String,
    onSecondary: () -> Unit,
    primary: StripAction?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            modifier = Modifier.heightIn(min = 48.dp),
            onClick = onSecondary,
        ) {
            Text(secondary, color = colors.ink)
        }
        if (primary != null) {
            voiceStripPrimaryAction(
                label = primary.name,
                available = primary.enabled,
                onClick = primary.run,
                modifier = Modifier.heightIn(min = 48.dp).weight(1f, fill = false),
                colors = colors,
            )
        }
    }
}

@Composable
internal fun voiceStripPrimaryAction(
    label: String,
    available: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: VoiceStripColors = LightVoiceStrip,
) {
    val shape = RoundedCornerShape(10.dp)
    if (available) {
        Button(
            modifier = modifier,
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = colors.ink, contentColor = colors.surface),
            onClick = onClick,
        ) {
            Text(label)
        }
    } else {
        // Keep the affordance visible, but do not install an interaction or an accessibility action.
        Surface(modifier, shape = shape, color = colors.line, contentColor = colors.muted) {
            Box(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun voiceSignalBars(tone: Color, levels: List<Float>) {
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val center = size.height / 2
        val bars = (size.width / 3.dp.toPx()).toInt().coerceIn(1, VoiceWaveform.BAR_COUNT)
        val step = size.width / bars
        for (bar in 0 until bars) {
            val level = VoiceWaveform.barLevel(levels, bar, bars)
            val half = 1.dp.toPx() + level * (center - 2.dp.toPx())
            val x = (bar + BAR_MIDPOINT) * step
            drawLine(tone, Offset(x, center - half), Offset(x, center + half), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun voiceElapsed(startedAt: Long, tone: Color) {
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
        fontWeight = FontWeight.Medium,
        color = tone,
        style = MaterialTheme.typography.labelSmall,
    )
}
