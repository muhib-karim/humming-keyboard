package com.humming.keyboard

import android.app.Application
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DictationEditorConnectionTest {
    private class StubConnection(
        private val surrounding: SurroundingText? = null,
        private val extracted: ExtractedText? = null,
        private val selected: CharSequence? = null,
        private val before: CharSequence? = null,
        private val after: CharSequence? = null,
        private val throwOnRead: Boolean = false,
    ) : InputConnectionWrapper(null, true) {
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
            if (throwOnRead) error("unsupported")
            return surrounding
        }

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            if (throwOnRead) error("unsupported")
            return extracted
        }

        override fun getSelectedText(flags: Int): CharSequence? {
            if (throwOnRead) error("unsupported")
            return selected
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? {
            if (throwOnRead) error("unsupported")
            return before
        }

        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? {
            if (throwOnRead) error("unsupported")
            return after
        }
    }

    @Test
    fun opaqueAndThrowingEditorsReturnUnknownWithSafeBestEffortContext() {
        val opaque = StubConnection()
        assertEquals(DictationCaret.Rejected.UNKNOWN, opaque.readDictationCaret())
        assertFalse(opaque.hasSelectedText())
        assertEquals("" to "", opaque.readBestEffortContext())

        val throwing = StubConnection(throwOnRead = true)
        assertEquals(DictationCaret.Rejected.UNKNOWN, throwing.readDictationCaret())
        assertFalse(throwing.hasSelectedText())
        assertEquals("" to "", throwing.readBestEffortContext())
    }

    @Test
    fun invalidSurroundingTextFallsBackToExtractedText() {
        val extracted = ExtractedText().apply {
            text = "Hello world"
            startOffset = 0
            selectionStart = 5
            selectionEnd = 5
            partialStartOffset = -1
        }
        val conn = StubConnection(
            surrounding = SurroundingText("Hello", 0, 5, -1),
            extracted = extracted,
        )
        assertEquals(DictationCaret.Collapsed("Hello", " world", 5), conn.readDictationCaret())
    }

    @Test
    fun nonEmptySelectedTextStillRejectsWhenContextApisReturnNull() {
        val conn = StubConnection(selected = "chosen words")
        assertTrue(conn.hasSelectedText())
        assertEquals(DictationCaret.Rejected.SELECTED, conn.readDictationCaret())
    }
}
