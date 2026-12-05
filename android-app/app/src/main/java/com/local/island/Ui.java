package com.local.island;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.TextView;

final class Ui {
    static float D = 3f;

    static void init(Context c) { D = c.getResources().getDisplayMetrics().density; }

    static int dp(float v) { return Math.round(v * D); }

    static GradientDrawable rect(int color, float rPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(rPx);
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static void ovalClip(View v) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View vw, Outline o) { o.setOval(0, 0, vw.getWidth(), vw.getHeight()); }
        });
        v.setClipToOutline(true);
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

    static TextView oneLine(Context c, String s, float sp, int color, boolean bold) {
        TextView t = text(c, s, sp, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static void roundClip(View v, final float rPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View vw, Outline o) {
                o.setRoundRect(0, 0, vw.getWidth(), vw.getHeight(), rPx);
            }
        });
        v.setClipToOutline(true);
    }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return h + ":" + (m < 10 ? "0" : "") + m + ":" + (sec < 10 ? "0" : "") + sec;
        return m + ":" + (sec < 10 ? "0" : "") + sec;
    }
}
