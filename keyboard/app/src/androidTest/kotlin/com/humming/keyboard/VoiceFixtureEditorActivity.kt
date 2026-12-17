package com.humming.keyboard

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.TextAttribute
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** External fixture editor, in the test APK's app/package. Never shows or receives real user data. */
class VoiceFixtureEditorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
        }
        val choices = LinearLayout(this)
        content.addView(choices)

        addEditor(content, choices, "First", FIRST_TEXT, password = false)
        val second = addEditor(content, choices, "Second", SECOND_TEXT, password = false)
        addEditor(content, choices, "Protected", "fixture password", password = true)
        content.addView(
            Button(this).apply {
                text = "Select text in second"
                contentDescription = SELECT_SECOND_ACTION
                setOnClickListener {
                    second.requestFocus()
                    second.setSelection(0, 4)
                }
            },
        )
        setContentView(content)
        content.requestFocus()
    }

    private fun addEditor(
        content: LinearLayout,
        choices: LinearLayout,
        label: String,
        text: String,
        password: Boolean,
    ): EditText {
        val report = TextView(this).apply { this.text = countsLine(label, 0, 0, 0) }
        val field = FixtureEditor(this, report, label).apply {
            id = View.generateViewId()
            contentDescription = "$label editor"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD else 0
            setText(text)
        }
        content.addView(field)
        content.addView(report)
        choices.addView(
            Button(this).apply {
                this.text = label
                contentDescription = focusAction(label)
                setOnClickListener {
                    field.requestFocus()
                    field.setSelection(field.length())
                    getSystemService(
                        InputMethodManager::class.java,
                    )?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
                }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        return field
    }

    private class FixtureEditor(context: Context, private val report: TextView, private val label: String) :
        EditText(context) {
        private var commits = 0
        private var composing = 0
        private var deletes = 0

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val base = super.onCreateInputConnection(outAttrs) ?: return null
            return object : InputConnectionWrapper(base, false) {
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean =
                    counted(COMMIT) { base.commitText(text, newCursorPosition) }

                override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean =
                    counted(COMPOSING) { base.setComposingText(text, newCursorPosition) }

                override fun commitText(
                    text: CharSequence,
                    newCursorPosition: Int,
                    textAttribute: TextAttribute?,
                ): Boolean = counted(COMMIT) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        base.commitText(text, newCursorPosition, textAttribute)
                    } else {
                        base.commitText(text, newCursorPosition)
                    }
                }

                override fun setComposingText(
                    text: CharSequence,
                    newCursorPosition: Int,
                    textAttribute: TextAttribute?,
                ): Boolean = counted(COMPOSING) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        base.setComposingText(text, newCursorPosition, textAttribute)
                    } else {
                        base.setComposingText(text, newCursorPosition)
                    }
                }

                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
                    counted(DELETE) { base.deleteSurroundingText(beforeLength, afterLength) }

                override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
                    counted(DELETE) { base.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }
            }
        }

        private inline fun counted(kind: Int, write: () -> Boolean): Boolean {
            // Count attempted writes too: even an editor refusal must be visible in the test.
            when (kind) {
                COMMIT -> commits++
                COMPOSING -> composing++
                DELETE -> deletes++
            }
            report.text = countsLine(label, commits, composing, deletes)
            return write()
        }
    }

    internal companion object {
        const val FIRST_TEXT = "First fixture prefix."
        const val SECOND_TEXT = "Second fixture prefix."
        const val SELECT_SECOND_ACTION = "Select text in second editor"
        private const val COMMIT = 0
        private const val COMPOSING = 1
        private const val DELETE = 2

        fun focusAction(label: String) = "Focus $label editor"

        fun countsLine(label: String, commits: Int, composing: Int, deletes: Int) =
            "$label commits=$commits composing=$composing deletes=$deletes"
    }
}
