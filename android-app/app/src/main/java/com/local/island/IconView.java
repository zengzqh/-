package com.local.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** 自绘矢量小图标:不依赖图片资源,体积极小 */
final class IconView extends View {
    static final int PREV = 0, NEXT = 1, PLAY = 2, PAUSE = 3, EQ = 4, EQ_OFF = 5, BATTERY = 6;

    int type, color, level = 100;
    boolean charging;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    IconView(Context c, int type, int color) {
        super(c);
        this.type = type;
        this.color = color;
    }

    void setType(int t) { if (t != type) { type = t; invalidate(); } }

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
}
