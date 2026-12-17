package com.humming.keyboard

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.patrickgold.florisboard.ime.voice.voiceStripPrimaryAction
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceRecoveryActionSemanticsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun recoverySwitchesFromVisibleInertTextToOneAction() {
        val available = mutableStateOf(false)
        var inserts = 0
        compose.setContent { voiceStripPrimaryAction("Insert dictation", available.value, onClick = { inserts++ }) }
        compose.onNodeWithText("Insert dictation").assertHasNoClickAction()
        compose.onNode(hasText("Insert dictation") and hasClickAction()).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, inserts)
            available.value = true
        }
        compose.onNode(hasText("Insert dictation") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(1, inserts) }
    }
}
