package dev.patrickgold.florisboard.ime.voice

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
private const val REC_BLINK_MS = 700
private const val REC_MIN_ALPHA = 0.25f
private const val CHIP_BG_ALPHA = 0.14f
private const val CONTROL_SIDE_MIN_DP = 84
private const val PILL_CORNER_PERCENT = 50
private const val BUTTON_CORNER_DP = 10
private const val MIN_TOUCH_DP = 48
private const val DRAFT_MAX_LINES = 3

internal data class VoiceStripColors(
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentStrong: Color = accent,
    val rec: Color = accent,
)

@Suppress("MagicNumber") // Color tokens shared with the app and site.
private val LightVoiceStrip = VoiceStripColors(
    surface = Color(0xFFFAF8F5),
    ink = Color(0xFF181715),
    muted = Color(0xFF5C5750),
    line = Color(0xFFE5E0D8),
    accent = Color(0xFFB8385C),
    accentStrong = Color(0xFFA02E4F),
    rec = Color(0xFFC42344),
)

@Suppress("MagicNumber") // Color tokens shared with the app and site.
private val DarkVoiceStrip = VoiceStripColors(
    surface = Color(0xFF161518),
    ink = Color(0xFFF4F1EC),
    muted = Color(0xFFB5AFA7),
    line = Color(0xFF2A2730),
    accent = Color(0xFFE56B8A),
    accentStrong = Color(0xFFC23E61),
    rec = Color(0xFFFF5270),
)

/** Full in-scope voice panel matching the keyboard's exact measured height (never stacked over keys). */
@Composable
internal fun voiceInputLayout(isNight: Boolean, height: Dp) {
    val context = LocalContext.current
    val state by HummingVoice.state.collectAsState()
    val colors = if (isNight) DarkVoiceStrip else LightVoiceStrip
    val feedback = VoiceFeedback.from(state.phase, state.downloadPct)
    val compact = isCompactVoicePanel(height.value)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(colors.surface),
    ) {
        HorizontalDivider(color = colors.line)
        if (feedback == VoiceFeedback.RECOVERY) {
            voiceRecoveryContent(state, colors)
        } else {
            val padV = if (compact) 6.dp else 8.dp
            val gap = if (compact) 4.dp else 6.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = padV),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                voiceTopBar(state, feedback, colors)
                voiceTranscriptArea(state, feedback, colors, Modifier.weight(1f)) {
                    openVoiceSettings(context)
                }
                voiceControlDeck(state, feedback, colors, compact)
            }
        }
    }
}

@Composable
private fun voiceRecoveryContent(state: VoiceState, colors: VoiceStripColors) {
    val instruction = if (state.recoveryCanInsert) {
        "Nothing was inserted. Choose where to place the result."
    } else {
        "Place the cursor without selecting text to insert dictation."
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = VoiceFeedback.RECOVERY.label,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(text = instruction, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                modifier = Modifier.heightIn(min = MIN_TOUCH_DP.dp),
                onClick = HummingVoice::discardRecoveredDraft,
            ) {
                Text("Discard", color = colors.ink)
            }
            Spacer(Modifier.width(8.dp))
            voiceStripPrimaryAction(
                label = "Insert dictation",
                available = state.recoveryCanInsert,
                onClick = HummingVoice::insertRecoveredDraft,
                modifier = Modifier.heightIn(min = MIN_TOUCH_DP.dp),
                colors = colors,
            )
        }
    }
}

@Composable
private fun voiceTopBar(state: VoiceState, feedback: VoiceFeedback, colors: VoiceStripColors) {
    val context = LocalContext.current
    val waitingForAudio = feedback == VoiceFeedback.LISTENING && state.levels.isEmpty()
    val statusText = if (waitingForAudio) "Starting microphone" else feedback.label
    val meta = buildList {
        if (state.routeLabel.isNotBlank()) add(state.routeLabel)
        if (state.headset != null) add("Headset")
        if (state.incognito) add(if (state.offline) "Private" else "No history")
    }.joinToString(" · ")

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        voiceCleanChip(state.clean, colors) { HummingVoice.toggleClean(context) }
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                color = colors.muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        if (feedback == VoiceFeedback.LISTENING && ValueAnimator.areAnimatorsEnabled()) {
            voiceRecDot(colors.rec)
        }
        Text(
            text = statusText,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (feedback == VoiceFeedback.LISTENING && !waitingForAudio) colors.accent else colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (feedback == VoiceFeedback.LISTENING && !waitingForAudio) {
            voiceElapsed(state.startedAt, colors.muted)
        }
    }
}

