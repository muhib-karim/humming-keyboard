@file:Suppress("TooManyFunctions")

package dev.patrickgold.florisboard.ime.voice

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

private const val FULL_PERCENT = 100
private const val SECONDS_PER_MINUTE = 60L
private const val PILL_CORNER_PERCENT = 50
private const val BUTTON_CORNER_DP = 10
private const val ACTION_CIRCLE_DP = 40
private const val MIN_TOUCH_DP = 48
private const val SPINNER_DP = 18
private const val SPINNER_STROKE_DP = 2
private const val ICON_DP = 20
private const val DOT_SCOPE_MIN_WIDTH_DP = 76
private const val TEST_BADGE_ALPHA = 0.14f
private const val TEST_MODE_LABEL = "Test mode"

internal data class VoiceStripColors(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentStrong: Color = accent,
    val rec: Color = accent,
)

@Suppress("MagicNumber") // Atelier Ink & Alabaster tokens shared with DESIGN.md.
internal val LightVoiceStrip = VoiceStripColors(
    bg = Color(0xFFFAF8F5),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFF2EFEA),
    ink = Color(0xFF181715),
    muted = Color(0xFF5C5750),
    line = Color(0xFFE5E0D8),
    accent = Color(0xFFB8385C),
    accentStrong = Color(0xFFA02E4F),
    rec = Color(0xFFC42344),
)

@Suppress("MagicNumber") // Atelier Obsidian Velour tokens shared with DESIGN.md.
internal val DarkVoiceStrip = VoiceStripColors(
    bg = Color(0xFF0E0D0F),
    surface = Color(0xFF161518),
    surface2 = Color(0xFF1F1D22),
    ink = Color(0xFFF4F1EC),
    muted = Color(0xFFB5AFA7),
    line = Color(0xFF2A2730),
    accent = Color(0xFFE56B8A),
    accentStrong = Color(0xFFC23E61),
    rec = Color(0xFFFF5270),
)

/** Hex-style Smartbar-height voice strip so keyboard keys remain visible during dictation. */
@Composable
internal fun voiceSmartbarStrip(isNight: Boolean, flipToggles: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by HummingVoice.state.collectAsState()
    val colors = if (isNight) DarkVoiceStrip else LightVoiceStrip
    val feedback = VoiceFeedback.from(state.phase, state.downloadPct)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.smartbarHeight)
            .background(colors.bg)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (flipToggles) {
            voiceFinishButton(feedback, colors, onStart = { HummingVoice.start(context) })
            voiceCancelButton(colors, onClick = HummingVoice::cancel)
            voiceCapsuleWell(
                state = state,
                feedback = feedback,
                colors = colors,
                onErrorTap = { openVoiceSettings(context) },
                modifier = Modifier.weight(1f),
            )
        } else {
            voiceCapsuleWell(
                state = state,
                feedback = feedback,
                colors = colors,
                onErrorTap = { openVoiceSettings(context) },
                modifier = Modifier.weight(1f),
            )
            voiceCancelButton(colors, onClick = HummingVoice::cancel)
            voiceFinishButton(feedback, colors, onStart = { HummingVoice.start(context) })
        }
    }
}

@Composable
internal fun voiceCapsuleWell(
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
    onErrorTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(PILL_CORNER_PERCENT)
    val isPureWaveform = isFullWidthWaveform(state, feedback)
    Row(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.line, shape)
            .semantics { if (state.routeLabel.isNotBlank()) contentDescription = state.routeLabel }
            .then(if (feedback == VoiceFeedback.ERROR) Modifier.clickable(onClick = onErrorTap) else Modifier)
            .padding(horizontal = if (isPureWaveform) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (feedback) {
            VoiceFeedback.DOWNLOAD -> voiceDownloadWell(state, colors)
            VoiceFeedback.RECOVERY -> voiceRecoveryWell(state, colors)
            VoiceFeedback.NO_SPEECH -> voiceStatusMessage(
                text = state.message.ifBlank { "No speech heard" },
                color = colors.muted,
            )
            VoiceFeedback.ERROR -> voiceStatusMessage(
                text = state.message.ifBlank { "Tap for Voice settings" },
                color = colors.rec,
            )
            VoiceFeedback.PREPARING,
            VoiceFeedback.LISTENING,
            VoiceFeedback.PROCESSING,
            VoiceFeedback.READY,
            -> voiceActiveWell(state, feedback, colors)
        }
    }
}

