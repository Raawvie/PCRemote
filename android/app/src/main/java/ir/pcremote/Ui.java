package ir.pcremote;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Design system: graphite "control deck" with raised keys and one amber signal colour. */
final class Ui {
    static final int BG = Color.parseColor("#12151C");
    static final int PANEL = Color.parseColor("#1C212C");
    static final int KEY = Color.parseColor("#2B3242");
    static final int KEY_DARK = Color.parseColor("#232938");
    static final int EDGE = Color.parseColor("#0A0C11");
    static final int TEXT = Color.parseColor("#EEF1F6");
    static final int MUTED = Color.parseColor("#8992A6");
    static final int AMBER = Color.parseColor("#FFB224");
    static final int AMBER_EDGE = Color.parseColor("#9C6A0C");
    static final int MINT = Color.parseColor("#3DD6A0");
    static final int RED = Color.parseColor("#FF5D5D");
    static final int CLEAR = Color.parseColor("#00000000");

    private Ui() { }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** A raised key that sinks when pressed. */
    static Drawable keycap(Context c, int face, int edge, int radiusDp) {
        LayerDrawable up = new LayerDrawable(new Drawable[] {round(c, edge, radiusDp), round(c, face, radiusDp)});
        up.setLayerInset(1, 0, 0, 0, dp(c, 3));
        LayerDrawable down = new LayerDrawable(new Drawable[] {round(c, CLEAR, radiusDp), round(c, face, radiusDp)});
        down.setLayerInset(1, 0, dp(c, 2), 0, dp(c, 1));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, down);
        states.addState(new int[] {}, up);
        return states;
    }

    static TextView text(Context c, String s, int size, int color, boolean strong) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (strong) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static ImageView icon(Context c, int res, int color) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setColorFilter(color);
        return i;
    }

    /** A key with an icon above an optional label. */
    static LinearLayout tile(Context c, int iconRes, String label, int face, int content, View.OnClickListener click) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(keycap(c, face, face == AMBER ? AMBER_EDGE : EDGE, 16));
        if (iconRes != 0) t.addView(icon(c, iconRes, content), new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)));
        if (label != null) {
            TextView l = text(c, label, 12, content, true);
            l.setGravity(Gravity.CENTER);
            l.setSingleLine(true);
            t.addView(l);
        }
        t.setContentDescription(label);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (click != null) click.onClick(v);
        });
        return t;
    }

    static Button key(Context c, String text, int face, int content) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(content);
        b.setTextSize(text.length() > 2 ? 11 : 17);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, dp(c, 3));
        b.setBackground(keycap(c, face, face == AMBER ? AMBER_EDGE : EDGE, 8));
        b.setOnClickListener(v -> v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP));
        return b;
    }

    /** Fires once on press, then repeatedly while the view is held. */
    @SuppressLint("ClickableViewAccessibility")
    static void repeat(View view, Runnable action) {
        Runnable loop = new Runnable() {
            public void run() {
                action.run();
                view.postDelayed(this, 70);
            }
        };
        view.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                action.run();
                v.postDelayed(loop, 400);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                v.removeCallbacks(loop);
            }
            return true;
        });
    }

    static LinearLayout.LayoutParams weighted(Context c, float weight, int heightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(c, heightDp), weight);
        p.setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        return p;
    }
}
