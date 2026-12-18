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

package dev.patrickgold.florisboard.ime.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.smartbar.IncognitoDisplayMode
import dev.patrickgold.florisboard.ime.smartbar.InlineSuggestionsStyleCache
import dev.patrickgold.florisboard.ime.smartbar.Smartbar
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionsOverflowPanel
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboardLayout
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.jetpref.datastore.model.observeAsState
import org.florisboard.lib.snygg.ui.SnyggIcon

@Composable
fun textInputLayout(
    modifier: Modifier = Modifier,
    voiceBar: (@Composable () -> Unit)? = null,
    voiceBlocksKeys: Boolean = false,
) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()

    val prefs by FlorisPreferenceStore

    val state by keyboardManager.activeState.collectAsState()
    val evaluator by keyboardManager.activeEvaluator.collectAsState()

    InlineSuggestionsStyleCache()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .wrapContentHeight(),
        ) {
            if (voiceBar == null) Smartbar() else voiceBar()
            if (voiceBar == null && state.isActionsOverflowVisible) {
                QuickActionsOverflowPanel()
            } else {
                Box {
                    val inactiveKeys = if (voiceBlocksKeys) {
                        Modifier.alpha(INACTIVE_KEYBOARD_OPACITY).clearAndSetSemantics { }
                    } else {
                        Modifier
                    }
                    Box(inactiveKeys) {
                        val incognitoDisplayMode by prefs.keyboard.incognitoDisplayMode.observeAsState()
                        val showIncognitoIcon = evaluator.state.isIncognitoMode &&
                            incognitoDisplayMode == IncognitoDisplayMode.DISPLAY_BEHIND_KEYBOARD
                        if (showIncognitoIcon) {
                            SnyggIcon(
                                FlorisImeUi.IncognitoModeIndicator.elementName,
                                modifier = Modifier
                                    .matchParentSize()
                                    .align(Alignment.Center),
                                painter = painterResource(R.drawable.ic_incognito),
                            )
                        }
                        TextKeyboardLayout(evaluator = evaluator)
                    }
                    if (voiceBlocksKeys) {
                        // Voice owns the editor while recording/finishing. Keep the keys visible without
                        // letting an on-screen key move the target cursor before Stop.
                        Box(Modifier.matchParentSize().blockVoiceSessionTouches())
                    }
                }
            }
        }
    }
}

private const val INACTIVE_KEYBOARD_OPACITY = 0.68f

private fun Modifier.blockVoiceSessionTouches() = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
