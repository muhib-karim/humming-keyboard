package com.humming.keyboard

/** Bounded, authoritative live snapshot; cached/unknown selection never authorizes a write. */
internal sealed interface DictationCaret {
    data class Collapsed(val before: String, val after: String, val position: Int) : DictationCaret
    enum class Rejected : DictationCaret { SELECTED, UNKNOWN, EDITOR_CHANGED }
    companion object {
        fun from(text: CharSequence, offset: Int, start: Int, end: Int): DictationCaret = when {
            start !in 0..text.length || end !in 0..text.length -> Rejected.UNKNOWN
            start != end -> Rejected.SELECTED
            offset !in 0..(Int.MAX_VALUE - start) -> Rejected.UNKNOWN
            else -> bounded(text, offset, start)
        }
        fun fromExtracted(
            text: CharSequence?,
            offset: Int,
            start: Int,
            end: Int,
            partialStartOffset: Int,
        ): DictationCaret =
            if (text != null && partialStartOffset == -1) from(text, offset, start, end) else Rejected.UNKNOWN
        private fun bounded(text: CharSequence, offset: Int, start: Int): Collapsed {
            val range = DictationCursorGuard.CONTEXT_CHARS
            return Collapsed(
                text.subSequence((start - range).coerceAtLeast(0), start).toString(),
                text.subSequence(start, start + (text.length - start).coerceAtMost(range)).toString(),
                offset + start,
            )
        }
        inline fun readStable(isCurrent: () -> Boolean, read: () -> DictationCaret): DictationCaret {
            if (!isCurrent()) return Rejected.EDITOR_CHANGED
            val caret = read()
            return if (isCurrent()) caret else Rejected.EDITOR_CHANGED
        }
    }
}
