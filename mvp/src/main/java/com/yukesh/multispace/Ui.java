package com.yukesh.multispace;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers so the screen can be built without any UI library. */
final class Ui {
    static final int BRAND = 0xFF4F46E5;
    static final int BACKGROUND = 0xFFF4F4F8;
    static final int TEXT = 0xFF18181B;
    static final int MUTED = 0xFF71717A;

    static int dp(Context c, int value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String value, int sp, int color, boolean bold) {
        TextView view = new TextView(c);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    static RippleDrawable rounded(Context c, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(c, radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33808080), shape, null);
    }

    /** Icon, title and subtitle in one row. Tags: the ImageView and two TextViews. */
    static final class Row extends LinearLayout {
        final ImageView icon;
        final TextView title;
        final TextView subtitle;

        Row(Context c, boolean card) {
            super(c);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
            if (card) setBackground(rounded(c, 0xFFFFFFFF, 16));

            icon = new ImageView(c);
            addView(icon, new LayoutParams(dp(c, 44), dp(c, 44)));

            LinearLayout texts = new LinearLayout(c);
            texts.setOrientation(VERTICAL);
            texts.setPadding(dp(c, 14), 0, 0, 0);
            title = text(c, "", 16, TEXT, true);
            subtitle = text(c, "", 13, MUTED, false);
            texts.addView(title);
            texts.addView(subtitle);
            addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }

        void show(android.graphics.drawable.Drawable image, String name, String detail) {
            icon.setImageDrawable(image);
            title.setText(name);
            subtitle.setText(detail);
            subtitle.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }
}
