package com.local.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * 自绘矢量小图标:不依赖图片资源,体积极小。
 * 媒体/电池类为实心;快捷菜单类为 iOS(SF Symbols)风格的简约线性图标,统一 24 格网绘制。
 */
final class IconView extends View {
    static final int PREV = 0, NEXT = 1, PLAY = 2, PAUSE = 3, EQ = 4, EQ_OFF = 5, BATTERY = 6,
    // ── 简约线性图标 ──
    BACK = 10, HOME = 11, RECENTS = 12, NOTIF = 13, QS = 14, LOCK = 15, SHOT = 16, FLASH = 17,
            BELL = 18, BELL_OFF = 19, VIBRATE = 20, VOL_UP = 21, VOL_DOWN = 22, GEAR = 23,
            MOON = 24, HEADPHONES = 25, CAMERA = 26, RING = 27, FLASH_ON = 28,
            HEART = 29, HEART_FILL = 30, REPEAT = 31, REPEAT_ONE = 32, SHUFFLE = 33, ORDER = 34,
            BLUETOOTH = 35, OUTPUT = 36, WATCH = 37, KEYBOARD = 38, CAR = 39, SPEAKER_DEV = 40,
            PHONE_DEV = 41, LAPTOP = 42, BACK15 = 43, FWD15 = 44;

    int type, color, level = 100;
    boolean charging;
    /** EQ:播放中让波形轻微跳动(约 15fps,仅可见时绘制) */
    boolean animated;
    /** RING:进度 0..100 */
    int progress;
    /** 线性图标相对视图短边的绘制比例 */
    float scale = 1f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final float phase = (float) (Math.random() * 10);

    IconView(Context c, int type, int color) {
        super(c);
        this.type = type;
        this.color = color;
    }

    void setType(int t) { if (t != type) { type = t; invalidate(); } }

    void setProgress(int v) { if (v != progress) { progress = v; invalidate(); } }

    @Override protected void dispatchSetPressed(boolean pressed) { setAlpha(pressed ? 0.5f : 1f); }

