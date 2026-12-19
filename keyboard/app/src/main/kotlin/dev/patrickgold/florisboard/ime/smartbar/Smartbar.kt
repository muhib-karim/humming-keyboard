/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.humming.keyboard.JustCopied
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.clipboardManager
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.clipboard.provider.ItemType
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.nlp.NlpInlineAutofill
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionButton
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionsRow
import dev.patrickgold.florisboard.ime.smartbar.quickaction.ToggleOverflowPanelAction
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.ime.voice.DarkVoiceStrip
import dev.patrickgold.florisboard.ime.voice.HummingVoice
import dev.patrickgold.florisboard.ime.voice.LightVoiceStrip
import dev.patrickgold.florisboard.ime.voice.voiceSmartbarStrip
import dev.patrickgold.florisboard.ime.voice.voiceStripMotionDurationMs
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.themeManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.florisboard.lib.android.AndroidVersion
import org.florisboard.lib.compose.horizontalTween
import org.florisboard.lib.compose.verticalTween
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggColumn
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggIconButton
import org.florisboard.lib.snygg.ui.SnyggRow
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery

const val AnimationDuration = 200

val VerticalEnterTransition = EnterTransition.verticalTween(AnimationDuration)
val VerticalExitTransition = ExitTransition.verticalTween(AnimationDuration)

private val HorizontalEnterTransition = EnterTransition.horizontalTween(AnimationDuration)
private val HorizontalExitTransition = ExitTransition.horizontalTween(AnimationDuration)

private val NoEnterTransition = EnterTransition.horizontalTween(0)
private val NoExitTransition = ExitTransition.horizontalTween(0)

private val AnimationTween = tween<Float>(AnimationDuration)
private val NoAnimationTween = tween<Float>(0)
private const val VOICE_MORPH_MS = 220
private const val CLIP_EXPIRE_BUFFER_MS = 50L
private const val SLIDE_ENTER_DIVISOR = 6
private const val SLIDE_EXIT_DIVISOR = 8
private const val CHIP_CORNER_PERCENT = 50
private const val ATELIER_EASE_X1 = 0.16f
private const val ATELIER_EASE_X2 = 0.3f
private val AtelierEasing = CubicBezierEasing(ATELIER_EASE_X1, 1f, ATELIER_EASE_X2, 1f)

@Composable
fun Smartbar() {
    val prefs by FlorisPreferenceStore
    val smartbarEnabled by prefs.smartbar.enabled.observeAsState()
    val extendedActionsPlacement by prefs.smartbar.extendedActionsPlacement.observeAsState()

    AnimatedVisibility(
        visible = smartbarEnabled,
        enter = VerticalEnterTransition,
        exit = VerticalExitTransition,
    ) {
        when (extendedActionsPlacement) {
            ExtendedActionsPlacement.ABOVE_CANDIDATES -> {
                SnyggColumn(FlorisImeUi.Smartbar.elementName) {
                    SmartbarSecondaryRow()
                    SmartbarMainRow()
                }
            }

            ExtendedActionsPlacement.BELOW_CANDIDATES -> {
                SnyggColumn(FlorisImeUi.Smartbar.elementName) {
                    SmartbarMainRow()
                    SmartbarSecondaryRow()
                }
            }

            ExtendedActionsPlacement.OVERLAY_APP_UI -> {
                SnyggBox(FlorisImeUi.Smartbar.elementName,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(FlorisImeSizing.smartbarHeight),
                    allowClip = false,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(FlorisImeSizing.smartbarHeight * 2)
                            .absoluteOffset(y = -FlorisImeSizing.smartbarHeight),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        SmartbarSecondaryRow()
                    }
                    SmartbarMainRow()
                }
            }
        }
    }
}

