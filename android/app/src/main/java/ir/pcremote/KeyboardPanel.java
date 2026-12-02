package ir.pcremote;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Pair;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Two keyboards: a full PC layout, and the phone's own keyboard (any language). */
public class KeyboardPanel extends LinearLayout {
    private static final String PAD = "    ";   // lets backspace work on an "empty" box
    private final RemoteClient client;
    private final List<Pair<String, Button>> modButtons = new ArrayList<>();
    private final List<String> activeMods = new ArrayList<>();
    private final List<Button> letters = new ArrayList<>();
    private EditText input;
    private String last = PAD;
    private boolean resetting;

    public KeyboardPanel(Context context, RemoteClient client) {
        super(context);
        this.client = client;
        setOrientation(VERTICAL);
        buildPhoneInput();
        buildPcKeys();
    }

    private void buildPhoneInput() {
        input = new EditText(getContext());
        input.setHint("Type with the phone keyboard");
        input.setTextSize(14);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.MUTED);
        input.setBackground(Ui.round(getContext(), Ui.PANEL, 12));
        input.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setText(PAD);
        input.setSelection(PAD.length());
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) {
                if (resetting) return;
                String now = e.toString();
                int p = 0, max = Math.min(now.length(), last.length());
                while (p < max && now.charAt(p) == last.charAt(p)) p++;
                if (p > 0 && p < last.length() && Character.isLowSurrogate(last.charAt(p))) p--;
                int removed = last.codePointCount(p, last.length());
                for (int i = 0; i < removed; i++) client.key("backspace", activeMods);
                String added = now.substring(p);
                last = now;
                if (!added.isEmpty()) typeText(added);
                if (now.length() < 2) post(KeyboardPanel.this::resetInput);
            }
        });
        input.setOnEditorActionListener((v, id, event) -> {
            if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) {
                press("enter");
                resetInput();
            }
            return true;
        });
        LinearLayout bar = new LinearLayout(getContext());
        bar.addView(input, Ui.weighted(getContext(), 3, 40));
        LinearLayout show = Ui.tile(getContext(), 0, "Phone keyboard", Ui.AMBER, Ui.BG, v -> {
            input.requestFocus();
            input.setSelection(input.length());
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        bar.addView(show, Ui.weighted(getContext(), 1, 40));
        addView(bar);
    }

    private void resetInput() {
        resetting = true;
        input.setText(PAD);
        input.setSelection(PAD.length());
        last = PAD;
        resetting = false;
    }

    private void typeText(String s) {
        // With Ctrl/Alt/Win active, a single letter is a shortcut, not text.
        if (!activeMods.isEmpty() && s.length() == 1 && s.matches("[A-Za-z0-9]")) press(s.toLowerCase());
        else client.text(s);
    }

    /** Landscape PC layout. Each entry is "key[:label[:width]]"; "@" marks a sticky modifier. */
    private void buildPcKeys() {
        String[][] rows = {
            {"esc:Esc", "f1:F1", "f2:F2", "f3:F3", "f4:F4", "f5:F5", "f6:F6", "f7:F7", "f8:F8", "f9:F9",
                "f10:F10", "f11:F11", "f12:F12", "printscreen:PrtSc", "insert:Ins", "delete:Del"},
            {"`", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "-", "=", "backspace:⌫:1.5", "home:Home"},
            {"tab:Tab:1.5", "q", "w", "e", "r", "t", "y", "u", "i", "o", "p", "[", "]", "\\", "pageup:PgUp"},
            {"capslock:Caps:1.8", "a", "s", "d", "f", "g", "h", "j", "k", "l", ";", "'", "enter:Enter:1.7",
                "pagedown:PgDn"},
            {"@shift:⇧ Shift:2.3", "z", "x", "c", "v", "b", "n", "m", ",", ".", "/", "@shift:⇧:1.2",
                "up:↑", "end:End"},
            {"@ctrl:Ctrl:1.5", "@win:Win:1.3", "@alt:Alt:1.3", "space:Space:7.1", "@ctrl:Ctrl:1.3",
                "left:←", "down:↓", "right:→"},
        };
        for (String[] row : rows) {
            LinearLayout line = new LinearLayout(getContext());
            line.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (String spec : row) {
                boolean mod = spec.startsWith("@");
                String[] parts = (mod ? spec.substring(1) : spec).split(":");
                String key = parts[0];
                String label = parts.length > 1 ? parts[1] : key;
                float weight = parts.length > 2 ? Float.parseFloat(parts[2]) : 1f;
                boolean plain = key.length() == 1 || key.equals("space");
                int face = key.equals("enter") ? Ui.AMBER : plain ? Ui.KEY : Ui.KEY_DARK;
                Button b = Ui.key(getContext(), label, face, key.equals("enter") ? Ui.BG : Ui.TEXT);
                if (mod) {
                    modButtons.add(new Pair<>(key, b));
                    b.setOnClickListener(v -> toggle(key));
                    // Win alone opens the Start menu: long-press the Win key.
                    if (key.equals("win")) b.setOnLongClickListener(v -> {
                        client.key("win", new ArrayList<>());
                        return true;
                    });
                } else if (key.equals("backspace") || key.equals("delete") || key.equals("left")
                        || key.equals("right") || key.equals("up") || key.equals("down")) {
                    Ui.repeat(b, () -> press(key));
                } else {
                    b.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        press(key);
                    });
                }
                if (key.length() == 1 && Character.isLetter(key.charAt(0))) letters.add(b);
                LayoutParams p = new LayoutParams(0, LayoutParams.MATCH_PARENT, weight);
                int gap = Ui.dp(getContext(), 2.5f);
                p.setMargins(gap, gap, gap, gap);
                line.addView(b, p);
            }
            addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        }
    }

    private void toggle(String mod) {
        if (!activeMods.remove(mod)) activeMods.add(mod);
        refreshMods();
    }

    private void refreshMods() {
        for (Pair<String, Button> m : modButtons) {
            boolean on = activeMods.contains(m.first);
            m.second.setBackground(Ui.keycap(getContext(), on ? Ui.AMBER : Ui.KEY_DARK,
                    on ? Ui.AMBER_EDGE : Ui.EDGE, 8));
            m.second.setTextColor(on ? Ui.BG : Ui.TEXT);
        }
        boolean upper = activeMods.contains("shift");
        for (Button b : letters) {
            String t = b.getText().toString();
            b.setText(upper ? t.toUpperCase(Locale.ROOT) : t.toLowerCase(Locale.ROOT));
        }
    }

    /** Modifiers are "sticky": they apply to the next key, then switch off. */
    private void press(String key) {
        client.key(key, new ArrayList<>(activeMods));
        if (!activeMods.isEmpty()) {
            activeMods.clear();
            refreshMods();
        }
    }
}
