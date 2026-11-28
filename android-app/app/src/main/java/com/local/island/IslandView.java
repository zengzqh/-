package com.local.island;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/**
 * 灵动岛本体:纯色圆角容器(轮廓裁剪)。
 * 窗口尺寸只在状态切换时变化一次;只有"变大"时才播放一次平缓的展开动画,收起/切换无动画。
 */
final class IslandView extends FrameLayout {
    private final IslandController ctl;
    private int cw, ch;
    private float rMax;
    private ValueAnimator anim;
    private View content;
    private float downX, downY;
    private boolean swiped;
    private final int slop;
    private final GestureDetector gd;

    IslandView(Context c, final IslandController ctl) {
        super(c);
        this.ctl = ctl;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClickable(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                float r = Math.min(rMax, Math.min(v.getWidth(), v.getHeight()) / 2f);
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        setClipToOutline(true);
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) { ctl.onTap(); return true; }
            @Override public void onLongPress(MotionEvent e) { ctl.onLongPress(); }
        });
    }

    View content() { return content; }

    void setRadius(float r) { rMax = r; invalidateOutline(); }

    private void setSizeNow(int w, int h) {
        cw = w;
        ch = h;
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            setLayoutParams(lp);
        }
        invalidateOutline();
    }

    void transition(final View v, final int tw, final int th, boolean animate) {
        if (anim != null) {
            anim.removeAllListeners();
            anim.removeAllUpdateListeners();
            anim.cancel();
            anim = null;
        }
        removeAllViews();
        content = v;
        addView(v, new LayoutParams(tw, th, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        final int sw = cw, sh = ch;
        if (animate && sw > 0 && (tw > sw || th > sh)) {
            v.setAlpha(0f);
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(300);
            anim.setInterpolator(new DecelerateInterpolator(1.6f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    float f = (float) a.getAnimatedValue();
                    setSizeNow(sw + (int) ((tw - sw) * f), sh + (int) ((th - sh) * f));
                    v.setAlpha(Math.min(1f, f * 1.5f));
                }
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    setSizeNow(tw, th);
                    v.setAlpha(1f);
                    anim = null;
                }
            });
            anim.start();
        } else {
            setSizeNow(tw, th);
        }
    }

    // ───────── 手势:点按 / 长按 / 上滑 ─────────
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) ctl.touchPing();
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                swiped = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!swiped) {
                    float dy = downY - e.getY();
                    float dx = Math.abs(e.getX() - downX);
                    if (dy > slop * 3 && dy > dx * 1.5f) {
                        swiped = true;
                        return true;
                    }
                }
                break;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            swiped = false;
        } else if (a == MotionEvent.ACTION_MOVE && !swiped) {
            float dy = downY - e.getY();
            float dx = Math.abs(e.getX() - downX);
            if (dy > slop * 3 && dy > dx * 1.5f) {
                swiped = true;
                MotionEvent c = MotionEvent.obtain(e);
                c.setAction(MotionEvent.ACTION_CANCEL);
                gd.onTouchEvent(c);   // 取消点按/长按识别
                c.recycle();
            }
        }
        if (swiped) {
            if (a == MotionEvent.ACTION_UP) { swiped = false; ctl.onSwipeUp(); }
            else if (a == MotionEvent.ACTION_CANCEL) swiped = false;
            return true;
        }
        return gd.onTouchEvent(e);
    }
}
