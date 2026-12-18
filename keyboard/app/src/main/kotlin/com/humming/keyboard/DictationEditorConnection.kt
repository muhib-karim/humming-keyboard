package com.humming.keyboard

import android.os.Build
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Read once on the IME main thread. No monitoring or editor mutation. */
internal fun InputConnection.readDictationCaret(): DictationCaret {
    val range = DictationCursorGuard.CONTEXT_CHARS
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSurroundingText(range, range, 0)?.let { snapshot ->
            DictationCaret.from(snapshot.text, snapshot.offset, snapshot.selectionStart, snapshot.selectionEnd)
        } ?: DictationCaret.Rejected.UNKNOWN
    } else {
        readExtractedCaret(range)
    }
}

private fun InputConnection.readExtractedCaret(range: Int): DictationCaret {
    // Older clients have no atomic surrounding-text API. Don't request updates, and retain only
    // the bounded context even when the editor ignores the extraction hint.
    val request = ExtractedTextRequest().apply {
        hintMaxChars = range * 2
        hintMaxLines = 1
    }
    val snapshot = getExtractedText(request, 0) ?: return DictationCaret.Rejected.UNKNOWN
    return DictationCaret.fromExtracted(
        text = snapshot.text,
        offset = snapshot.startOffset,
        start = snapshot.selectionStart,
        end = snapshot.selectionEnd,
        partialStartOffset = snapshot.partialStartOffset,
    )
}
