package com.humming.keyboard.predict

/** Tracks the most recent auto-committed correction for backspace-undo and re-autocorrect suppression. */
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
        val committedText: String get() = correctedWord + trailing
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
                val delta = snapshot.correctedWord.length - snapshot.originalWord.length
                val derived = if (before >= 0) (before + delta).coerceAtLeast(0) else -1
                val hasWord = snapshot.afterWordCursor >= 0 && snapshot.afterWordText.endsWith(snapshot.correctedWord)
                val resolved = if (hasWord) snapshot.afterWordCursor else derived
                val aw = snapshot.afterWordText
                val trailing = if (afterSeparatorText.length > aw.length && afterSeparatorText.startsWith(aw)) {
                    afterSeparatorText.substring(aw.length)
                } else {
                    fallbackTrailing
                }
                val expectedEnd = if (resolved >= 0) resolved + trailing.length else afterSeparatorCursor
                return Entry(snapshot.originalWord, snapshot.correctedWord, trailing, before, resolved, expectedEnd)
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
    private var settled = false
    private var suppressedWord: String? = null

    @Synchronized
    fun record(entry: Entry) {
        val changed = entry.originalWord.isNotEmpty() && entry.correctedWord.isNotEmpty() &&
            entry.originalWord != entry.correctedWord
        if (changed) {
            pending = entry
            settled = false
            suppressedWord = null
        } else {
            clearPendingLocked()
        }
    }

    @Synchronized
    fun onSelectionUpdate(selectionStart: Int, selectionEnd: Int) {
        val current = pending ?: return
        when {
            selectionStart != selectionEnd -> clearPendingLocked()
            current.expectedCursorEnd < 0 -> Unit
            selectionEnd == current.expectedCursorEnd -> settled = true
            !isIntermediateCursor(current, selectionEnd) -> clearPendingLocked()
        }
    }

    @Synchronized
    fun consumeForBackspace(textBeforeSelection: String, cursorPos: Int, hasSelection: Boolean): RevertAction? {
        val current = pending
        clearPendingLocked()
        var result: RevertAction? = null
        if (current != null && !hasSelection) {
            val committed = current.committedText
            val cursorOk = current.expectedCursorEnd < 0 || cursorPos < 0 || cursorPos == current.expectedCursorEnd
            if (cursorOk && textBeforeSelection.endsWith(committed)) {
                suppressedWord = current.originalWord
                result = RevertAction(
                    committed.length,
                    current.originalWord,
                    current.originalWord,
                    current.correctedWord,
                )
            }
        }
        return result
    }

    @Synchronized
    fun clearPending() = clearPendingLocked()

    @Synchronized
    fun isAutoCommitSuppressed(typedWord: String): Boolean = suppressedWord != null && typedWord == suppressedWord

    @Synchronized fun clearSuppression() {
        suppressedWord = null
    }

    @Synchronized fun reset() {
        clearPendingLocked()
        suppressedWord = null
    }
    private fun clearPendingLocked() {
        pending = null
        settled = false
    }
    private fun isIntermediateCursor(entry: Entry, cursorEnd: Int): Boolean {
        val inCommit = entry.wordStartCursor >= 0 && cursorEnd in entry.wordStartCursor..entry.beforeCommitCursor
        return !settled && (inCommit || cursorEnd == entry.afterWordCursor)
    }
}
