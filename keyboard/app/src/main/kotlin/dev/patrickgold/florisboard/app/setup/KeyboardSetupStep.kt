/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.patrickgold.florisboard.app.setup

internal enum class KeyboardSetupStep {
    ENABLE,
    SELECT,
    READY,
}

internal fun keyboardSetupStep(enabled: Boolean, selected: Boolean): KeyboardSetupStep = when {
    !enabled -> KeyboardSetupStep.ENABLE
    !selected -> KeyboardSetupStep.SELECT
    else -> KeyboardSetupStep.READY
}
