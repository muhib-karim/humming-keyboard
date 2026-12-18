package com.humming.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationCaretTest {
    @Test
    fun coldEditorProvesActualCollapsedCaretWithoutCachedSelection() {
        val text = "First fixture prefix."
        val caret = DictationCaret.readStable(isCurrent = { true }) {
            DictationCaret.from(text, offset = 0, start = 21, end = 21)
        }
        assertEquals(DictationCaret.Collapsed(text, "", 21), caret)
    }

    @Test
    fun unknownOffsetAndActualSelectionNeverAuthorizeCapture() {
        val text = "First fixture prefix."
        assertEquals(DictationCaret.Rejected.SELECTED, DictationCaret.from(text, 0, 0, 4))
        assertEquals(DictationCaret.Rejected.UNKNOWN, DictationCaret.from(text, -1, 21, 21))
        assertEquals(DictationCaret.Rejected.UNKNOWN, DictationCaret.from(text, 0, -1, -1))
        assertEquals(DictationCaret.Rejected.UNKNOWN, DictationCaret.from(text, Int.MAX_VALUE, 21, 21))
    }

    @Test
    fun legacyExtractRequiresTheExactFullTextMarker() {
        assertEquals(DictationCaret.Collapsed("text", "", 9), DictationCaret.fromExtracted("text", 5, 4, 4, -1))
        assertEquals(DictationCaret.Rejected.UNKNOWN, DictationCaret.fromExtracted("text", 5, 4, 4, -2))
        assertEquals(DictationCaret.Rejected.UNKNOWN, DictationCaret.fromExtracted("text", 5, 4, 4, 0))
        assertEquals(DictationCaret.Rejected.UNKNOWN, DictationCaret.fromExtracted(null, 5, 4, 4, -1))
    }

    @Test
    fun verifiesEditorBeforeAndAfterSingleAuthoritativeRead() {
        var current = true
        var reads = 0
        val result = DictationCaret.readStable(isCurrent = { current }) {
            reads++
            current = false
            DictationCaret.from("hello", 0, 5, 5)
        }
        assertEquals(DictationCaret.Rejected.EDITOR_CHANGED, result)
        assertEquals(
            DictationCaret.Rejected.EDITOR_CHANGED,
            DictationCaret.readStable(isCurrent = { current }) {
                reads++
                DictationCaret.from("hello", 0, 5, 5)
            },
        )
        assertEquals(1, reads)
    }

    @Test
    fun writesRequireSamePinnedLiveContextAndCursorEvenIfAnEditorChangesBack() {
        val start = DictationCaret.from("beforeAfter", 40, 6, 6) as DictationCaret.Collapsed
        val write = DictationCursorGuard(start.before, start.after, start.position)
        assertTrue(write.check(start))
        assertFalse(write.check(DictationCaret.from("beforeAfter", 40, 5, 5)))
        assertFalse(write.check(start))

        val freshWrite = DictationCursorGuard(start.before, start.after, start.position)
        freshWrite.observeCursor(46, 50)
        assertFalse(freshWrite.check(start))
    }

    @Test
    fun onlyRetainsBoundedContextEvenWhenEditorReturnsFullText() {
        val caret = DictationCaret.from("a".repeat(200) + "b".repeat(200), 100, 200, 200)
        assertEquals(DictationCaret.Collapsed("a".repeat(64), "b".repeat(64), 300), caret)
    }
}
