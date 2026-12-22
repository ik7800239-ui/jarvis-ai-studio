package com.auto2d.studio;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reusable fancy modern Studio UI component builders (cards, gradient hero buttons, badges, sidebar rows).
 */
public class UiKit {

    public static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable roundRect(int fill, int strokeColor, int strokeDp, int radiusDp, Context ctx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0) gd.setStroke(dp(ctx, strokeDp), strokeColor);
        return gd;
    }

    public static GradientDrawable gradientRect(int c1, int c2, int radiusDp, Context ctx) {
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        gd.setCornerRadius(dp(ctx, radiusDp));
        return gd;
    }

    public static GradientDrawable gradientStrokeCard(int fill, int strokeC1, int radiusDp, Context ctx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(dp(ctx, 1), strokeC1);
        return gd;
    }

    public static LinearLayout makeCard(Context ctx, int bgColor, int borderColor) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(gradientStrokeCard(bgColor, borderColor, 20, ctx));
        int p = dp(ctx, 16);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(ctx, 14);
        card.setLayoutParams(lp);
        card.setElevation(dp(ctx, 4));
        return card;
    }

    public static TextView makeSectionHeader(Context ctx, String title, String subtitle) {
        TextView tv = new TextView(ctx);
        tv.setText(title + (subtitle != null && !subtitle.isEmpty() ? "\n" + subtitle : ""));
        tv.setTextColor(Color.parseColor("#F8FAFC"));
        tv.setTextSize(17);
        tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tv.setPadding(0, 0, 0, dp(ctx, 8));
        return tv;
    }

    public static TextView makeLabel(Context ctx, String txt, int color, float sp, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(txt);
        tv.setTextColor(color);
        tv.setTextSize(sp);
        if (bold) tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        return tv;
    }

    public static TextView makeBadge(Context ctx, String txt, boolean active) {
        TextView tv = new TextView(ctx);
        tv.setText(txt);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tv.setTextColor(active ? Color.parseColor("#6EE7B7") : Color.parseColor("#CBD5E1"));
        tv.setBackground(roundRect(
            active ? Color.parseColor("#064E3B") : Color.parseColor("#1E293B"),
            active ? Color.parseColor("#10B981") : Color.parseColor("#334155"),
            1, 99, ctx
        ));
        tv.setPadding(dp(ctx, 12), dp(ctx, 5), dp(ctx, 12), dp(ctx, 5));
        return tv;
    }

    /**
     * Big, fancy, tactile gradient button with generous touch area.
     */
    public static Button makeBigGradientButton(Context ctx, String label, int c1, int c2, View.OnClickListener onClick) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        b.setBackground(gradientRect(c1, c2, 16, ctx));
        b.setMinimumHeight(dp(ctx, 56));
        b.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 14));
        b.setElevation(dp(ctx, 6));
        b.setOnClickListener(onClick);
        return b;
    }

    public static Button makePillButton(Context ctx, String label, int fill, int border, int textColor, View.OnClickListener onClick) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(14);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        b.setBackground(roundRect(fill, border, 1, 14, ctx));
        b.setMinimumHeight(dp(ctx, 46));
        b.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
        b.setOnClickListener(onClick);
        return b;
    }

    public static EditText makeInput(Context ctx, String hint, String value) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setText(value);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(Color.parseColor("#64748B"));
        et.setTextSize(14);
        et.setBackground(roundRect(Color.parseColor("#0B1120"), Color.parseColor("#2B3B5C"), 1, 12, ctx));
        et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(ctx, 10);
        et.setLayoutParams(lp);
        return et;
    }

    public static LinearLayout makeSidebarItem(Context ctx, String icon, String title, String desc, boolean selected, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundRect(
            selected ? Color.parseColor("#1E2942") : Color.TRANSPARENT,
            selected ? Color.parseColor("#06B6D4") : Color.TRANSPARENT,
            selected ? 1 : 0, 14, ctx
        ));
        int p = dp(ctx, 13);
        row.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(ctx, 8);
        row.setLayoutParams(lp);
        row.setOnClickListener(onClick);

        TextView ic = new TextView(ctx);
        ic.setText(icon);
        ic.setTextSize(20);
        ic.setPadding(0, 0, dp(ctx, 12), 0);
        row.addView(ic);

        LinearLayout txtCol = new LinearLayout(ctx);
        txtCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = makeLabel(ctx, title, selected ? Color.WHITE : Color.parseColor("#CBD5E1"), 15, true);
        TextView d = makeLabel(ctx, desc, Color.parseColor("#94A3B8"), 11, false);
        txtCol.addView(t);
        txtCol.addView(d);
        row.addView(txtCol);
        return row;
    }
}