@Composable
private fun SmartbarMainRow(modifier: Modifier = Modifier) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val nlpManager by context.nlpManager()
    val clipboardManager by context.clipboardManager()
    val editorInstance by context.editorInstance()
    val themeManager by context.themeManager()
    val themeInfo by themeManager.activeThemeInfo.collectAsState()
    val isNight = themeInfo.config.isNightTheme
    val voice by HummingVoice.state.collectAsState()
    val activeState by keyboardManager.activeState.collectAsState()
    val candidates by nlpManager.activeCandidatesFlow.collectAsState()
    val primaryClip by clipboardManager.primaryClipFlow.collectAsState()
    var clipNowMs by remember(primaryClip?.creationTimestampMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(primaryClip?.creationTimestampMs) {
        val createdAt = primaryClip?.creationTimestampMs ?: return@LaunchedEffect
        val remaining = JustCopied.FRESH_MS - (System.currentTimeMillis() - createdAt)
        if (remaining > 0L) {
            delay(remaining + CLIP_EXPIRE_BUFFER_MS)
            clipNowMs = System.currentTimeMillis()
        }
    }
    val scope = rememberCoroutineScope()

    val inlineSuggestions by NlpInlineAutofill.suggestions.collectAsState()
    LaunchedEffect(inlineSuggestions) {
        // Humming: pass the live candidates (upstream passed null, which re-expanded the actions over suggestions
        // whenever this row re-entered composition)
        nlpManager.autoExpandCollapseSmartbarActions(nlpManager.activeCandidates, inlineSuggestions)
    }
    val shouldShowInlineSuggestionsUi = AndroidVersion.ATLEAST_API30_R && inlineSuggestions.isNotEmpty()
    val canOfferClip = !voice.open && !voice.undoAvailable && candidates.isEmpty() && !shouldShowInlineSuggestionsUi
    val freshClipOffer = if (canOfferClip && primaryClip?.type == ItemType.TEXT) {
        val clip = primaryClip!!
        JustCopied.offer(
            text = clip.text,
            createdAtMs = clip.creationTimestampMs,
            nowMs = clipNowMs,
            isSensitive = clip.isSensitive,
            isIncognito = activeState.isIncognitoMode,
            isPasswordField = HummingVoice.fieldForcesIncognito,
        )
    } else {
        null
    }

    val smartbarLayout by prefs.smartbar.layout.observeAsState()
    val flipToggles by prefs.smartbar.flipToggles.observeAsState()
    val sharedActionsExpanded by prefs.smartbar.sharedActionsExpanded.observeAsState()
    val extendedActionsExpanded by prefs.smartbar.extendedActionsExpanded.observeAsState()

    val shouldAnimate by prefs.smartbar.sharedActionsExpandWithAnimation.observeAsState()

    @Composable
    fun SharedActionsToggle() {
        SnyggIconButton(
            elementName = FlorisImeUi.SmartbarSharedActionsToggle.elementName,
            onClick = {
                if (/* was */ sharedActionsExpanded) {
                    keyboardManager.activeState.isActionsOverflowVisible = false
                }
                scope.launch {
                    prefs.smartbar.sharedActionsExpanded.set(!sharedActionsExpanded)
                }
            },
            modifier = Modifier.sizeIn(maxHeight = FlorisImeSizing.smartbarHeight).aspectRatio(1f)
        ) {
            val transition = updateTransition(sharedActionsExpanded, label = "sharedActionsExpandedToggleBtn")
            val rotation by transition.animateFloat(
                transitionSpec = {
                    if (shouldAnimate) AnimationTween else NoAnimationTween
                },
                label = "rotation",
            ) {
                if (it) 180f else 0f
            }
            val arrowIcon = if (flipToggles) {
                Icons.AutoMirrored.Default.KeyboardArrowLeft
            } else {
                Icons.AutoMirrored.Default.KeyboardArrowRight
            }
            val incognitoIcon = ImageVector.vectorResource(id = R.drawable.ic_incognito)
            val incognitoDisplayMode = prefs.keyboard.incognitoDisplayMode.observeAsState()
            // Humming: observe the state so the icon switches the moment incognito turns on (a plain read never recomposed).
            val activeState by keyboardManager.activeState.collectAsState()
            val isIncognitoMode = activeState.isIncognitoMode
            val icon = if (isIncognitoMode) {
                when (incognitoDisplayMode.value) {
                    IncognitoDisplayMode.REPLACE_SHARED_ACTIONS_TOGGLE -> incognitoIcon!!
                    IncognitoDisplayMode.DISPLAY_BEHIND_KEYBOARD -> arrowIcon
                }
            } else {
                arrowIcon
            }
            SnyggIcon(
                modifier = Modifier.rotate(if (incognitoDisplayMode.value == IncognitoDisplayMode.DISPLAY_BEHIND_KEYBOARD) rotation else 0f),
                imageVector = icon,
            )
        }
    }

    @Composable
    fun RowScope.CenterContent() {
        val expanded = sharedActionsExpanded && smartbarLayout == SmartbarLayout.SUGGESTIONS_ACTIONS_SHARED
        Box(
            modifier = Modifier
                .weight(1f)
                .height(FlorisImeSizing.smartbarHeight),
        ) {
            val enterTransition = if (shouldAnimate) HorizontalEnterTransition else NoEnterTransition
            val exitTransition = if (shouldAnimate) HorizontalExitTransition else NoExitTransition
            androidx.compose.animation.AnimatedVisibility(
                visible = !expanded,
                enter = enterTransition,
                exit = exitTransition,
            ) {
                when {
                    voice.undoAvailable -> smartbarUndoDictationChip(
                        isNight = isNight,
                        onUndo = HummingVoice::undoLastDictation,
                        onDismiss = HummingVoice::clearUndoChip,
                    )
                    freshClipOffer != null -> smartbarPasteClipChip(
                        isNight = isNight,
                        preview = freshClipOffer.preview,
                        onPaste = {
                            primaryClip?.let { editorInstance.commitClipboardItem(it) }
                            JustCopied.accept(freshClipOffer)
                        },
                        onDismiss = { JustCopied.dismiss(freshClipOffer) },
                    )
                    shouldShowInlineSuggestionsUi -> InlineSuggestionsUi(inlineSuggestions)
                    else -> CandidatesRow()
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = expanded,
                enter = enterTransition,
                exit = exitTransition,
            ) {
                QuickActionsRow(
                    FlorisImeUi.SmartbarSharedActionsRow.elementName,
                    modifier = modifier
                        .fillMaxWidth()
                        .height(FlorisImeSizing.smartbarHeight),
                )
            }
        }
    }

    @Composable
    fun ExtendedActionsToggle() {
        SnyggIconButton(
            FlorisImeUi.SmartbarExtendedActionsToggle.elementName,
            onClick = {
                if (/* was */ extendedActionsExpanded) {
                    keyboardManager.activeState.isActionsOverflowVisible = false
                }
                scope.launch {
                    prefs.smartbar.extendedActionsExpanded.set(!extendedActionsExpanded)
                }
            },
            modifier = Modifier.sizeIn(maxHeight = FlorisImeSizing.smartbarHeight).aspectRatio(1f)
        ) {
            val transition = updateTransition(extendedActionsExpanded, label = "smartbarSecondaryRowToggleBtn")
            val alpha by transition.animateFloat(label = "alpha") { if (it) 1f else 0f }
            val rotation by transition.animateFloat(label = "rotation") { if (it) 180f else 0f }
            // Expanded icon
            SnyggIcon(
                FlorisImeUi.SmartbarExtendedActionsToggle.elementName,
                modifier = Modifier
                    .alpha(alpha)
                    .rotate(rotation),
                imageVector = Icons.Default.UnfoldLess,
            )
            // Not expanded icon
            SnyggIcon(
                FlorisImeUi.SmartbarExtendedActionsToggle.elementName,
                modifier = Modifier
                    .alpha(1f - alpha)
                    .rotate(rotation - 180f),
                imageVector = Icons.Default.UnfoldMore,
            )
        }
    }

    @Composable
    fun StickyAction() {
        // Humming: the sticky slot is the voice hero, always one tap away.
        val themeManager by context.themeManager()
        val themeInfo by themeManager.activeThemeInfo.collectAsState()
        val micSize by prefs.smartbar.hummingMicSize.observeAsState()
        dev.patrickgold.florisboard.ime.voice.HummingMicButton(isNight = themeInfo.config.isNightTheme, size = micSize.coerceIn(28, 48).dp)
    }

    SideEffect {
        if (!shouldAnimate) {
            scope.launch {
                prefs.smartbar.sharedActionsExpandWithAnimation.set(true)
            }
        }
    }

    AnimatedContent(
        targetState = voice.open,
        modifier = modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.smartbarHeight),
        transitionSpec = {
            val dur = voiceStripMotionDurationMs(VOICE_MORPH_MS)
            if (dur == 0) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val enter = fadeIn(tween(dur, easing = AtelierEasing)) +
                    slideInHorizontally(tween(dur, easing = AtelierEasing)) { width ->
                        if (flipToggles) -width / SLIDE_ENTER_DIVISOR else width / SLIDE_ENTER_DIVISOR
                    }
                val exit = fadeOut(tween(dur / 2, easing = AtelierEasing)) +
                    slideOutHorizontally(tween(dur / 2, easing = AtelierEasing)) { width ->
                        if (flipToggles) -width / SLIDE_EXIT_DIVISOR else width / SLIDE_EXIT_DIVISOR
                    }
                enter togetherWith exit
            }
        },
        label = "smartbarVoiceMorph",
    ) { voiceOpen ->
        if (voiceOpen) {
            voiceSmartbarStrip(isNight = isNight, flipToggles = flipToggles)
        } else {
            SnyggRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(FlorisImeSizing.smartbarHeight),
            ) {
                when (smartbarLayout) {
                    SmartbarLayout.SUGGESTIONS_ONLY -> when {
                        voice.undoAvailable -> smartbarUndoDictationChip(
                            isNight = isNight,
                            onUndo = HummingVoice::undoLastDictation,
                            onDismiss = HummingVoice::clearUndoChip,
                        )
                        freshClipOffer != null -> smartbarPasteClipChip(
                            isNight = isNight,
                            preview = freshClipOffer.preview,
                            onPaste = {
                                primaryClip?.let { editorInstance.commitClipboardItem(it) }
                                JustCopied.accept(freshClipOffer)
                            },
                            onDismiss = { JustCopied.dismiss(freshClipOffer) },
                        )
                        shouldShowInlineSuggestionsUi -> InlineSuggestionsUi(inlineSuggestions)
                        else -> CandidatesRow()
                    }

                    SmartbarLayout.ACTIONS_ONLY -> {
                        if (shouldShowInlineSuggestionsUi) {
                            InlineSuggestionsUi(inlineSuggestions)
                        } else {
                            QuickActionsRow(FlorisImeUi.SmartbarSharedActionsRow.elementName)
                        }
                    }

                    SmartbarLayout.SUGGESTIONS_ACTIONS_SHARED -> {
                        if (!flipToggles) {
                            SharedActionsToggle()
                            CenterContent()
                            StickyAction()
                        } else {
                            StickyAction()
                            CenterContent()
                            SharedActionsToggle()
                        }
                    }

                    SmartbarLayout.SUGGESTIONS_ACTIONS_EXTENDED -> {
                        if (!flipToggles) {
                            ExtendedActionsToggle()
                            CenterContent()
                            StickyAction()
                        } else {
                            StickyAction()
                            CenterContent()
                            ExtendedActionsToggle()
                        }
                    }
                }
            }
        }
    }
}

