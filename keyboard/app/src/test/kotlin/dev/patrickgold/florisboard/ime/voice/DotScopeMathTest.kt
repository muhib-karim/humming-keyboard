/*
 * Humming (added file, Apache-2.0 like the rest of this fork).
 */
package dev.patrickgold.florisboard.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DotScopeMathTest {
    @Test
    fun idleAndOutOfBoundsReturnZero() {
        val levels = List(16) { 0.8f }
        assertEquals(0f, DotScopeMath.dotAlpha(0, 16, 0, levels, 0L, ScopeMode.IDLE, 0.5f, 0.5f), 0f)
        assertEquals(0f, DotScopeMath.dotAlpha(-1, 16, 0, levels, 0L, ScopeMode.LISTENING, 0f, 0f), 0f)
        assertEquals(0f, DotScopeMath.dotAlpha(16, 16, 0, levels, 0L, ScopeMode.LISTENING, 0f, 0f), 0f)
        assertEquals(0f, DotScopeMath.dotAlpha(0, 0, 0, levels, 0L, ScopeMode.LISTENING, 0f, 0f), 0f)
        assertEquals(0f, DotScopeMath.dotAlpha(0, 16, 4, levels, 0L, ScopeMode.LISTENING, 0f, 0f), 0f)
        assertEquals(0f, DotScopeMath.dotAlpha(0, 16, -4, levels, 0L, ScopeMode.LISTENING, 0f, 0f), 0f)
    }

    @Test
    fun listeningSanitizesInvalidLevelsAndPlacesNewestAtRight() {
        val cols = 12
        val badLevels = listOf(Float.NaN, Float.NEGATIVE_INFINITY, -2f, Float.POSITIVE_INFINITY, 0.9f)
        for (col in 0 until cols) {
            for (row in -DotScopeMath.HALF_ROWS..DotScopeMath.HALF_ROWS) {
                val a = DotScopeMath.dotAlpha(col, cols, row, badLevels, 1L, ScopeMode.LISTENING, 0f, 0f)
                assertTrue("alpha finite and clamped: $a", a.isFinite() && a in 0f..1f)
            }
        }
        val silentEdge = DotScopeMath.dotAlpha(0, cols, 0, listOf(0.9f), 2L, ScopeMode.LISTENING, 0f, 0f)
        val silentOff = DotScopeMath.dotAlpha(0, cols, 2, listOf(0.9f), 2L, ScopeMode.LISTENING, 0f, 0f)
        assertTrue("center lit even on silent sample", silentEdge > silentOff)
        val activeRight = DotScopeMath.dotAlpha(cols - 1, cols, 2, listOf(0.95f), 2L, ScopeMode.LISTENING, 0f, 0f)
        assertTrue("rightmost column responds to latest level", activeRight > silentOff)
    }

    @Test
    fun listeningVariesAcrossTicksAndColumns() {
        val cols = 16
        val levels = List(cols) { 0.85f }
        val tick0 = (0 until cols).map { c ->
            DotScopeMath.dotAlpha(c, cols, 1, levels, 0L, ScopeMode.LISTENING, 0f, 0f)
        }
        val tick3 = (0 until cols).map { c ->
            DotScopeMath.dotAlpha(c, cols, 1, levels, 3L, ScopeMode.LISTENING, 0f, 0f)
        }
        assertTrue("waveform shifts with tick", tick0 != tick3)
        assertTrue("waveform varies across columns", tick0.distinct().size > 3)
    }

    @Test
    fun listeningFillsSymmetricallyAroundCenter() {
        val cols = 12
        val loud = List(cols) { 0.95f }
        val quiet = List(cols) { 0f }
        val upper = DotScopeMath.dotAlpha(6, cols, 1, loud, 2L, ScopeMode.LISTENING, 0f, 0f)
        val lower = DotScopeMath.dotAlpha(6, cols, -1, loud, 2L, ScopeMode.LISTENING, 0f, 0f)
        assertEquals("symmetric above and below center", upper, lower, 0.0001f)
        val loudOuter = DotScopeMath.dotAlpha(11, cols, 2, loud, 2L, ScopeMode.LISTENING, 0f, 0f)
        val quietOuter = DotScopeMath.dotAlpha(11, cols, 2, quiet, 2L, ScopeMode.LISTENING, 0f, 0f)
        assertTrue("louder level fills outer rows brighter", loudOuter > quietOuter + 0.3f)
    }

    @Test
    fun preparingBreathsCalmCenterRow() {
        val low = DotScopeMath.dotAlpha(4, 12, 0, emptyList(), 0L, ScopeMode.PREPARING, 0f, 0f)
        val high = DotScopeMath.dotAlpha(4, 12, 0, emptyList(), 0L, ScopeMode.PREPARING, 0f, 1f)
        val side = DotScopeMath.dotAlpha(4, 12, 2, emptyList(), 0L, ScopeMode.PREPARING, 0f, 1f)
        assertTrue("center increases with breath", high > low)
        assertTrue("center dominates outer rows", high > side)
    }

    @Test
    fun finishingSweepsAcrossColumns() {
        val cols = 10
        val atPeak = DotScopeMath.dotAlpha(5, cols, 0, emptyList(), 0L, ScopeMode.FINISHING, 0.55f, 0f)
        val far = DotScopeMath.dotAlpha(0, cols, 0, emptyList(), 0L, ScopeMode.FINISHING, 0.55f, 0f)
        assertTrue("sweep highlights near column", atPeak > far)
    }
}
