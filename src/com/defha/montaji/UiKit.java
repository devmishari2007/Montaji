package com.defha.montaji;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Small view factories for the programmatic editor UI. */
public final class UiKit {
    private UiKit() {}

    public static final int BG = 0xFF0D0D13;
    public static final int SURFACE = 0xFF17171F;
    public static final int SURFACE2 = 0xFF23232F;
    public static final int SHEET = 0xFF1B1B26;
    public static final int DIVIDER = 0xFF262633;
    public static final int ACCENT_SOFT = 0xFF2A2145;
    public static final int ACCENT = 0xFF8B5CF6;
    public static final int CYAN = 0xFF22D3EE;
    public static final int TEXT = 0xFFF5F5F7;
    public static final int MUTED = 0xFF8E8EA3;
    public static final int DANGER = 0xFFF87171;
    public static final int GREEN = 0xFF34D399;
    public static final int YELLOW = 0xFFFFD60A;

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources()
                .getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int color, float radiusDp,
            Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundedStroke(int color,
            int strokeColor, float radiusDp, Context c) {
        GradientDrawable d = rounded(color, radiusDp, c);
        d.setStroke(dp(c, 1.5f), strokeColor);
        return d;
    }

    public static TextView text(Context c, String s, float sp,
            int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static Button button(Context c, String s, int bg,
            int fg) {
        Button b = new Button(c);
        b.setText(s);
        b.setTextSize(13.5f);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setAllCaps(false);
        b.setBackground(rounded(bg, 10, c));
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setMinimumHeight(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setIncludeFontPadding(false);
        b.setPadding(dp(c, 16), dp(c, 9), dp(c, 16), dp(c, 9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        b.setLayoutParams(lp);
        ripple(b, 10);
        return b;
    }

    public static Button chip(Context c, String s, boolean selected) {
        Button b = button(c, s, selected ? ACCENT : SURFACE2,
                selected ? Color.WHITE : TEXT);
        b.setTextSize(12.5f);
        b.setBackground(rounded(selected ? ACCENT : SURFACE2,
                16, c));
        b.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        return b;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public interface SliderListener {
        void onValue(float value, boolean fromUser);
    }

    /** Label + value + slider row. value in [min,max]. */
    public static View slider(Context c, String label, float min,
            float max, float value, final String format,
            final SliderListener listener) {
        LinearLayout box = column(c);
        LinearLayout head = row(c);
        TextView lab = text(c, label, 12.5f, MUTED, false);
        final TextView val = text(c,
                String.format(java.util.Locale.US, format, value),
                12.5f, TEXT, true);
        head.addView(lab, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(val);
        box.addView(head);
        SeekBar bar = new SeekBar(c);
        bar.setMax(1000);
        bar.setPadding(dp(c, 2), dp(c, 6), dp(c, 2), dp(c, 6));
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            bar.setProgressTintList(
                    android.content.res.ColorStateList
                            .valueOf(ACCENT));
            bar.setProgressBackgroundTintList(
                    android.content.res.ColorStateList
                            .valueOf(SURFACE2));
            bar.setThumbTintList(
                    android.content.res.ColorStateList
                            .valueOf(Color.WHITE));
        }
        bar.setProgress(Math.round((value - min) / (max - min)
                * 1000));
        bar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar sb,
                            int progress, boolean fromUser) {
                        float v = min + (max - min) * progress / 1000f;
                        val.setText(String.format(
                                java.util.Locale.US, format, v));
                        if (listener != null) {
                            listener.onValue(v, fromUser);
                        }
                    }
                    @Override public void onStartTrackingTouch(
                            SeekBar sb) {}
                    @Override public void onStopTrackingTouch(
                            SeekBar sb) {}
                });
        box.addView(bar);
        box.setPadding(dp(c, 4), dp(c, 5), dp(c, 4), dp(c, 1));
        return box;
    }

    public static View sectionTitle(Context c, String s) {
        TextView t = text(c, s, 13, MUTED, true);
        t.setPadding(dp(c, 4), dp(c, 14), dp(c, 4), dp(c, 6));
        return t;
    }

    public static View hint(Context c, String s) {
        TextView t = text(c, s, 11.5f, MUTED, false);
        t.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 6));
        t.setLineSpacing(0, 1.3f);
        return t;
    }

    public static GradientDrawable gradient(int[] colors,
            float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(c, 4), dp(c, 8), dp(c, 4), dp(c, 2));
        v.setLayoutParams(lp);
        return v;
    }

    /** Press ripple overlay for interactive views. */
    public static void ripple(View v, float radiusDp) {
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(v.getContext(), radiusDp));
            android.graphics.drawable.RippleDrawable ripple =
                    new android.graphics.drawable.RippleDrawable(
                            android.content.res.ColorStateList
                                    .valueOf(0x33FFFFFF),
                            null, mask);
            v.setForeground(ripple);
        }
    }

    public static android.widget.HorizontalScrollView chipRow(
            Context c, View... chips) {
        LinearLayout row = row(c);
        for (View chip : chips) row.addView(chip);
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }
}
