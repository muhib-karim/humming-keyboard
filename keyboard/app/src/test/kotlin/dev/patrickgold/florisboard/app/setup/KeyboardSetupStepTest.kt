/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.patrickgold.florisboard.app.setup

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSetupStepTest {
    @Test
    fun disabledKeyboardRequiresEnablingEvenIfSelectionIsStale() {
        assertEquals(KeyboardSetupStep.ENABLE, keyboardSetupStep(enabled = false, selected = false))
        assertEquals(KeyboardSetupStep.ENABLE, keyboardSetupStep(enabled = false, selected = true))
    }

    @Test
    fun enabledKeyboardMustBeSelected() {
        assertEquals(KeyboardSetupStep.SELECT, keyboardSetupStep(enabled = true, selected = false))
    }

    @Test
    fun selectedKeyboardIsReadyWithoutAnyOtherPermission() {
        assertEquals(KeyboardSetupStep.READY, keyboardSetupStep(enabled = true, selected = true))
    }
}
