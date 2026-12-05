package com.local.island;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/**
 * 灵动岛本体:纯色圆角容器(轮廓裁剪)。
 * 动画:展开/收起都用 iOS 风格的弹性缓动(只在状态切换时播放一次,无常驻动画)。
 * 手势:
 *  - 点按 / 长按 / 上滑收起 / 下滑展开
 *  - 左右滑:消去当前通知(跟手滑出);紧凑态时暂时隐藏该活动;其他展开态收起
 *  - 展开通知且有多条消息时,在消息底部区域左右滑 = 切换消息(左滑看更早的,右滑看更新的)
 */
final class IslandView extends FrameLayout {
    private static final int G_NONE = 0, G_UP = 1, G_DOWN = 2, G_DISMISS = 3, G_SWITCH = 4;
    /** iOS 常用的弹性曲线近似(快速起步、柔和停止,无回弹) */
    private static final PathInterpolator SPRING = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final IslandController ctl;
    private int cw, ch;
    private float rMax;
    private ValueAnimator anim;
    private View content;
    private float downX, downY;
    private int gesture;
    private boolean bottomZone, flying;
    private int pendingSlide;
    private VelocityTracker vt;
    private final int slop, minFling;
    private final GestureDetector gd;

    IslandView(Context c, final IslandController ctl) {
        super(c);
        this.ctl = ctl;
        ViewConfiguration vc = ViewConfiguration.get(c);
        slop = vc.getScaledTouchSlop();
        minFling = Math.max(vc.getScaledMinimumFlingVelocity() * 4, Ui.dp(500));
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
    int curW() { return cw; }
    int curH() { return ch; }
    boolean busy() { return gesture != G_NONE || flying; }

    void setRadius(float r) { rMax = r; invalidateOutline(); }

    /** 下一次 transition 的新内容从哪侧滑入:+1 右侧滑入(看更早的),-1 左侧滑入 */
    void slideNext(int dir) { pendingSlide = dir; }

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

    void setGravityStart(boolean start) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        int g = Gravity.TOP | (start ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        if (lp.gravity != g) {
            lp.gravity = g;
            setLayoutParams(lp);
        }
    }

    /**
     * 切换内容并动画到目标尺寸。
     * @param end 动画结束(或无动画时立即)执行;用于"收起"时动画结束后再缩小窗口
     */
    void transition(final View v, final int tw, final int th, boolean animate, final Runnable end) {
        if (anim != null) {
            anim.removeAllListeners();
            anim.removeAllUpdateListeners();
            anim.cancel();
            anim = null;
        }
        if (!flying) {
            animate().cancel();
            setTranslationX(0f);
            setAlpha(1f);
        }
        removeAllViews();
        content = v;
        addView(v, new LayoutParams(tw, th, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        final int slide = pendingSlide;
        pendingSlide = 0;
        if (slide != 0) {
            v.setTranslationX(slide * tw * 0.35f);
            v.setAlpha(0f);
            v.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(SPRING).start();
        }
        final int sw = cw, sh = ch;
        if (animate && sw > 0 && (tw != sw || th != sh)) {
            final boolean grow = tw >= sw && th >= sh;
            if (slide == 0) v.setAlpha(0f);
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(grow ? 420 : 320);
            anim.setInterpolator(grow ? SPRING : new DecelerateInterpolator(1.8f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    float f = (float) a.getAnimatedValue();
                    setSizeNow(sw + Math.round((tw - sw) * f), sh + Math.round((th - sh) * f));
                    if (slide == 0) v.setAlpha(Math.min(1f, Math.max(0f, (f - (grow ? 0.15f : 0.35f)) * 1.8f)));
                }
            });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    setSizeNow(tw, th);
                    if (slide == 0) v.setAlpha(1f);
                    anim = null;
                    if (end != null) end.run();
                }
            });
            anim.start();
        } else {
            setSizeNow(tw, th);
            if (end != null) end.run();
        }
    }

    // ═════════════ 手势 ═════════════
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            if (vt != null) vt.recycle();
            vt = VelocityTracker.obtain();
            ctl.touchDown();
        }
        if (vt != null) {
            MotionEvent raw = MotionEvent.obtain(e);
            raw.setLocation(e.getRawX(), e.getRawY());   // 视图会跟手平移,用屏幕坐标计算速度
            vt.addMovement(raw);
            raw.recycle();
        }
        boolean r = super.dispatchTouchEvent(e);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) ctl.touchUp();
        return r;
    }

    private void begin(MotionEvent e) {
        downX = e.getRawX();
        downY = e.getRawY();
        gesture = G_NONE;
        float zone = Math.max(Ui.dp(44), getHeight() * 0.3f);
        bottomZone = e.getY() >= getHeight() - zone;
    }

    private int detect(MotionEvent e) {
        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
        float ax = Math.abs(dx), ay = Math.abs(dy);
        if (-dy > slop * 3 && ay > ax * 1.5f) return G_UP;
        if (dy > slop * 3 && ay > ax * 1.5f && ctl.canSwipeDown()) return G_DOWN;
        if (ax > slop * 2 && ax > ay * 1.3f && ctl.canSwipeH()) {
            return (bottomZone && ctl.canSwitch()) ? G_SWITCH : G_DISMISS;
        }
        return G_NONE;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (flying) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                begin(e);
                break;
            case MotionEvent.ACTION_MOVE:
                if (gesture == G_NONE) {
                    gesture = detect(e);
                    if (gesture != G_NONE) return true;
                }
                break;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (flying) return true;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            begin(e);
        } else if (a == MotionEvent.ACTION_MOVE && gesture == G_NONE) {
            gesture = detect(e);
            if (gesture != G_NONE) {
                MotionEvent c = MotionEvent.obtain(e);
                c.setAction(MotionEvent.ACTION_CANCEL);
                gd.onTouchEvent(c);   // 取消点按/长按识别
                c.recycle();
            }
        }
        if (gesture != G_NONE) {
            handleGesture(e, a);
            return true;
        }
        return gd.onTouchEvent(e);
    }

    private void handleGesture(MotionEvent e, int a) {
        float dx = e.getRawX() - downX;
        int w = Math.max(1, getWidth());
        if (a == MotionEvent.ACTION_MOVE) {
            if (gesture == G_DISMISS) {
                setTranslationX(dx);
                setAlpha(Math.max(0.25f, 1f - Math.abs(dx) / (w * 1.1f)));
            } else if (gesture == G_SWITCH && content != null) {
                int dir = dx < 0 ? 1 : -1;
                float k = ctl.hasPage(dir) ? 0.55f : 0.18f;   // 到头了给阻尼感
                content.setTranslationX(dx * k);
                content.setAlpha(1f - Math.min(0.6f, Math.abs(dx * k) / w));
            }
            return;
        }
        if (a != MotionEvent.ACTION_UP && a != MotionEvent.ACTION_CANCEL) return;
        int g = gesture;
        gesture = G_NONE;
        float vx = 0;
        if (vt != null) {
            vt.computeCurrentVelocity(1000);
            vx = vt.getXVelocity();
        }
        boolean up = a == MotionEvent.ACTION_UP;
        switch (g) {
            case G_UP:
                if (up) ctl.onSwipeUp();
                break;
            case G_DOWN:
                if (up) ctl.onSwipeDown();
                break;
            case G_DISMISS: {
                boolean fling = Math.abs(vx) > minFling && Math.signum(vx) == Math.signum(dx);
                if (up && (Math.abs(dx) > w * 0.28f || fling)) flyOut(dx > 0 ? 1 : -1);
                else springBack();
                break;
            }
            case G_SWITCH: {
                int dir = dx < 0 ? 1 : -1;
                boolean go = up && (Math.abs(dx) > Ui.dp(44) || (Math.abs(vx) > minFling && Math.signum(vx) == Math.signum(dx)));
                if (go && ctl.hasPage(dir)) {
                    pendingSlide = dir;
                    ctl.onSwitch(dir);
                } else if (content != null) {
                    content.animate().translationX(0f).alpha(1f).setDuration(220).setInterpolator(SPRING).start();
                }
                break;
            }
        }
    }

    private void springBack() {
        animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(SPRING).setListener(null).start();
    }

    /** 跟手滑出屏幕,然后交给控制器处理(消去/隐藏/收起),新状态淡入 */
    private void flyOut(int sign) {
        flying = true;
        animate().translationX(sign * (getWidth() + Ui.dp(48))).alpha(0f).setDuration(170)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator an) {
                        animate().setListener(null);
                        setTranslationX(0f);
                        flying = false;
                        ctl.onSwipeDismiss();
                        setAlpha(0f);
                        animate().alpha(1f).setDuration(200).setInterpolator(SPRING).start();
                    }
                }).start();
    }
}
