package com.oneos.j8.diagnostic;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Shared view builders. One place for the palette and spacing so the dashboard
 * and the device screen cannot drift apart.
 */
public final class Ui {

    public static final int BG = 0xFF0F131A;
    public static final int CARD = 0xFF171C25;
    public static final int LINE = 0xFF242B36;
    public static final int TEXT = 0xFFE8ECF3;
    public static final int MUTED = 0xFF98A2B3;
    public static final int OK = 0xFF34D399;
    public static final int WARN = 0xFFFBBF24;
    public static final int BAD = 0xFFF87171;
    public static final int UNK = 0xFF93A4C0;
    public static final int ACCENT = 0xFF5B8DEF;

    private final Activity a;

    public Ui(Activity activity) {
        this.a = activity;
    }

    public int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                a.getResources().getDisplayMetrics());
    }

    public TextView text(String s, int sp, int color, int style) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", style));
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    /** Overload for a specific Typeface, e.g. monospace for logs. */
    public TextView text(String s, int sp, int color, Typeface face) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    public TextView title(String s) {
        return text(s, 24, TEXT, Typeface.BOLD);
    }

    public TextView sectionTitle(String s) {
        TextView t = text(s, 11, ACCENT, Typeface.BOLD);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    public LinearLayout card() {
        return card(CARD, 0);
    }

    public LinearLayout card(int color, int strokeColor) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        if (strokeColor != 0) {
            bg.setStroke(dp(1), strokeColor);
        }
        box.setBackground(bg);
        int p = dp(15);
        box.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        box.setLayoutParams(lp);
        return box;
    }

    public View divider() {
        View v = new View(a);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
        return v;
    }

    /** A pill-shaped state badge, e.g. BLOCKED. */
    public TextView pill(String label, int color) {
        TextView t = text(label, 10, color, Typeface.BOLD);
        t.setLetterSpacing(0.06f);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(withAlpha(color, 0x24));
        bg.setCornerRadius(dp(999));
        t.setBackground(bg);
        t.setPadding(dp(8), dp(3), dp(8), dp(3));
        return t;
    }

    public void row(LinearLayout parent, String key, String value) {
        row(parent, key, value, 0);
    }

    public void row(LinearLayout parent, String key, String value, int valueColor) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(4), 0, dp(4));
        TextView k = text(key, 12, MUTED, Typeface.NORMAL);
        k.setWidth(dp(122));
        r.addView(k);
        TextView v = text(value, 12, valueColor == 0 ? TEXT : valueColor, Typeface.NORMAL);
        r.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
    }

    public int colorFor(Gate.State s) {
        if (s == Gate.State.VERIFIED) {
            return OK;
        }
        if (s == Gate.State.CAUTION) {
            return WARN;
        }
        if (s == Gate.State.BLOCKED) {
            return BAD;
        }
        return UNK;
    }

    public int colorForVerdict(String verdict) {
        if ("NOT PORTABLE".equals(verdict)) {
            return BAD;
        }
        if ("CONDITIONAL".equals(verdict)) {
            return WARN;
        }
        return OK;
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