private data class ChipSpec(
    val isNight: Boolean,
    val icon: ImageVector,
    val label: String,
    val dismissDescription: String,
)

@Composable
private fun smartbarUndoDictationChip(isNight: Boolean, onUndo: () -> Unit, onDismiss: () -> Unit) {
    smartbarActionChip(
        spec = ChipSpec(isNight, Icons.AutoMirrored.Rounded.Undo, "Undo dictation", "Dismiss undo dictation"),
        onClick = onUndo,
        onDismiss = onDismiss,
    )
}

@Composable
private fun smartbarPasteClipChip(isNight: Boolean, preview: String, onPaste: () -> Unit, onDismiss: () -> Unit) {
    smartbarActionChip(
        spec = ChipSpec(isNight, Icons.Rounded.ContentPaste, "Paste: $preview", "Dismiss paste suggestion"),
        onClick = onPaste,
        onDismiss = onDismiss,
    )
}

@Composable
private fun smartbarActionChip(spec: ChipSpec, onClick: () -> Unit, onDismiss: () -> Unit) {
    val colors = if (spec.isNight) DarkVoiceStrip else LightVoiceStrip
    val shape = RoundedCornerShape(CHIP_CORNER_PERCENT)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .background(colors.surface)
                .border(1.dp, colors.line, shape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = spec.label,
                color = colors.ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(min = 36.dp)
                .clip(shape)
                .clickable(role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = spec.dismissDescription },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun SmartbarSecondaryRow(modifier: Modifier = Modifier) {
    val prefs by FlorisPreferenceStore
    val smartbarLayout by prefs.smartbar.layout.observeAsState()
    val secondaryRowStyle = rememberSnyggThemeQuery(FlorisImeUi.SmartbarExtendedActionsRow.elementName)
    val windowStyle = rememberSnyggThemeQuery(FlorisImeUi.Window.elementName)
    val extendedActionsExpanded by prefs.smartbar.extendedActionsExpanded.observeAsState()
    val extendedActionsPlacement by prefs.smartbar.extendedActionsPlacement.observeAsState()
    val background = secondaryRowStyle.background().let { color ->
        if (extendedActionsPlacement == ExtendedActionsPlacement.OVERLAY_APP_UI) {
            if (color.isUnspecified || color.alpha == 0f) {
                windowStyle.background(default = Color.Black)
            } else {
                color
            }
        } else {
            color
        }
    }

    AnimatedVisibility(
        visible = smartbarLayout == SmartbarLayout.SUGGESTIONS_ACTIONS_EXTENDED && extendedActionsExpanded,
        enter = VerticalEnterTransition,
        exit = VerticalExitTransition,
    ) {
        QuickActionsRow(
            FlorisImeUi.SmartbarExtendedActionsRow.elementName,
            modifier = modifier
                .fillMaxWidth()
                .height(FlorisImeSizing.smartbarHeight)
                .background(background),
        )
    }
}