    private void tri(float x0, float y0, float x1, float y1, float x2, float y2) {
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        path.close();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float u = Math.min(w, h) / 2f * 0.62f;
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        p.setPathEffect(null);
        path.reset();
        if (type >= BACK) { line(c, w, h); return; }
        switch (type) {
            case PLAY:
                tri(cx - 0.7f * u, cy - u, cx + u, cy, cx - 0.7f * u, cy + u);
                p.setPathEffect(new CornerPathEffect(u * 0.22f));
                c.drawPath(path, p);
                break;
            case PAUSE:
                r.set(cx - 0.85f * u, cy - u, cx - 0.2f * u, cy + u);
                c.drawRoundRect(r, u * 0.2f, u * 0.2f, p);
                r.set(cx + 0.2f * u, cy - u, cx + 0.85f * u, cy + u);
                c.drawRoundRect(r, u * 0.2f, u * 0.2f, p);
                break;
            case NEXT:
                tri(cx - u, cy - 0.8f * u, cx, cy, cx - u, cy + 0.8f * u);
                tri(cx, cy - 0.8f * u, cx + u, cy, cx, cy + 0.8f * u);
                p.setPathEffect(new CornerPathEffect(u * 0.16f));
                c.drawPath(path, p);
                break;
            case PREV:
                tri(cx + u, cy - 0.8f * u, cx, cy, cx + u, cy + 0.8f * u);
                tri(cx, cy - 0.8f * u, cx - u, cy, cx, cy + 0.8f * u);
                p.setPathEffect(new CornerPathEffect(u * 0.16f));
                c.drawPath(path, p);
                break;
            case EQ:
            case EQ_OFF: {
                float[] hs = type == EQ ? new float[]{0.45f, 1f, 0.7f, 0.9f, 0.55f} : new float[]{0.2f, 0.2f, 0.2f, 0.2f, 0.2f};
                boolean anim = animated && type == EQ;
                if (anim) {
                    float t = (SystemClock.uptimeMillis() % 100000L) / 1000f + phase;
                    float[] sp = {5.1f, 7.3f, 6.2f, 8.1f, 5.7f};
                    for (int i = 0; i < hs.length; i++) {
                        hs[i] = 0.28f + 0.72f * Math.abs((float) Math.sin(t * sp[i] * 0.55f + i * 1.3f));
                    }
                }
                float bw = Math.max(Ui.dp(2), w / 11f), gap = bw * 0.9f;
                float total = hs.length * bw + (hs.length - 1) * gap;
                float x = cx - total / 2f;
                float maxH = Math.min(h, Ui.dp(18));
                for (float f : hs) {
                    float bh = Math.max(bw, maxH * f);
                    r.set(x, cy - bh / 2f, x + bw, cy + bh / 2f);
                    c.drawRoundRect(r, bw / 2f, bw / 2f, p);
                    x += bw + gap;
                }
                if (anim) postInvalidateDelayed(66);
                break;
            }
            case BATTERY: {
                float nub = Ui.dp(3), bw = w - nub, rad = h * 0.3f, st = Ui.dp(1.5f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(st);
                p.setColor((color & 0x00FFFFFF) | 0x80000000);
                r.set(st / 2, st / 2, bw - st / 2, h - st / 2);
                c.drawRoundRect(r, rad, rad, p);
                p.setStyle(Paint.Style.FILL);
                int fill = charging ? 0xFF30D158 : (level <= 20 ? 0xFFFF453A : color);
                p.setColor(fill);
                float pad = st + Ui.dp(1.5f);
                float fw = Math.max(Ui.dp(2), (bw - 2 * pad) * level / 100f);
                r.set(pad, pad, pad + fw, h - pad);
                c.drawRoundRect(r, rad * 0.6f, rad * 0.6f, p);
                p.setColor((color & 0x00FFFFFF) | 0x80000000);
                r.set(bw + 1, h * 0.35f, w, h * 0.65f);
                c.drawRoundRect(r, nub / 2, nub / 2, p);
                break;
            }
        }
    }

    // ═════════════ 简约线性图标(24×24 格网) ═════════════
    private float ox, oy, s;

    private float X(float v) { return ox + v * s; }
    private float Y(float v) { return oy + v * s; }

    private void mv(float x, float y) { path.moveTo(X(x), Y(y)); }
    private void ln(float x, float y) { path.lineTo(X(x), Y(y)); }
    private void rr(float l, float t, float rt, float b, float rad) {
        r.set(X(l), Y(t), X(rt), Y(b));
        path.addRoundRect(r, rad * s, rad * s, Path.Direction.CW);
    }
    private void circle(float x, float y, float rad) { path.addCircle(X(x), Y(y), rad * s, Path.Direction.CW); }
    private void arc(float l, float t, float rt, float b, float start, float sweep) {
        r.set(X(l), Y(t), X(rt), Y(b));
        path.arcTo(r, start, sweep, false);
    }

    private void line(Canvas c, float w, float h) {
        float box = Math.min(w, h) * scale;
        s = box / 24f;
        ox = (w - box) / 2f;
        oy = (h - box) / 2f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.75f * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (type) {
            case BACK:
                mv(14.5f, 5); ln(7.5f, 12); ln(14.5f, 19);
                break;
            case HOME:
                mv(3.5f, 11.5f); ln(12, 4); ln(20.5f, 11.5f);
                mv(6, 9.5f); ln(6, 20); ln(18, 20); ln(18, 9.5f);
                mv(10, 20); ln(10, 15); ln(14, 15); ln(14, 20);
                break;
            case RECENTS:
                rr(4, 8, 16, 20, 2.5f);
                mv(8, 4); ln(17.5f, 4);
                arc(16, 4, 20, 8, -90, 90);
                ln(20, 16);
                break;
            case NOTIF:
                mv(5, 4.5f); ln(19, 4.5f);
                mv(12, 9); ln(12, 19.5f);
                mv(7.5f, 15); ln(12, 19.5f); ln(16.5f, 15);
                break;
            case QS:
                mv(4, 8); ln(6.6f, 8); mv(11.4f, 8); ln(20, 8);
                circle(9, 8, 2.4f);
                mv(4, 16); ln(12.6f, 16); mv(17.4f, 16); ln(20, 16);
                circle(15, 16, 2.4f);
                break;
            case LOCK:
                rr(5, 11, 19, 20.5f, 2.5f);
                mv(8, 11); ln(8, 8);
                arc(8, 4, 16, 12, 180, 180);
                ln(16, 11);
                break;
            case SHOT:
                mv(4, 9); ln(4, 6.5f); arc(4, 4, 9, 9, 180, 90); ln(9, 4);
                mv(15, 4); ln(17.5f, 4); arc(15, 4, 20, 9, -90, 90); ln(20, 9);
                mv(20, 15); ln(20, 17.5f); arc(15, 15, 20, 20, 0, 90); ln(15, 20);
                mv(9, 20); ln(6.5f, 20); arc(4, 15, 9, 20, 90, 90); ln(4, 15);
                circle(12, 12, 2.6f);
                break;
            case FLASH:
            case FLASH_ON:
                mv(7.5f, 3.5f); ln(16.5f, 3.5f); ln(16.5f, 6.5f); ln(14.5f, 10); ln(14.5f, 20.5f);
                ln(9.5f, 20.5f); ln(9.5f, 10); ln(7.5f, 6.5f); path.close();
                mv(7.5f, 6.5f); ln(16.5f, 6.5f);
                if (type == FLASH_ON) {
                    c.drawPath(path, p);
                    path.reset();
                    p.setStyle(Paint.Style.FILL);
                    circle(12, 14, 1.3f);
                } else {
                    mv(12, 13); ln(12, 15);
                }
                break;
            case BELL:
            case BELL_OFF:
                mv(6, 16.5f); ln(6, 11);
                arc(6, 5, 18, 17, 180, 180);
                ln(18, 16.5f); ln(19.5f, 18); ln(4.5f, 18); ln(6, 16.5f);
                mv(10, 20.5f); path.quadTo(X(12), Y(22.2f), X(14), Y(20.5f));
                mv(12, 3.2f); ln(12, 5);
                if (type == BELL_OFF) { mv(4, 3.5f); ln(20, 20.5f); }
                break;
            case VIBRATE:
                rr(8, 4, 16, 20, 2.2f);
                mv(4.5f, 9); ln(4.5f, 15);
                mv(19.5f, 9); ln(19.5f, 15);
                break;
            case VOL_UP:
            case VOL_DOWN:
                mv(4, 9.5f); ln(7.5f, 9.5f); ln(11.5f, 5.5f); ln(11.5f, 18.5f); ln(7.5f, 14.5f); ln(4, 14.5f); path.close();
                path.moveTo(X(11.5f) + 3.5f * s * 0.7071f, Y(12) - 3.5f * s * 0.7071f);
                arc(8, 8.5f, 15, 15.5f, -45, 90);
                if (type == VOL_UP) {
                    path.moveTo(X(11.5f) + 7f * s * 0.7071f, Y(12) - 7f * s * 0.7071f);
                    arc(4.5f, 5, 18.5f, 19, -45, 90);
                }
                break;
            case GEAR: {
                int teeth = 8;
                for (int i = 0; i < teeth * 2; i++) {
                    double a0 = Math.PI * 2 * i / (teeth * 2) - Math.PI / 2;
                    float rad = (i % 2 == 0) ? 9f : 7f;
                    double a1 = a0 + Math.PI * 2 / (teeth * 2);
                    float x0 = 12 + (float) Math.cos(a0) * rad, y0 = 12 + (float) Math.sin(a0) * rad;
                    float x1 = 12 + (float) Math.cos(a1) * rad, y1 = 12 + (float) Math.sin(a1) * rad;
                    if (i == 0) mv(x0, y0); else ln(x0, y0);
                    ln(x1, y1);
                }
                path.close();
                p.setPathEffect(new CornerPathEffect(1.2f * s));
                c.drawPath(path, p);
                p.setPathEffect(null);
                path.reset();
                circle(12, 12, 3f);
                break;
            }
            case MOON: {
                Path a = new Path(), b = new Path();
                a.addCircle(X(12), Y(12.5f), 8.2f * s, Path.Direction.CW);
                b.addCircle(X(16.8f), Y(8.2f), 7.2f * s, Path.Direction.CW);
                a.op(b, Path.Op.DIFFERENCE);
                p.setStyle(Paint.Style.FILL);
                c.drawPath(a, p);
                return;
            }
            case HEADPHONES:
                mv(4, 15);
                ln(4, 12);
                arc(4, 4, 20, 20, 180, 180);
                ln(20, 15);
                c.drawPath(path, p);
                path.reset();
                p.setStyle(Paint.Style.FILL);
                rr(3.2f, 13, 8.2f, 20.8f, 2.2f);
                rr(15.8f, 13, 20.8f, 20.8f, 2.2f);
                break;
            case CAMERA:
                rr(3, 7, 21, 19.5f, 2.8f);
                mv(8.5f, 7); ln(10, 4.6f); ln(14, 4.6f); ln(15.5f, 7);
                circle(12, 13.2f, 3.6f);
                break;
            case HEART:
            case HEART_FILL:
                mv(12, 20.3f);
                path.cubicTo(X(5), Y(15.4f), X(2.6f), Y(12), X(2.6f), Y(8.7f));
                path.cubicTo(X(2.6f), Y(5.9f), X(4.8f), Y(3.9f), X(7.4f), Y(3.9f));
                path.cubicTo(X(9.3f), Y(3.9f), X(10.9f), Y(5), X(12), Y(6.6f));
                path.cubicTo(X(13.1f), Y(5), X(14.7f), Y(3.9f), X(16.6f), Y(3.9f));
                path.cubicTo(X(19.2f), Y(3.9f), X(21.4f), Y(5.9f), X(21.4f), Y(8.7f));
                path.cubicTo(X(21.4f), Y(12), X(19), Y(15.4f), X(12), Y(20.3f));
                path.close();
                if (type == HEART_FILL) p.setStyle(Paint.Style.FILL_AND_STROKE);
                break;
            case REPEAT:
            case REPEAT_ONE:
                mv(4, 11.5f); ln(4, 9.5f); arc(4, 6.5f, 10, 12.5f, 180, 90); ln(19, 6.5f);
                mv(16.3f, 3.8f); ln(19, 6.5f); ln(16.3f, 9.2f);
                mv(20, 12.5f); ln(20, 14.5f); arc(14, 11.5f, 20, 17.5f, 0, 90); ln(5, 17.5f);
                mv(7.7f, 20.2f); ln(5, 17.5f); ln(7.7f, 14.8f);
                if (type == REPEAT_ONE) { mv(11, 10.9f); ln(12.4f, 10); ln(12.4f, 14.2f); }
                break;
            case SHUFFLE:
                mv(3.5f, 7); ln(6.5f, 7);
                path.cubicTo(X(10.5f), Y(7), X(12.5f), Y(17), X(16.5f), Y(17));
                ln(20, 17);
                mv(17.5f, 14.5f); ln(20, 17); ln(17.5f, 19.5f);
                mv(3.5f, 17); ln(6.5f, 17);
                path.cubicTo(X(10.5f), Y(17), X(12.5f), Y(7), X(16.5f), Y(7));
                ln(20, 7);
                mv(17.5f, 4.5f); ln(20, 7); ln(17.5f, 9.5f);
                break;
            case ORDER:
                mv(4, 6.5f); ln(14, 6.5f);
                mv(4, 12); ln(14, 12);
                mv(4, 17.5f); ln(10.5f, 17.5f);
                mv(18.5f, 5.5f); ln(18.5f, 18.5f);
                mv(16, 16); ln(18.5f, 18.5f); ln(21, 16);
                break;
            case BLUETOOTH:
                mv(6.8f, 7.6f); ln(17, 16.4f); ln(12, 21); ln(12, 3); ln(17, 7.6f); ln(6.8f, 16.4f);
                break;
            case OUTPUT:   // 音频输出(类 AirPlay):两道弧 + 底部三角
                r.set(X(4), Y(3.5f), X(20), Y(19.5f));
                path.addArc(r, 140, 260);
                r.set(X(7.8f), Y(7.3f), X(16.2f), Y(15.7f));
                path.addArc(r, 140, 260);
                c.drawPath(path, p);
                path.reset();
                p.setStyle(Paint.Style.FILL);
                mv(12, 15.6f); ln(16.2f, 21); ln(7.8f, 21); path.close();
                break;
            case WATCH:
                rr(6.5f, 6, 17.5f, 18, 3.2f);
                mv(9, 6); ln(9.8f, 3); ln(14.2f, 3); ln(15, 6);
                mv(9, 18); ln(9.8f, 21); ln(14.2f, 21); ln(15, 18);
                mv(12, 9.3f); ln(12, 12); ln(13.9f, 13.3f);
                break;
            case KEYBOARD:
                rr(2.5f, 6, 21.5f, 18, 2.6f);
                for (int i = 0; i < 5; i++) { mv(6.2f + i * 2.9f, 10); ln(6.3f + i * 2.9f, 10); }
                mv(7.5f, 14.3f); ln(16.5f, 14.3f);
                break;
            case CAR:
                mv(4, 16); ln(4, 12.5f); ln(6.2f, 7.6f);
                path.quadTo(X(6.7f), Y(6.5f), X(7.9f), Y(6.5f));
                ln(16.1f, 6.5f);
                path.quadTo(X(17.3f), Y(6.5f), X(17.8f), Y(7.6f));
                ln(20, 12.5f); ln(20, 16); path.close();
                mv(4, 12.5f); ln(20, 12.5f);
                mv(5.5f, 16); ln(5.5f, 19); ln(8, 19); ln(8, 16);
                mv(16, 16); ln(16, 19); ln(18.5f, 19); ln(18.5f, 16);
                break;
            case SPEAKER_DEV:
                rr(6, 2.8f, 18, 21.2f, 3);
                circle(12, 14.6f, 3.3f);
                circle(12, 7.4f, 1.1f);
                break;
            case PHONE_DEV:
                rr(7, 2.8f, 17, 21.2f, 2.6f);
                mv(11, 18.3f); ln(13, 18.3f);
                break;
            case LAPTOP:
                rr(5, 5, 19, 15.5f, 1.8f);
                mv(2.5f, 19); ln(21.5f, 19);
                break;
            case BACK15:
            case FWD15: {
                boolean fwd = type == FWD15;
                r.set(X(3.5f), Y(3.5f), X(20.5f), Y(20.5f));
                path.addArc(r, fwd ? -30 : -150, fwd ? 300 : -300);   // 顶部留口,箭头指向缺口
                if (fwd) { mv(9.6f, 1.2f); ln(12.2f, 3.5f); ln(9.6f, 5.8f); }
                else { mv(14.4f, 1.2f); ln(11.8f, 3.5f); ln(14.4f, 5.8f); }
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(7.6f * s);
                p.setFakeBoldText(true);
                c.drawText("15", X(12), Y(15.2f), p);
                p.setFakeBoldText(false);
                return;
            }
            case RING: {
                float st = Math.max(2f * s, Ui.dp(2.2f));
                p.setStrokeWidth(st);
                float rad = box / 2f - st;
                p.setColor(Ui.alpha(color, 70));
                c.drawCircle(w / 2f, h / 2f, rad, p);
                p.setColor(color);
                r.set(w / 2f - rad, h / 2f - rad, w / 2f + rad, h / 2f + rad);
                c.drawArc(r, -90, 360f * Math.max(0, Math.min(100, progress)) / 100f, false, p);
                return;
            }
        }
        c.drawPath(path, p);
    }
}
