/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

/** Identifies password and no-personalized-learning fields that must remain incognito. */
object FieldPrivacy {
    private const val TYPE_MASK_CLASS = 0x0000000f
    private const val TYPE_MASK_VARIATION = 0x00000ff0
    private const val TYPE_CLASS_TEXT = 0x00000001
    private const val TYPE_CLASS_NUMBER = 0x00000002
    private const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    private const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    private const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    private const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010
    private const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x01000000
    fun isPassword(inputType: Int): Boolean {
        val variation = inputType and TYPE_MASK_VARIATION
        val cls = inputType and TYPE_MASK_CLASS
        return when {
            cls == TYPE_CLASS_NUMBER -> variation == TYPE_NUMBER_VARIATION_PASSWORD
            cls != TYPE_CLASS_TEXT -> false
            variation == TYPE_TEXT_VARIATION_PASSWORD -> true
            variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> true
            else -> variation == TYPE_TEXT_VARIATION_WEB_PASSWORD
        }
    }
    fun forcesIncognito(inputType: Int, imeOptions: Int): Boolean =
        isPassword(inputType) || (imeOptions and IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
}
