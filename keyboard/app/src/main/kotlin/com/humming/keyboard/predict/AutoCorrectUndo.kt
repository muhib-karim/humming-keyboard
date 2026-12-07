package com.humming.keyboard.predict

/**
 * Tracks the most recent auto-committed correction so pressing backspace immediately after erasing the
 * trailing space or punctuation restores the exact word the user typed, and suppresses re-autocorrecting
 * that same word when the user presses space again.
 */
class AutoCorrectUndo {
    data class CommitSnapshot(
        val originalWord: String,
        val correctedWord: String,
        val beforeCommitCursor: Int,
        val afterWordText: String,
        val afterWordCursor: Int,
    )

    data class Entry(
        val originalWord: String,
        val correctedWord: String,
        val trailing: String,
        val beforeCommitCursor: Int = -1,
        val afterWordCursor: Int = -1,
        val expectedCursorEnd: Int = -1,
    ) {
        val committedText: String
            get() = correctedWord + trailing

        val wordStartCursor: Int
            get() = if (beforeCommitCursor >= 0) (beforeCommitCursor - originalWord.length).coerceAtLeast(0) else -1

        companion object {
            fun fromCommit(
                snapshot: CommitSnapshot,
                afterSeparatorText: String,
                afterSeparatorCursor: Int,
                fallbackTrailing: String,
            ): Entry {
                val before = snapshot.beforeCommitCursor
                val wordDelta = snapshot.correctedWord.length - snapshot.originalWord.length
                val derivedWord = if (before >= 0) (before + wordDelta).coerceAtLeast(0) else -1
                val hasWord = snapshot.afterWordCursor >= 0 && snapshot.afterWordText.endsWith(snapshot.correctedWord)
                val resolvedWord = if (hasWord) snapshot.afterWordCursor else derivedWord
                val afterWord = snapshot.afterWordText
                val hasSep = afterSeparatorText.length > afterWord.length && afterSeparatorText.startsWith(afterWord)
                val trailing = if (hasSep) afterSeparatorText.substring(afterWord.length) else fallbackTrailing
                val derivedEnd = if (resolvedWord >= 0) resolvedWord + trailing.length else -1
                val expectedEnd = if (derivedEnd >= 0) derivedEnd else afterSeparatorCursor
                return Entry(
                    originalWord = snapshot.originalWord,
                    correctedWord = snapshot.correctedWord,
                    trailing = trailing,
                    beforeCommitCursor = before,
                    afterWordCursor = resolvedWord,
                    expectedCursorEnd = expectedEnd,
                )
            }
        }
    }

    data class RevertAction(
        val deleteLength: Int,
        val replacement: String,
        val originalWord: String,
        val correctedWord: String,
    )

    private var pending: Entry? = null
    private var settled: Boolean = false
    private var suppressedWord: String? = null

    /**
     * Records an autocorrection that replaced [Entry.originalWord] with [Entry.correctedWord] followed by
     * [Entry.trailing]. Ignored when the word did not change.
     */
    @Synchronized
    fun record(entry: Entry) {
        val hasWords = entry.originalWord.isNotEmpty() && entry.correctedWord.isNotEmpty()
        if (hasWords && entry.originalWord != entry.correctedWord) {
            pending = entry
            settled = false
            suppressedWord = null
        } else {
            clearPendingLocked()
        }
    }

    /**
     * Keeps [pending] alive across intermediate selection updates emitted during the commit batch, and
     * clears it once the user selects text or moves the cursor away.
     */
    @Synchronized
    fun onSelectionUpdate(selectionStart: Int, selectionEnd: Int) {
        val current = pending ?: return
        if (selectionStart != selectionEnd) {
            clearPendingLocked()
        } else if (current.expectedCursorEnd >= 0) {
            if (selectionEnd == current.expectedCursorEnd) {
                settled = true
            } else if (!isIntermediateCursor(current, selectionEnd)) {
                clearPendingLocked()
            }
        }
    }

    /**
     * Consumes the pending entry on a single-character backspace. Returns a [RevertAction] only when
     * there is no active selection and the buffer before the cursor still matches the committed correction.
     */
    @Synchronized
    fun consumeForBackspace(textBeforeSelection: String, cursorPos: Int, hasSelection: Boolean): RevertAction? {
        val current = pending
        clearPendingLocked()
        var result: RevertAction? = null
        if (current != null && !hasSelection) {
            val committed = current.committedText
            val uncheckedCursor = current.expectedCursorEnd < 0 || cursorPos < 0
            val cursorMatches = uncheckedCursor || cursorPos == current.expectedCursorEnd
            if (cursorMatches && textBeforeSelection.endsWith(committed)) {
                suppressedWord = current.originalWord
                result = RevertAction(
                    deleteLength = committed.length,
                    replacement = current.originalWord,
                    originalWord = current.originalWord,
                    correctedWord = current.correctedWord,
                )
            }
        }
        return result
    }

    /** Clears any pending revert without affecting [suppressedWord]. */
    @Synchronized
    fun clearPending() {
        clearPendingLocked()
    }

    /** Returns true when [typedWord] was just restored by backspace and should not auto-commit again. */
    @Synchronized
    fun isAutoCommitSuppressed(typedWord: String): Boolean = suppressedWord != null && typedWord == suppressedWord

    /** Clears immediate re-autocorrect suppression. */
    @Synchronized
    fun clearSuppression() {
        suppressedWord = null
    }

    /** Resets both pending revert state and re-autocorrect suppression. */
    @Synchronized
    fun reset() {
        clearPendingLocked()
        suppressedWord = null
    }

    private fun clearPendingLocked() {
        pending = null
        settled = false
    }

    private fun isIntermediateCursor(entry: Entry, cursorEnd: Int): Boolean {
        val inTypedRange = entry.wordStartCursor >= 0 && cursorEnd in entry.wordStartCursor..entry.beforeCommitCursor
        return !settled && (inTypedRange || cursorEnd == entry.afterWordCursor)
    }
}
