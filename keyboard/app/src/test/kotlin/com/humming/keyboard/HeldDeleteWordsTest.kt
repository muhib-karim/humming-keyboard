/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldDeleteWordsTest {
    @Test
    fun acceleratesDownToNinetyMsFloor() {
        assertEquals(500L, HeldDeleteWords.delayForRepeat(0))
        assertEquals(400L, HeldDeleteWords.delayForRepeat(1))
        assertEquals(320L, HeldDeleteWords.delayForRepeat(2))
        assertTrue(HeldDeleteWords.delayForRepeat(3) < HeldDeleteWords.delayForRepeat(2))
        assertEquals(90L, HeldDeleteWords.delayForRepeat(12))
        assertEquals(90L, HeldDeleteWords.delayForRepeat(50))
    }

    @Test
    fun negativeIndexClampsToInitialDelay() {
        assertEquals(500L, HeldDeleteWords.delayForRepeat(-3))
    }
}