private fun isFullWidthWaveform(state: VoiceState, feedback: VoiceFeedback): Boolean =
    state.routeLabel != TEST_MODE_LABEL &&
        scopeModeFor(feedback) != ScopeMode.IDLE &&
        ValueAnimator.areAnimatorsEnabled()

@Composable
private fun androidx.compose.foundation.layout.RowScope.voiceActiveWell(
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
) {
    val scopeMode = scopeModeFor(feedback)
    when {
        state.routeLabel == TEST_MODE_LABEL -> voiceTestModeWell(state, feedback, colors, scopeMode)
        scopeMode != ScopeMode.IDLE && ValueAnimator.areAnimatorsEnabled() -> voiceDotScopeCanvas(
            mode = scopeMode,
            levels = state.levels,
            tick = state.levelTick,
            dotColor = colors.accent,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        else -> voiceReducedMotionWell(state, feedback, colors)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.voiceTestModeWell(
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
    scopeMode: ScopeMode,
) {
    val hasDraft = feedback == VoiceFeedback.LISTENING && !state.incognito && state.transcript.isNotBlank()
    val labelText = activeWellLabel(state, feedback, hasDraft)
    voiceRouteBadge(state.routeLabel, colors)
    Text(
        text = labelText,
        color = if (hasDraft) colors.ink else colors.muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .weight(1f)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (scopeMode != ScopeMode.IDLE) {
        voiceDotScopeCanvas(
            mode = scopeMode,
            levels = state.levels,
            tick = state.levelTick,
            dotColor = colors.accent,
            modifier = Modifier
                .width(DOT_SCOPE_MIN_WIDTH_DP.dp)
                .fillMaxHeight(),
        )
    }
    if (feedback == VoiceFeedback.LISTENING) {
        voiceElapsed(state.startedAt, colors.muted)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.voiceReducedMotionWell(
    state: VoiceState,
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
) {
    val hasDraft = feedback == VoiceFeedback.LISTENING && !state.incognito && state.transcript.isNotBlank()
    val labelText = activeWellLabel(state, feedback, hasDraft)
    Text(
        text = labelText,
        color = if (hasDraft) colors.ink else colors.muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .weight(1f)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (feedback == VoiceFeedback.LISTENING) {
        voiceElapsed(state.startedAt, colors.muted)
    }
}

@Composable
private fun voiceRouteBadge(label: String, colors: VoiceStripColors) {
    val badgeColor = when (label) {
        TEST_MODE_LABEL -> colors.accent
        "Connected" -> colors.rec
        else -> colors.muted
    }
    val badgeBg = when (label) {
        TEST_MODE_LABEL -> colors.accent.copy(alpha = TEST_BADGE_ALPHA)
        "Connected" -> colors.rec.copy(alpha = TEST_BADGE_ALPHA)
        else -> colors.surface2
    }
    Text(
        text = label,
        color = badgeColor,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(PILL_CORNER_PERCENT))
            .background(badgeBg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun activeWellLabel(state: VoiceState, feedback: VoiceFeedback, hasDraft: Boolean): String = when {
    hasDraft -> state.transcript
    feedback == VoiceFeedback.LISTENING -> "Listening"
    feedback == VoiceFeedback.PROCESSING -> "Processing"
    feedback == VoiceFeedback.PREPARING -> "Starting mic"
    else -> "Ready"
}

private fun scopeModeFor(feedback: VoiceFeedback): ScopeMode = when (feedback) {
    VoiceFeedback.LISTENING -> ScopeMode.LISTENING
    VoiceFeedback.PREPARING -> ScopeMode.PREPARING
    VoiceFeedback.PROCESSING -> ScopeMode.FINISHING
    else -> ScopeMode.IDLE
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.voiceDownloadWell(state: VoiceState, colors: VoiceStripColors) {
    val pct = state.downloadPct.coerceIn(0, FULL_PERCENT)
    val label = when {
        state.message.startsWith("Unpacking") -> "Unpacking · $pct%"
        state.message.startsWith("Verifying") -> "Verifying · $pct%"
        else -> "Model · $pct%"
    }
    Text(
        text = label,
        color = colors.ink,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
    )
    LinearProgressIndicator(
        progress = { pct.toFloat() / FULL_PERCENT },
        modifier = Modifier.weight(1f),
        color = colors.accent,
        trackColor = colors.line,
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.voiceRecoveryWell(state: VoiceState, colors: VoiceStripColors) {
    voiceStripPrimaryAction(
        label = "Insert dictation",
        available = state.recoveryCanInsert,
        onClick = HummingVoice::insertRecoveredDraft,
        colors = colors,
    )
    Spacer(Modifier.weight(1f))
    TextButton(
        onClick = HummingVoice::discardRecoveredDraft,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Text("Discard", color = colors.muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.voiceStatusMessage(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .weight(1f)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun voiceCancelButton(colors: VoiceStripColors, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .fillMaxHeight()
            .widthIn(min = MIN_TOUCH_DP.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Cancel dictation" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(ACTION_CIRCLE_DP.dp)
                .clip(shape)
                .background(colors.surface2)
                .border(1.dp, colors.line, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = colors.ink,
                modifier = Modifier.size(ICON_DP.dp),
            )
        }
    }
}

@Composable
internal fun voiceFinishButton(
    feedback: VoiceFeedback,
    colors: VoiceStripColors,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = HummingVoice::done,
) {
    val isListening = feedback == VoiceFeedback.LISTENING
    val isBusy = feedback == VoiceFeedback.PROCESSING ||
        feedback == VoiceFeedback.PREPARING ||
        feedback == VoiceFeedback.DOWNLOAD
    val description = when (feedback) {
        VoiceFeedback.LISTENING -> "Finish dictation"
        VoiceFeedback.PROCESSING -> "Processing dictation"
        VoiceFeedback.PREPARING, VoiceFeedback.DOWNLOAD -> "Preparing dictation"
        else -> "Retry dictation"
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .widthIn(min = MIN_TOUCH_DP.dp)
            .then(
                if (isBusy) {
                    Modifier
                } else {
                    Modifier.clickable(
                        role = Role.Button,
                        onClick = { if (isListening) onDone() else onStart() },
                    )
                },
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(ACTION_CIRCLE_DP.dp)
                .clip(CircleShape)
                .background(colors.accentStrong),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isBusy -> CircularProgressIndicator(
                    modifier = Modifier.size(SPINNER_DP.dp),
                    color = Color.White,
                    strokeWidth = SPINNER_STROKE_DP.dp,
                )
                isListening -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(ICON_DP.dp),
                )
                else -> Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(ICON_DP.dp),
                )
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
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accentStrong, contentColor = Color.White),
            onClick = onClick,
        ) {
            Text(label, fontSize = 12.sp, maxLines = 1)
        }
    } else {
        // Keep the affordance visible, but do not install an interaction or an accessibility action.
        Surface(modifier, shape = shape, color = colors.line, contentColor = colors.muted) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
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
        text = String.format(
            Locale.getDefault(),
            "%d:%02d",
            seconds / SECONDS_PER_MINUTE,
            seconds % SECONDS_PER_MINUTE,
        ),
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            fontFeatureSettings = "tnum",
            color = tone,
        ),
        maxLines = 1,
    )
}

internal fun voiceStripMotionDurationMs(normalMs: Int): Int = if (ValueAnimator.areAnimatorsEnabled()) normalMs else 0
