package com.humming.keyboard;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.TextAttribute;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * External editor in the test APK's own package and process. Keep it framework-only:
 * launching this Activity does not give it the target app's Kotlin runtime.
 */
public final class VoiceFixtureEditorActivity extends Activity {
    public static final String FIRST_TEXT = "First fixture prefix.";
    public static final String SECOND_TEXT = "Second fixture prefix.";
    public static final String SELECT_SECOND_ACTION = "Select text in second editor";
    public static final int SECOND_SELECTION_END = 4;

    public static String focusAction(String label) {
        return "Focus " + label + " editor";
    }

    public static String countsLine(String label, int commits, int composing, int deletes) {
        return label + " commits=" + commits + " composing=" + composing + " deletes=" + deletes;
    }

    public static String selectionLine(String label, int start, int end) {
        return label + " selection=" + start + ".." + end;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setFocusableInTouchMode(true);
        LinearLayout choices = new LinearLayout(this);
        content.addView(choices);

        addEditor(content, choices, "First", FIRST_TEXT, false);
        EditText second = addEditor(content, choices, "Second", SECOND_TEXT, false);
        addEditor(content, choices, "Protected", "fixture password", true);

        Button select = new Button(this);
        select.setText("Select text in second");
        select.setContentDescription(SELECT_SECOND_ACTION);
        select.setOnClickListener(view -> {
            if (!second.requestFocus()) return;
            second.setSelection(0, SECOND_SELECTION_END);
            requestImeFor(second);
        });
        content.addView(select);
        setContentView(content);
        content.requestFocus();
    }

    private EditText addEditor(LinearLayout content, LinearLayout choices, String label, String text, boolean password) {
        TextView report = new TextView(this);
        report.setText(countsLine(label, 0, 0, 0));
        EditText field = new FixtureEditor(this, report, label);
        field.setId(View.generateViewId());
        field.setContentDescription(label + " editor");
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (password ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0));
        field.setText(text);
        content.addView(field);
        content.addView(report);

        Button focus = new Button(this);
        focus.setText(label);
        focus.setContentDescription(focusAction(label));
        focus.setOnClickListener(view -> {
            if (!field.requestFocus()) return;
            field.setSelection(field.length());
            requestImeFor(field);
        });
        choices.addView(focus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return field;
    }

    private void requestImeFor(EditText field) {
        // Focus can precede the IME connection. Schedule the show request and a delayed IMM fallback.
        field.post(() -> {
            if (!field.isFocused() || !field.hasWindowFocus()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = field.getWindowInsetsController();
                if (controller != null) {
                    controller.show(WindowInsets.Type.ime());
                }
            }
            InputMethodManager ime = getSystemService(InputMethodManager.class);
            if (ime != null) {
                ime.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
                field.postDelayed(() -> {
                    if (field.isFocused() && field.hasWindowFocus()) {
                        ime.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
                    }
                }, 250L);
            }
        });
    }

    private static final class FixtureEditor extends EditText {
        private final TextView report;
        private final String label;
        private int commits;
        private int composing;
        private int deletes;

        FixtureEditor(Context context, TextView report, String label) {
            super(context);
            this.report = report;
            this.label = label;
        }

        private void reportWrite() {
            // Count attempted writes, including when the underlying editor refuses one.
            report.setText(countsLine(label, commits, composing, deletes));
        }

        @Override
        protected void onSelectionChanged(int start, int end) {
            super.onSelectionChanged(start, end);
            // EditText may call this before the subclass constructor has assigned the report.
            if (report != null) {
                report.setContentDescription(selectionLine(label, start, end));
            }
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
            InputConnection base = super.onCreateInputConnection(outAttrs);
            if (base == null) {
                return null;
            }
            return new InputConnectionWrapper(base, false) {
                @Override
                public boolean commitText(CharSequence text, int newCursorPosition) {
                    commits++;
                    reportWrite();
                    return base.commitText(text, newCursorPosition);
                }

                @Override
                public boolean setComposingText(CharSequence text, int newCursorPosition) {
                    composing++;
                    reportWrite();
                    return base.setComposingText(text, newCursorPosition);
                }

                @Override
                public boolean commitText(CharSequence text, int newCursorPosition, TextAttribute textAttribute) {
                    commits++;
                    reportWrite();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        return base.commitText(text, newCursorPosition, textAttribute);
                    }
                    return base.commitText(text, newCursorPosition);
                }

                @Override
                public boolean setComposingText(CharSequence text, int newCursorPosition, TextAttribute textAttribute) {
                    composing++;
                    reportWrite();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        return base.setComposingText(text, newCursorPosition, textAttribute);
                    }
                    return base.setComposingText(text, newCursorPosition);
                }

                @Override
                public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                    deletes++;
                    reportWrite();
                    return base.deleteSurroundingText(beforeLength, afterLength);
                }

                @Override
                public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
                    deletes++;
                    reportWrite();
                    return base.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
                }
            };
        }
    }
}
