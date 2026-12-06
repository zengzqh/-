package com.local.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** 媒体进度条:可拖动跳转,无动画 */
final class ProgressBarView extends View {
    interface Seek { void onSeek(float fraction); }

    private float f;
    boolean seekable;
    /** 拖动过程中实时回调(音量条用) */
    boolean live;
    private boolean dragging;
    Seek seek;
    private final int fg;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    ProgressBarView(Context c, int fg) {
        super(c);
        this.fg = fg;
    }

    void setFraction(float v) {
        if (dragging) return;
        v = Math.max(0f, Math.min(1f, v));
        if (v != f) { f = v; invalidate(); }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float th = Ui.dp(dragging ? 7 : 4);
        float top = (h - th) / 2f;
        p.setColor(Ui.alpha(fg, 70));
        r.set(0, top, w, top + th);
        c.drawRoundRect(r, th / 2, th / 2, p);
        if (f > 0f) {
            p.setColor(fg);
            r.set(0, top, Math.max(th, w * f), top + th);
            c.drawRoundRect(r, th / 2, th / 2, p);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!seekable) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                f = Math.max(0f, Math.min(1f, e.getX() / getWidth()));
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                f = Math.max(0f, Math.min(1f, e.getX() / getWidth()));
                invalidate();
                if (live && seek != null) seek.onSeek(f);
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false;
                f = Math.max(0f, Math.min(1f, e.getX() / getWidth()));
                invalidate();
                if (seek != null) seek.onSeek(f);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                return true;
        }
        return true;
    }
}
