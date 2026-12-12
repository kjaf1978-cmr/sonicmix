package de.jules.sonicmix;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.IntConsumer;

/** Small helpers to build the (code-only) user interface. */
final class Ui {
    static final int BG = 0xFF0E1116;
    static final int CARD = 0xFF171B22;
    static final int CARD2 = 0xFF222833;
    static final int ACCENT = 0xFF22D3EE;
    static final int ACCENT2 = 0xFFF472B6;
    static final int DECK_A = 0xFF38BDF8;
    static final int DECK_B = 0xFFFB923C;
    static final int TEXT = 0xFFE6EDF3;
    static final int MUTED = 0xFF8B98A5;
    static final int WARN = 0xFFFBBF24;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView title(Context c, String s) {
        TextView t = text(c, s, 15, ACCENT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(c, 4), 0, dp(c, 4));
        return t;
    }

    static Button btn(Context c, String s, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(TEXT);
        b.setBackground(round(CARD2, dp(c, 10)));
        b.setMinHeight(0);
        b.setMinimumHeight(dp(c, 42));
        b.setMinWidth(0);
        b.setMinimumWidth(dp(c, 40));
        b.setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6));
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    static void highlight(Context c, Button b, boolean on, int color) {
        b.setBackground(round(on ? color : CARD2, dp(c, 10)));
        b.setTextColor(on ? 0xFF0B0E13 : TEXT);
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = col(c);
        l.setBackground(round(CARD, dp(c, 14)));
        int p = dp(c, 12);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 6), 0, dp(c, 6));
        l.setLayoutParams(lp);
        return l;
    }

    /** Adds a view to a row with equal weight. */
    static <T extends View> T addW(LinearLayout row, T v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        int m = dp(row.getContext(), 3);
        lp.setMargins(m, m, m, m);
        row.addView(v, lp);
        return v;
    }

    static SeekBar seek(Context c, int max, int value, int color, IntConsumer onUser) {
        SeekBar s = new SeekBar(c);
        s.setMax(max);
        s.setProgress(value);
        s.setProgressTintList(ColorStateList.valueOf(color));
        s.setThumbTintList(ColorStateList.valueOf(color));
        s.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && onUser != null) onUser.accept(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        return s;
    }

    static String time(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long h = s / 3600;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, (s / 60) % 60, s % 60);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
