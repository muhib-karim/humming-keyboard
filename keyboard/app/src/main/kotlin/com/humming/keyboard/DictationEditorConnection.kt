package com.humming.keyboard

import android.os.Build
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Read once on the IME main thread; no monitoring or editor mutation. */
internal fun InputConnection.readDictationCaret(): DictationCaret {
    val range = DictationCursorGuard.CONTEXT_CHARS
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSurroundingText(range, range, 0)?.let {
            DictationCaret.from(it.text, it.offset, it.selectionStart, it.selectionEnd)
        } ?: DictationCaret.Rejected.UNKNOWN
    } else {
        readExtractedCaret(range)
    }
}
private fun InputConnection.readExtractedCaret(range: Int): DictationCaret {
    val request = ExtractedTextRequest().apply {
        hintMaxChars = range * 2
        hintMaxLines = 1
    }
    val s = getExtractedText(request, 0) ?: return DictationCaret.Rejected.UNKNOWN
    return DictationCaret.fromExtracted(s.text, s.startOffset, s.selectionStart, s.selectionEnd, s.partialStartOffset)
}
