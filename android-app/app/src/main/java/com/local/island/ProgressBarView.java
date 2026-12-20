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

    private float startX, startF;
    private boolean moved;

    /**
     * 只有"拖动"才会改变(相对拖动,和 iOS 一样从当前位置开始);
     * 单纯点一下不做任何事,避免误触导致跳进度 / 音量突变,不影响正在播放的内容。
     */
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!seekable) return false;
        int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
        float w = Math.max(1, getWidth());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                startX = e.getX();
                startF = f;
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - startX;
                if (!moved && Math.abs(dx) > slop) { moved = true; dragging = true; startX = e.getX(); dx = 0; }
                if (moved) {
                    f = Math.max(0f, Math.min(1f, startF + dx / w));
                    invalidate();
                    if (live && seek != null) seek.onSeek(f);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (moved && seek != null) seek.onSeek(f);
                moved = false;
                dragging = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (moved) f = startF;
                moved = false;
                dragging = false;
                invalidate();
                return true;
        }
        return true;
    }
}
