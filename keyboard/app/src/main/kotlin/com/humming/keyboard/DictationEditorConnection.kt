package com.humming.keyboard

import android.os.Build
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Read once on the IME main thread; falls back cleanly for opaque custom/WebView/React Native editors. */
internal fun InputConnection.readDictationCaret(): DictationCaret {
    val range = DictationCursorGuard.CONTEXT_CHARS
    val surrounding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { getSurroundingText(range, range, 0) }.getOrNull()?.let {
            DictationCaret.from(it.text, it.offset, it.selectionStart, it.selectionEnd)
        }
    } else {
        null
    }
    val extracted = if (surrounding == null || surrounding == DictationCaret.Rejected.UNKNOWN) {
        readExtractedCaret(range)
    } else {
        null
    }
    return when {
        surrounding != null && surrounding != DictationCaret.Rejected.UNKNOWN -> surrounding
        extracted != null && extracted != DictationCaret.Rejected.UNKNOWN -> extracted
        hasSelectedText() -> DictationCaret.Rejected.SELECTED
        else -> DictationCaret.Rejected.UNKNOWN
    }
}

internal fun InputConnection.hasSelectedText(): Boolean =
    !runCatching { getSelectedText(0) }.getOrNull().isNullOrEmpty()

internal fun InputConnection.readBestEffortContext(
    range: Int = DictationCursorGuard.CONTEXT_CHARS,
): Pair<String, String> {
    val before = runCatching { getTextBeforeCursor(range, 0)?.toString() }.getOrNull().orEmpty()
    val after = runCatching { getTextAfterCursor(range, 0)?.toString() }.getOrNull().orEmpty()
    return before to after
}

private fun InputConnection.readExtractedCaret(range: Int): DictationCaret {
    val request = ExtractedTextRequest().apply {
        hintMaxChars = range * 2
        hintMaxLines = 1
    }
    val s = runCatching { getExtractedText(request, 0) }.getOrNull() ?: return DictationCaret.Rejected.UNKNOWN
    return DictationCaret.fromExtracted(s.text, s.startOffset, s.selectionStart, s.selectionEnd, s.partialStartOffset)
}
