package io.github.zyd93.enormeer;

import android.content.Context;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/**
 * An invisible view the soft keyboard types into while an egui text field has focus.
 * NativeActivity has no text input of its own beyond plain key presses, which leave
 * out most languages, accents and gesture typing. Committed text goes to the app as
 * text; a word still being composed is shown as typed and replaced as it changes.
 */
public class KeyboardView extends View {
    private String composing = "";

    public KeyboardView(Context context) {
        super(context);
        // Focusable only while a text field wants it (MainActivity.showKeyboard): Android
        // opens the keyboard by itself for a text view that has focus as the app starts.
        setFocusable(false);
    }

    void reset() {
        composing = "";
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    private void replaceComposing(CharSequence text) {
        for (int i = 0; i < composing.codePointCount(0, composing.length()); i++) Bridge.nativeKey(0);
        composing = "";
        if (text != null && text.length() > 0) Bridge.nativeText(text.toString());
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
        outAttrs.imeOptions = EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        return new BaseInputConnection(this, false) {
            @Override
            public boolean commitText(CharSequence text, int newCursorPosition) {
                replaceComposing(text);
                return true;
            }

            @Override
            public boolean setComposingText(CharSequence text, int newCursorPosition) {
                replaceComposing(text);
                composing = text == null ? "" : text.toString();
                return true;
            }

            @Override
            public boolean finishComposingText() {
                composing = "";
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                if (!composing.isEmpty()) {
                    composing = "";
                }
                for (int i = 0; i < beforeLength; i++) Bridge.nativeKey(0);
                for (int i = 0; i < afterLength; i++) Bridge.nativeKey(2);
                return true;
            }

            @Override
            public boolean performEditorAction(int actionCode) {
                composing = "";
                Bridge.nativeKey(1);
                return true;
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
                switch (event.getKeyCode()) {
                    case KeyEvent.KEYCODE_DEL: Bridge.nativeKey(0); return true;
                    case KeyEvent.KEYCODE_ENTER: Bridge.nativeKey(1); return true;
                    case KeyEvent.KEYCODE_FORWARD_DEL: Bridge.nativeKey(2); return true;
                    default:
                        int c = event.getUnicodeChar();
                        if (c != 0) Bridge.nativeText(new String(Character.toChars(c)));
                        return true;
                }
            }
        };
    }
}
