package com.humming.keyboard.predict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCorrectUndoTest {
    @Test
    fun revertsAutocorrectAndSpaceBackToOriginalWord() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "Guarmanda",
                correctedWord = "Gourmand",
                trailing = " ",
                beforeCommitCursor = 9,
                afterWordCursor = 8,
                expectedCursorEnd = 9,
            ),
        )

        val action = undo.consumeForBackspace(
            textBeforeSelection = "Gourmand ",
            cursorPos = 9,
            hasSelection = false,
        )

        assertEquals(
            AutoCorrectUndo.RevertAction(
                deleteLength = "Gourmand ".length,
                replacement = "Guarmanda",
                originalWord = "Guarmanda",
                correctedWord = "Gourmand",
            ),
            action,
        )
        assertTrue(undo.isAutoCommitSuppressed("Guarmanda"))
        assertFalse(undo.isAutoCommitSuppressed("Gourmand"))
        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "Guarmanda",
                cursorPos = 9,
                hasSelection = false,
            ),
        )
    }

    @Test
    fun revertsAutocorrectWithPunctuationTrailing() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "teh",
                correctedWord = "the",
                trailing = ". ",
                beforeCommitCursor = 3,
                afterWordCursor = 3,
                expectedCursorEnd = 5,
            ),
        )

        val action = undo.consumeForBackspace(
            textBeforeSelection = "the. ",
            cursorPos = 5,
            hasSelection = false,
        )

        assertEquals(
            AutoCorrectUndo.RevertAction(
                deleteLength = 5,
                replacement = "teh",
                originalWord = "teh",
                correctedWord = "the",
            ),
            action,
        )
        assertTrue(undo.isAutoCommitSuppressed("teh"))
    }

    @Test
    fun ignoresUnchangedWords() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "hello",
                correctedWord = "hello",
                trailing = " ",
                beforeCommitCursor = 5,
                afterWordCursor = 5,
                expectedCursorEnd = 6,
            ),
        )

        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "hello ",
                cursorPos = 6,
                hasSelection = false,
            ),
        )
    }

    @Test
    fun survivesIntermediateSelectionUpdatesUntilSettledThenClearsOnMove() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "abcdefghij",
                correctedWord = "abc",
                trailing = " ",
                beforeCommitCursor = 10,
                afterWordCursor = 3,
                expectedCursorEnd = 4,
            ),
        )

        undo.onSelectionUpdate(10, 10)
        undo.onSelectionUpdate(3, 3)
        undo.onSelectionUpdate(4, 4)
        undo.onSelectionUpdate(2, 2)

        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "abc ",
                cursorPos = 4,
                hasSelection = false,
            ),
        )
    }

    @Test
    fun survivesIntermediateUpdatesAndRevertsWhenCursorStaysAtEnd() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "teh",
                correctedWord = "the",
                trailing = " ",
                beforeCommitCursor = 3,
                afterWordCursor = 3,
                expectedCursorEnd = 4,
            ),
        )

        undo.onSelectionUpdate(3, 3)
        undo.onSelectionUpdate(4, 4)

        val action = undo.consumeForBackspace(
            textBeforeSelection = "the ",
            cursorPos = 4,
            hasSelection = false,
        )
        assertEquals("teh", action?.replacement)
    }

    @Test
    fun refusesRevertWhenSelectionIsActiveOrBufferChanged() {
        val undo = AutoCorrectUndo()
        val entry = AutoCorrectUndo.Entry(
            originalWord = "teh",
            correctedWord = "the",
            trailing = " ",
            beforeCommitCursor = 3,
            afterWordCursor = 3,
            expectedCursorEnd = 4,
        )

        undo.record(entry)
        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "the ",
                cursorPos = 4,
                hasSelection = true,
            ),
        )
        assertFalse(undo.isAutoCommitSuppressed("teh"))

        undo.record(entry)
        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "other ",
                cursorPos = 4,
                hasSelection = false,
            ),
        )
        assertFalse(undo.isAutoCommitSuppressed("teh"))

        undo.record(entry)
        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "the ",
                cursorPos = 9,
                hasSelection = false,
            ),
        )
        assertFalse(undo.isAutoCommitSuppressed("teh"))
    }

    @Test
    fun clearSuppressionAndResetWork() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "Guarmanda",
                correctedWord = "Gourmand",
                trailing = " ",
                beforeCommitCursor = 9,
                afterWordCursor = 8,
                expectedCursorEnd = 9,
            ),
        )
        undo.consumeForBackspace("Gourmand ", cursorPos = 9, hasSelection = false)
        assertTrue(undo.isAutoCommitSuppressed("Guarmanda"))

        undo.clearSuppression()
        assertFalse(undo.isAutoCommitSuppressed("Guarmanda"))

        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "teh",
                correctedWord = "the",
                trailing = " ",
                beforeCommitCursor = 3,
                afterWordCursor = 3,
                expectedCursorEnd = 4,
            ),
        )
        undo.reset()
        assertNull(undo.consumeForBackspace("the ", cursorPos = 4, hasSelection = false))
    }

    @Test
    fun derivesExpectedCursorWhenActiveContentIsStaleDuringCommit() {
        val entry = AutoCorrectUndo.Entry.fromCommit(
            snapshot = AutoCorrectUndo.CommitSnapshot(
                originalWord = "teh",
                correctedWord = "therefore",
                beforeCommitCursor = 13,
                afterWordText = "hello teh",
                afterWordCursor = 13,
            ),
            afterSeparatorText = "hello teh",
            afterSeparatorCursor = 13,
            fallbackTrailing = " ",
        )
        assertEquals(" ", entry.trailing)
        assertEquals(19, entry.afterWordCursor)
        assertEquals(20, entry.expectedCursorEnd)

        val undo = AutoCorrectUndo()
        undo.record(entry)
        undo.onSelectionUpdate(13, 13)
        undo.onSelectionUpdate(19, 19)
        undo.onSelectionUpdate(20, 20)

        val action = undo.consumeForBackspace(
            textBeforeSelection = "hello therefore ",
            cursorPos = 20,
            hasSelection = false,
        )
        assertEquals("teh", action?.replacement)
        assertEquals("therefore ".length, action?.deleteLength)
    }

    @Test
    fun preservesAutoSpacePunctuationWhenActiveContentUpdated() {
        val entry = AutoCorrectUndo.Entry.fromCommit(
            snapshot = AutoCorrectUndo.CommitSnapshot(
                originalWord = "teh",
                correctedWord = "the",
                beforeCommitCursor = 3,
                afterWordText = "the",
                afterWordCursor = 3,
            ),
            afterSeparatorText = "the. ",
            afterSeparatorCursor = 5,
            fallbackTrailing = ".",
        )
        assertEquals(". ", entry.trailing)
        assertEquals(3, entry.afterWordCursor)
        assertEquals(5, entry.expectedCursorEnd)
    }

    @Test
    fun survivesInFlightTypingSelectionUpdatesBeforeCommitSettles() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "teh",
                correctedWord = "the",
                trailing = " ",
                beforeCommitCursor = 13,
                afterWordCursor = 13,
                expectedCursorEnd = 14,
            ),
        )

        undo.onSelectionUpdate(11, 11)
        undo.onSelectionUpdate(12, 12)
        undo.onSelectionUpdate(13, 13)
        undo.onSelectionUpdate(14, 14)

        val action = undo.consumeForBackspace(
            textBeforeSelection = "hello the ",
            cursorPos = 14,
            hasSelection = false,
        )
        assertEquals("teh", action?.replacement)
    }

    @Test
    fun revertsHardwareSpaceCommitWithEmptyTrailing() {
        val entry = AutoCorrectUndo.Entry.fromCommit(
            snapshot = AutoCorrectUndo.CommitSnapshot(
                originalWord = "teh",
                correctedWord = "the",
                beforeCommitCursor = 3,
                afterWordText = "the",
                afterWordCursor = 3,
            ),
            afterSeparatorText = "the",
            afterSeparatorCursor = 3,
            fallbackTrailing = "",
        )
        assertEquals("", entry.trailing)
        assertEquals(3, entry.expectedCursorEnd)

        val undo = AutoCorrectUndo()
        undo.record(entry)
        undo.onSelectionUpdate(3, 3)

        val action = undo.consumeForBackspace(
            textBeforeSelection = "the",
            cursorPos = 3,
            hasSelection = false,
        )
        assertEquals("teh", action?.replacement)
        assertEquals(3, action?.deleteLength)
        assertTrue(undo.isAutoCommitSuppressed("teh"))
    }

    @Test
    fun clearsPendingRevertOnNonCollapsedSelectionUpdate() {
        val undo = AutoCorrectUndo()
        undo.record(
            AutoCorrectUndo.Entry(
                originalWord = "teh",
                correctedWord = "the",
                trailing = " ",
                beforeCommitCursor = 3,
                afterWordCursor = 3,
                expectedCursorEnd = 4,
            ),
        )

        undo.onSelectionUpdate(2, 4)

        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "the ",
                cursorPos = 4,
                hasSelection = false,
            ),
        )
        assertFalse(undo.isAutoCommitSuppressed("teh"))
    }
}