@Composable
private fun voiceCleanChip(clean: Boolean, colors: VoiceStripColors, onToggle: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(PILL_CORNER_PERCENT)
    val label = if (clean) "Clean" else "Verbatim"
    Row(
        modifier = Modifier
            .clip(shape)
            .then(
                if (clean) {
                    Modifier.background(colors.accent.copy(alpha = CHIP_BG_ALPHA))
                } else {
                    Modifier.border(1.dp, colors.line, shape)
                },
            )
            .clickable(role = Role.Switch) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
            .semantics { stateDescription = "$label mode" }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = if (clean) colors.accent else colors.muted,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = if (clean) colors.accent else colors.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun voiceRecDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "voiceRecDot")
    val alphaState = transition.animateFloat(
        initialValue = 1f,
        targetValue = REC_MIN_ALPHA,
        animationSpec = infiniteRepeatable(tween(REC_BLINK_MS), RepeatMode.Reverse),
        label = "recAlpha",
    )
    Box(
        modifier = Modifier
            .size(8.dp)
            .graphicsLayer { alpha = alphaState.value }
            .clip(CircleShape)
            .background(color),
    )
}

private fun voiceTranscriptText(state: VoiceState, feedback: VoiceFeedback): String {
    val draft = state.transcript.takeIf { feedback == VoiceFeedback.LISTENING && !state.incognito && it.isNotBlank() }
    return draft ?: state.message.ifBlank {
        when (feedback) {
            VoiceFeedback.LISTENING -> "Start speaking…"
            VoiceFeedback.PROCESSING -> "Finishing your words…"
            VoiceFeedback.NO_SPEECH -> "Nothing was inserted."
            VoiceFeedback.READY -> "Tap the circle to start dictating."
            else -> ""
        }
    }
}

@Composable
private fun voiceTranscriptArea(
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
    modifier: Modifier,
    onSettings: () -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(state.transcript) { scroll.scrollTo(scroll.maxValue) }
    val hasDraft = feedback == VoiceFeedback.LISTENING && !state.incognito && state.transcript.isNotBlank()
    val text = voiceTranscriptText(state, feedback)

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (text.isNotBlank()) {
            Text(
                text = text,
                color = if (hasDraft) colors.ink else colors.muted,
                fontSize = if (hasDraft) 18.sp else 14.sp,
                lineHeight = if (hasDraft) 24.sp else 20.sp,
                fontWeight = if (hasDraft) FontWeight.Medium else FontWeight.Normal,
                maxLines = if (hasDraft) DRAFT_MAX_LINES else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (feedback == VoiceFeedback.DOWNLOAD) {
            LinearProgressIndicator(
                progress = { state.downloadPct.coerceIn(0, FULL_PERCENT).toFloat() / FULL_PERCENT },
                modifier = Modifier.fillMaxWidth(),
                color = colors.accent,
                trackColor = colors.line,
            )
        }
        if (feedback == VoiceFeedback.ERROR) {
            TextButton(onClick = onSettings) {
                Text("Voice settings", color = colors.accent)
            }
        }
    }
}

@Composable
private fun voiceControlDeck(state: VoiceState, feedback: VoiceFeedback, colors: VoiceStripColors, compact: Boolean) {
    val context = LocalContext.current
    val listening = feedback == VoiceFeedback.LISTENING
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(modifier = Modifier.widthIn(min = CONTROL_SIDE_MIN_DP.dp), contentAlignment = Alignment.CenterStart) {
            TextButton(
                modifier = Modifier.heightIn(min = MIN_TOUCH_DP.dp),
                enabled = feedback != VoiceFeedback.PROCESSING,
                onClick = HummingVoice::cancel,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(if (listening) "Cancel" else "Close", color = colors.ink)
            }
        }
        voiceMicOrb(
            state = state,
            feedback = feedback,
            colors = colors,
            compact = compact,
            onClick = { if (listening) HummingVoice.done() else HummingVoice.start(context) },
        )
        Box(modifier = Modifier.widthIn(min = CONTROL_SIDE_MIN_DP.dp), contentAlignment = Alignment.CenterEnd) {
            val actionLabel = when {
                listening -> "Stop"
                feedback == VoiceFeedback.READY -> "Start"
                feedback.canAct -> "Try again"
                else -> null
            }
            if (actionLabel != null) {
                Button(
                    modifier = Modifier.heightIn(min = MIN_TOUCH_DP.dp),
                    shape = RoundedCornerShape(PILL_CORNER_PERCENT),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ink, contentColor = colors.surface),
                    onClick = { if (listening) HummingVoice.done() else HummingVoice.start(context) },
                ) {
                    Text(actionLabel)
                }
            } else {
                Spacer(Modifier.width(CONTROL_SIDE_MIN_DP.dp))
            }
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
    val shape = RoundedCornerShape(BUTTON_CORNER_DP.dp)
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
