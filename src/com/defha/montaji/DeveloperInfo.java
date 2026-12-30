package com.defha.montaji;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * «معلوماتي» — developer credits and public contact links (Dev Mishari).
 * Brand icons are Simple Icons marks (CC0-1.0) as vector drawables;
 * the brands belong to their owners and no affiliation is claimed.
 * Links open only when the user taps a row.
 */
public final class DeveloperInfo {
    private DeveloperInfo() {}

    // label, subtitle ("" = name only), url, icon resource
    private static final Object[][] LINKS = {
        {"واتساب", "", "https://wa.me/967784419191",
            R.drawable.ic_social_whatsapp},
        {"تيليغرام", "@TheLoneSpider", "https://t.me/TheLoneSpider",
            R.drawable.ic_social_telegram},
        {"إنستغرام", "@dev_mishari", "https://instagram.com/dev_mishari",
            R.drawable.ic_social_instagram},
        {"قناة تيليغرام", "TheLoneSpiderDev",
            "https://t.me/TheLoneSpiderDev", R.drawable.ic_social_telegram},
        {"يوتيوب", "@thelonespiderdev",
            "https://youtube.com/@thelonespiderdev",
            R.drawable.ic_social_youtube},
        {"GitHub", "devmishari2007/Montaji",
            "https://github.com/devmishari2007/Montaji",
            R.drawable.ic_social_github},
    };

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static void show(final Context ctx, int accent, int textColor,
            int subColor, int cardColor) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(ctx, 20), dp(ctx, 18), dp(ctx, 20), dp(ctx, 10));

        TextView name = new TextView(ctx);
        name.setText("Dev Mishari");
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        name.setTextColor(textColor);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(name);

        TextView sub = new TextView(ctx);
        sub.setText("المطوّر والتواصل — اضغط أي وسيلة لفتحها");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(subColor);
        sub.setPadding(0, dp(ctx, 2), 0, dp(ctx, 12));
        root.addView(sub);

        for (Object[] link : LINKS) {
            final String url = (String) link[2];
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(ctx, 12), dp(ctx, 9), dp(ctx, 12), dp(ctx, 9));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(cardColor);
            bg.setCornerRadius(dp(ctx, 16));
            row.setBackground(bg);
            row.setClickable(true);
            row.setFocusable(true);

            ImageView icon = new ImageView(ctx);
            icon.setImageResource((Integer) link[3]);
            row.addView(icon, new LinearLayout.LayoutParams(
                    dp(ctx, 42), dp(ctx, 42)));

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(ctx, 12), 0, dp(ctx, 8), 0);
            TextView label = new TextView(ctx);
            label.setText((String) link[0]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            label.setTextColor(textColor);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(label);
            String subtitle = (String) link[1];
            if (!subtitle.isEmpty()) {
                TextView st = new TextView(ctx);
                st.setText(subtitle);
                st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                st.setTextColor(accent);
                st.setTextDirection(View.TEXT_DIRECTION_LTR);
                st.setGravity(Gravity.START);
                col.addView(st);
            }
            row.addView(col, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            row.setOnClickListener(v -> {
                try {
                    ctx.startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(ctx, url, Toast.LENGTH_LONG).show();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, dp(ctx, 8));
            root.addView(row, lp);
        }

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(root);
        new AlertDialog.Builder(ctx)
                .setTitle("معلوماتي")
                .setView(scroll)
                .setPositiveButton("تم", null)
                .show();
    }
}
