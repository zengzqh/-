package com.local.island;

import android.content.Context;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.session.PlaybackState;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.regex.Pattern;

interface Tickable { void tick(); }

/** 灵动岛各状态下的内容视图。全部用代码构建,无 XML 布局。 */
final class Panels {
    private Panels() {}

    static int fg() { return Prefs.i(Prefs.FG); }
    static int dim() { return Ui.alpha(fg(), 150); }

    static final int GREEN = 0xFF30D158, RED = 0xFFFF453A, ORANGE = 0xFFFF9F0A, INDIGO = 0xFF5E5CE6;

    /** 波形颜色:优先封面主色(iOS 同款),否则强调色 */
    static int waveColor(MediaInfo m) {
        return (Prefs.b(Prefs.TINT) && m != null && m.tint != 0) ? m.tint : Prefs.i(Prefs.ACCENT);
    }

    // ───────────── 紧凑态:媒体(左封面 + 右波形) ─────────────
    static final class CompactMedia extends FrameLayout {
        CompactMedia(Context c, MediaInfo m, int w, int h) {
            super(c);
            int s = Math.max(Ui.dp(14), h - Ui.dp(10));
            int mx = (h - s) / 2 + Ui.dp(4);
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (m.art != null) iv.setImageBitmap(m.art); else iv.setImageDrawable(m.appIcon);
            Ui.roundClip(iv, Ui.dp(6));
            LayoutParams l1 = new LayoutParams(s, s, Gravity.START | Gravity.CENTER_VERTICAL);
            l1.leftMargin = mx;
            if (m.art == null && m.appIcon == null) addView(new IconView(c, IconView.VOL_UP, fg()), l1);   // 来源未知
            else addView(iv, l1);
            IconView eq = new IconView(c, m.playing() ? IconView.EQ : IconView.EQ_OFF, waveColor(m));
            eq.animated = m.playing() && Prefs.b(Prefs.WAVE);
            LayoutParams l2 = new LayoutParams(Ui.dp(24), s, Gravity.END | Gravity.CENTER_VERTICAL);
            l2.rightMargin = mx + Ui.dp(2);
            addView(eq, l2);
        }
    }

    // ───────────── 紧凑态:实时活动(来电/计时/进度) ─────────────
    static final class CompactLive extends FrameLayout implements Tickable {
        private final TextView tv;
        private final IconView ring;
        private Alert a;

        CompactLive(Context c, Alert a, int w, int h) {
            super(c);
            this.a = a;
            int s = Math.max(Ui.dp(14), h - Ui.dp(10));
            int mx = (h - s) / 2 + Ui.dp(4);
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(a.icon);
            Ui.roundClip(iv, Ui.dp(6));
            LayoutParams l1 = new LayoutParams(s, s, Gravity.START | Gravity.CENTER_VERTICAL);
            l1.leftMargin = mx;
            addView(iv, l1);
            tv = Ui.oneLine(c, "", 13, GREEN, true);
            LayoutParams l2 = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
            l2.rightMargin = mx + Ui.dp(4);
            addView(tv, l2);
            ring = new IconView(c, IconView.RING, Prefs.i(Prefs.ACCENT));
            int rs = Math.min(s, Ui.dp(20));
            LayoutParams l3 = new LayoutParams(rs, rs, Gravity.END | Gravity.CENTER_VERTICAL);
            l3.rightMargin = mx + Ui.dp(2);
            addView(ring, l3);
            update(a);
        }

        String key() { return a.key; }

        /** 进度类实时活动高频刷新时原地更新,避免重建视图 */
        void update(Alert n) {
            a = n;
            boolean prog = a.progress >= 0 && !a.chrono;
            ring.setVisibility(prog ? VISIBLE : GONE);
            tv.setVisibility(prog ? GONE : VISIBLE);
            if (prog) ring.setProgress(a.progress);
            tick();
        }

        @Override public void tick() {
            tv.setText(a.chrono ? a.chronoText() : (a.call ? "来电" : ""));
        }
    }

    // ───────────── 分离小圆岛(第二个活动) ─────────────
    static final class Bubble extends FrameLayout {
        Bubble(Context c, MediaInfo m, Alert a, int size) {
            super(c);
            setBackground(Ui.oval(Prefs.i(Prefs.BG)));
            int inset = Math.max(Ui.dp(4), size / 6);
            if (m != null) {
                ImageView iv = new ImageView(c);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                if (m.art != null) iv.setImageBitmap(m.art); else iv.setImageDrawable(m.appIcon);
                Ui.ovalClip(iv);
                LayoutParams l = new LayoutParams(size - inset * 2, size - inset * 2, Gravity.CENTER);
                addView(iv, l);
            } else if (a != null) {
                boolean prog = a.progress >= 0 && !a.chrono;
                ImageView iv = new ImageView(c);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageDrawable(a.icon);
                Ui.ovalClip(iv);
                int is = prog ? size - inset * 2 - Ui.dp(6) : size - inset * 2;
                addView(iv, new LayoutParams(is, is, Gravity.CENTER));
                if (prog || a.chrono) {
                    IconView ring = new IconView(c, IconView.RING, a.call ? GREEN : Prefs.i(Prefs.ACCENT));
                    ring.progress = prog ? a.progress : 100;
                    addView(ring, new LayoutParams(size - Ui.dp(3), size - Ui.dp(3), Gravity.CENTER));
                }
            }
        }
    }

    // ───────────── 横向小胶囊:充电 / 低电量 / 静音 / 勿扰 / 耳机(iOS 状态提示) ─────────────
    static final class StatusPill extends LinearLayout {
        StatusPill(Context c, Alert a, int h) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            int side = Math.max(Ui.dp(10), h / 2 - Ui.dp(2));
            setPadding(side, 0, side, 0);
            int fg = fg();
            int valColor = fg;
            View icon;
            int iw, ih;
            switch (a.kind) {
                case Alert.CHARGE:
                case Alert.LOW: {
                    IconView bat = new IconView(c, IconView.BATTERY, fg);
                    bat.level = a.level;
                    bat.charging = a.kind == Alert.CHARGE;
                    icon = bat;
                    iw = Ui.dp(28); ih = Ui.dp(14);
                    valColor = a.kind == Alert.CHARGE ? GREEN : RED;
                    break;
                }
                case Alert.RINGER: {
                    int t = a.level == AudioManager.RINGER_MODE_SILENT ? IconView.BELL_OFF
                            : a.level == AudioManager.RINGER_MODE_VIBRATE ? IconView.VIBRATE : IconView.BELL;
                    int col = a.level == AudioManager.RINGER_MODE_NORMAL ? fg : RED;
                    icon = new IconView(c, t, col);
                    iw = ih = Math.min(Ui.dp(20), h - Ui.dp(8));
                    valColor = col == fg ? dim() : RED;
                    break;
                }
                case Alert.DND:
                    icon = new IconView(c, IconView.MOON, a.level == 1 ? INDIGO : dim());
                    iw = ih = Math.min(Ui.dp(18), h - Ui.dp(8));
                    valColor = a.level == 1 ? INDIGO : dim();
                    break;
                case Alert.BT:
                case Alert.BT_OFF:
                    icon = new IconView(c, devIcon(a.dev), a.kind == Alert.BT ? fg : dim());
                    iw = ih = Math.min(Ui.dp(20), h - Ui.dp(8));
                    valColor = a.kind == Alert.BT ? GREEN : dim();
                    break;
                default: // AUDIO
                    icon = new IconView(c, IconView.HEADPHONES, fg);
                    iw = ih = Math.min(Ui.dp(20), h - Ui.dp(8));
                    valColor = GREEN;
                    break;
            }
            addView(icon, new LayoutParams(iw, ih));
            TextView t = Ui.oneLine(c, a.title == null ? "" : a.title, 13, fg, true);
            LayoutParams lt = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            lt.leftMargin = Ui.dp(10);
            lt.rightMargin = Ui.dp(8);
            addView(t, lt);
            addView(Ui.oneLine(c, a.text == null ? "" : a.text, 13, valColor, true));
        }
    }

    // ───────────── 展开态:通知 / 实时活动 ─────────────
    private static final Pattern DECLINE = Pattern.compile("(?i)(decline|reject|hang|end|dismiss|拒|挂|结束)");
    private static final Pattern ACCEPT = Pattern.compile("(?i)(answer|accept|接)");

    static final class AlertPanel extends LinearLayout implements Tickable {
        private TextView tvText, tvAgo;
        private final Alert a;

        AlertPanel(Context c, final Alert a) { this(c, a, 0, 0); }

        /**
         * @param page  当前消息在最近消息栈中的位置(0 = 最新)
         * @param count 最近消息数量;大于 1 时底部显示分页圆点,在底部左右滑动切换消息
         */
        AlertPanel(Context c, final Alert a, int page, int count) {
            super(c);
            this.a = a;
            setOrientation(VERTICAL);
            int pad = Ui.dp(18);
            setPadding(pad, Ui.dp(15), pad, count > 1 ? Ui.dp(8) : Ui.dp(15));
            int fg = fg();

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            ImageView ic = new ImageView(c);
            ic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ic.setImageDrawable(a.icon);
            Ui.roundClip(ic, Ui.dp(10));
            row.addView(ic, new LayoutParams(Ui.dp(42), Ui.dp(42)));

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            LayoutParams lc = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            lc.leftMargin = Ui.dp(12);
            row.addView(col, lc);

            LinearLayout head = new LinearLayout(c);
            head.setOrientation(HORIZONTAL);
            col.addView(head, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            head.addView(Ui.oneLine(c, a.app == null ? "" : a.app, 11, dim(), false), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            tvAgo = Ui.oneLine(c, a.ago(), 11, dim(), false);
            head.addView(tvAgo);

            TextView title = Ui.oneLine(c, a.title == null ? "" : a.title, 15, fg, true);
            LayoutParams lt = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lt.topMargin = Ui.dp(2);
            col.addView(title, lt);
            tvText = Ui.text(c, a.chrono ? a.chronoText() : (a.text == null ? "" : a.text), 13, Ui.alpha(fg, 205), false);
            tvText.setMaxLines(2);
            tvText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (tvText.getText().length() == 0) tvText.setVisibility(GONE);
            LayoutParams lx = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lx.topMargin = Ui.dp(2);
            col.addView(tvText, lx);

            // 进度类实时活动:进度条 + 百分比
            if (a.progress >= 0 && !a.chrono) {
                LinearLayout pr = new LinearLayout(c);
                pr.setOrientation(HORIZONTAL);
                pr.setGravity(Gravity.CENTER_VERTICAL);
                LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(20));
                lp.topMargin = Ui.dp(10);
                addView(pr, lp);
                ProgressBarView bar = new ProgressBarView(c, Prefs.i(Prefs.ACCENT));
                bar.setFraction(a.progress / 100f);
                pr.addView(bar, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
                TextView pct = Ui.text(c, a.progress + "%", 12, dim(), true);
                pct.setMinWidth(Ui.dp(40));
                pct.setGravity(Gravity.END);
                pr.addView(pct);
            }

            if (!a.acts.isEmpty()) {
                LinearLayout br = new LinearLayout(c);
                br.setOrientation(HORIZONTAL);
                LayoutParams lb = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lb.topMargin = Ui.dp(12);
                addView(br, lb);
                for (final Act act : a.acts) {
                    int bg = 0x33FFFFFF;
                    String t = act.title == null ? "" : act.title;
                    if (DECLINE.matcher(t).find()) bg = RED;
                    else if (ACCEPT.matcher(t).find()) bg = GREEN;
                    TextView b = Ui.oneLine(c, t, 14, Color.WHITE, true);
                    b.setGravity(Gravity.CENTER);
                    b.setBackground(Ui.rect(bg, Ui.dp(20)));
                    b.setOnClickListener(new OnClickListener() {
                        @Override public void onClick(View v) { IslandController.get().onAction(act); }
                    });
                    LayoutParams lbb = new LayoutParams(0, Ui.dp(40), 1f);
                    lbb.leftMargin = Ui.dp(4);
                    lbb.rightMargin = Ui.dp(4);
                    br.addView(b, lbb);
                }
            }

            // 分页圆点(iOS 页面指示器样式):当前页为加长胶囊
            if (count > 1) {
                LinearLayout dots = new LinearLayout(c);
                dots.setOrientation(HORIZONTAL);
                dots.setGravity(Gravity.CENTER);
                LayoutParams ld = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(22));
                ld.topMargin = Ui.dp(8);
                addView(dots, ld);
                int shown = Math.min(count, 9);
                int cur = Math.min(page, shown - 1);
                for (int i = 0; i < shown; i++) {
                    View d = new View(c);
                    boolean on = i == cur;
                    d.setBackground(Ui.rect(on ? Ui.alpha(fg, 230) : Ui.alpha(fg, 70), Ui.dp(3)));
                    LayoutParams l = new LayoutParams(on ? Ui.dp(16) : Ui.dp(6), Ui.dp(6));
                    l.leftMargin = Ui.dp(3);
                    l.rightMargin = Ui.dp(3);
                    dots.addView(d, l);
                }
            }
        }

        @Override public void tick() {
            if (a.chrono && tvText != null) tvText.setText(a.chronoText());
        }
    }

    // ───────────── 展开态:媒体控制器 ─────────────
    static int modeIcon(int mode) {
        switch (mode) {
            case MediaInfo.MODE_ONE: return IconView.REPEAT_ONE;
            case MediaInfo.MODE_SHUFFLE: return IconView.SHUFFLE;
            case MediaInfo.MODE_ORDER: return IconView.ORDER;
            default: return IconView.REPEAT;
        }
    }

    static String modeName(int mode) {
        switch (mode) {
            case MediaInfo.MODE_ONE: return "单曲循环";
            case MediaInfo.MODE_SHUFFLE: return "随机播放";
            case MediaInfo.MODE_ORDER: return "顺序播放";
            default: return "列表循环";
        }
    }

    static final class MediaPanel extends LinearLayout implements Tickable {
        private final ImageView art, appIcon;
        private final TextView title, artist, elapsed, remain, outName;
        private final ProgressBarView bar, vol;
        private final IconView play, like, modeBtn, outIcon, prev, next;
        private final LinearLayout volRow, prog, ctr;
        private MediaInfo m;

        private IconView ctrl(Context c, int type, int color, OnClickListener l) {
            IconView v = new IconView(c, type, color);
            v.setClickable(true);
            v.setOnClickListener(l);
            return v;
        }

        MediaPanel(final Context c, MediaInfo info) {
            super(c);
            setOrientation(VERTICAL);
            setPadding(Ui.dp(20), Ui.dp(16), Ui.dp(20), Ui.dp(10));
            int fg = fg();
            final IslandController ctl = IslandController.get();

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            art = new ImageView(c);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.roundClip(art, Ui.dp(12));
            art.setBackgroundColor(0x22FFFFFF);
            art.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaOpen(); }
            });
            row.addView(art, new LayoutParams(Ui.dp(60), Ui.dp(60)));

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            LayoutParams lc = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            lc.leftMargin = Ui.dp(14);
            lc.rightMargin = Ui.dp(8);
            row.addView(col, lc);
            title = Ui.oneLine(c, "", 16, fg, true);
            artist = Ui.oneLine(c, "", 14, dim(), false);
            col.addView(title);
            LayoutParams la = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            la.topMargin = Ui.dp(3);
            col.addView(artist, la);

            appIcon = new ImageView(c);
            appIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.roundClip(appIcon, Ui.dp(6));
            row.addView(appIcon, new LayoutParams(Ui.dp(24), Ui.dp(24)));

            // 进度
            prog = new LinearLayout(c);
            prog.setOrientation(HORIZONTAL);
            prog.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(24));
            lp.topMargin = Ui.dp(10);
            addView(prog, lp);
            elapsed = Ui.text(c, "", 11, dim(), false);
            elapsed.setMinWidth(Ui.dp(34));
            prog.addView(elapsed);
            bar = new ProgressBarView(c, fg);
            bar.seek = new ProgressBarView.Seek() {
                @Override public void onSeek(float f) { ctl.mediaSeek(f); }
            };
            LayoutParams lbar = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            lbar.leftMargin = Ui.dp(6);
            lbar.rightMargin = Ui.dp(6);
            prog.addView(bar, lbar);
            remain = Ui.text(c, "", 11, dim(), false);
            remain.setMinWidth(Ui.dp(38));
            remain.setGravity(Gravity.END);
            prog.addView(remain);

            // 控制:喜欢 | 上一首 | 播放/暂停 | 下一首 | 播放模式
            ctr = new LinearLayout(c);
            ctr.setOrientation(HORIZONTAL);
            ctr.setGravity(Gravity.CENTER_VERTICAL);
            addView(ctr, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(56)));
            like = ctrl(c, IconView.HEART, fg, new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaLike(); }
            });
            prev = ctrl(c, IconView.PREV, fg, new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaPrev(); }
            });
            play = ctrl(c, IconView.PLAY, fg, new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaToggle(); }
            });
            next = ctrl(c, IconView.NEXT, fg, new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaNext(); }
            });
            modeBtn = ctrl(c, IconView.REPEAT, fg, new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaMode(); }
            });
            like.scale = 0.55f;      // 线性小图标,触摸区域仍然够大
            modeBtn.scale = 0.55f;
            ctr.addView(like, new LayoutParams(0, Ui.dp(40), 0.8f));
            ctr.addView(prev, new LayoutParams(0, Ui.dp(52), 1f));
            ctr.addView(play, new LayoutParams(0, Ui.dp(52), 1.15f));
            ctr.addView(next, new LayoutParams(0, Ui.dp(52), 1f));
            ctr.addView(modeBtn, new LayoutParams(0, Ui.dp(40), 0.8f));

            // 音量 + 输出设备(蓝牙耳机等)
            volRow = new LinearLayout(c);
            volRow.setOrientation(HORIZONTAL);
            volRow.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams lv = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(32));
            lv.topMargin = Ui.dp(2);
            addView(volRow, lv);
            volRow.addView(new IconView(c, IconView.VOL_DOWN, dim()), new LayoutParams(Ui.dp(18), Ui.dp(18)));
            vol = new ProgressBarView(c, fg);
            vol.seekable = true;
            vol.live = true;
            vol.seek = new ProgressBarView.Seek() {
                @Override public void onSeek(float f) { ctl.mediaVolume(f); }
            };
            LayoutParams lvb = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            lvb.leftMargin = Ui.dp(8);
            lvb.rightMargin = Ui.dp(8);
            volRow.addView(vol, lvb);
            volRow.addView(new IconView(c, IconView.VOL_UP, dim()), new LayoutParams(Ui.dp(18), Ui.dp(18)));
            LinearLayout chip = new LinearLayout(c);
            chip.setOrientation(HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(Ui.dp(8), 0, Ui.dp(10), 0);
            chip.setBackground(Ui.rect(Ui.alpha(fg, 30), Ui.dp(13)));
            chip.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { ctl.openOutputSwitcher(); }
            });
            outIcon = new IconView(c, IconView.OUTPUT, fg);
            chip.addView(outIcon, new LayoutParams(Ui.dp(16), Ui.dp(16)));
            outName = Ui.oneLine(c, "", 11, fg, false);
            outName.setMaxWidth(Ui.dp(84));
            LayoutParams lon = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lon.leftMargin = Ui.dp(4);
            chip.addView(outName, lon);
            LayoutParams lch = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(26));
            lch.leftMargin = Ui.dp(10);
            volRow.addView(chip, lch);
            bind(info);
        }

        void bind(MediaInfo info) {
            m = info;
            if (info == null) return;
            title.setText(info.title == null || info.title.isEmpty() ? "正在播放" : info.title);
            artist.setText(info.artist == null ? "" : info.artist);
            if (info.art != null) { art.setImageBitmap(info.art); }
            else { art.setImageDrawable(info.appIcon); }
            appIcon.setImageDrawable(info.appIcon);
            play.setType(info.playing() ? IconView.PAUSE : IconView.PLAY);
            bar.seekable = info.duration > 0 && (info.demo || (info.actions & PlaybackState.ACTION_SEEK_TO) != 0);

            // ── 按应用能力适配:只显示该应用支持的控件 ──
            // 没有媒体会话的来源(视频/浏览器等):不显示任何控制,只显示应用与音量,绝不影响其播放
            prog.setVisibility(!info.generic && info.duration > 0 ? VISIBLE : GONE);
            ctr.setVisibility(info.generic ? GONE : VISIBLE);
            long a = info.actions;
            boolean canPlay = info.demo || a == 0
                    || (a & (PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)) != 0;
            play.setVisibility(canPlay ? VISIBLE : INVISIBLE);
            int sp = info.demo ? IslandController.SKIP_TRACK : IslandController.skipMode(info, false);
            int sn = info.demo ? IslandController.SKIP_TRACK : IslandController.skipMode(info, true);
            prev.setVisibility(sp < 0 ? INVISIBLE : VISIBLE);
            next.setVisibility(sn < 0 ? INVISIBLE : VISIBLE);
            prev.setType(sp == IslandController.SKIP_SEEK15 ? IconView.BACK15 : IconView.PREV);
            next.setType(sn == IslandController.SKIP_SEEK15 ? IconView.FWD15 : IconView.NEXT);
            prev.scale = sp == IslandController.SKIP_SEEK15 ? 0.62f : 1f;
            next.scale = sn == IslandController.SKIP_SEEK15 ? 0.62f : 1f;

            boolean canLike = info.likeVia != MediaInfo.LIKE_NONE || info.demo;
            like.setVisibility(canLike ? VISIBLE : INVISIBLE);
            like.setType(info.liked ? IconView.HEART_FILL : IconView.HEART);
            like.color = info.liked ? RED : fg();
            like.invalidate();

            boolean canMode = info.modeAct != null || info.canRepeat || info.canShuffle || info.notifMode != null || info.demo;
            modeBtn.setVisibility(canMode ? VISIBLE : INVISIBLE);
            int pm = info.playMode;
            modeBtn.setType(modeIcon(pm));
            modeBtn.color = pm == MediaInfo.MODE_UNKNOWN ? dim() : fg();
            modeBtn.invalidate();

            volRow.setVisibility(Prefs.b(Prefs.MEDIA_VOLUME) || info.generic ? VISIBLE : GONE);
            updateVolume();
            updateOutput();
            tick();
        }

        private final Runnable unflash = new Runnable() {
            @Override public void run() {
                artist.setTextColor(dim());
                artist.setText(m == null || m.artist == null ? "" : m.artist);
            }
        };

        /** 在歌手位置短暂显示提示(如 "单曲循环"、"已喜欢") */
        void flash(String s) {
            removeCallbacks(unflash);
            artist.setTextColor(Prefs.i(Prefs.ACCENT));
            artist.setText(s);
            postDelayed(unflash, 1500);
        }

        void updateVolume() {
            vol.setFraction(IslandController.get().volumeFraction());
        }

        void updateOutput() {
            String[] o = IslandController.get().outputInfo();   // {名称, 类型}
            outName.setText(o[0]);
            int t = "bt".equals(o[1]) ? IconView.BLUETOOTH : "wired".equals(o[1]) ? IconView.HEADPHONES : IconView.OUTPUT;
            outIcon.setType(t);
            outIcon.color = "phone".equals(o[1]) ? fg() : Prefs.i(Prefs.ACCENT);
            outIcon.invalidate();
        }

        @Override public void tick() {
            if (m == null) return;
            long pos = m.pos();
            if (m.duration > 0) {
                bar.setFraction(pos / (float) m.duration);
                elapsed.setText(Ui.time(pos));
                remain.setText("-" + Ui.time(m.duration - pos));
            } else {
                bar.setFraction(0f);
                elapsed.setText("");
                remain.setText("");
            }
        }
    }

    // ───────────── 展开态:蓝牙设备已连接(iOS AirPods 弹窗风格) ─────────────
    static int devIcon(int dev) {
        switch (dev) {
            case Alert.DEV_HEADPHONES: return IconView.HEADPHONES;
            case Alert.DEV_SPEAKER: return IconView.SPEAKER_DEV;
            case Alert.DEV_WATCH: return IconView.WATCH;
            case Alert.DEV_CAR: return IconView.CAR;
            case Alert.DEV_KEYBOARD: return IconView.KEYBOARD;
            case Alert.DEV_PHONE: return IconView.PHONE_DEV;
            case Alert.DEV_COMPUTER: return IconView.LAPTOP;
            default: return IconView.BLUETOOTH;
        }
    }

    static final class DevicePanel extends LinearLayout {
        DevicePanel(Context c, Alert a) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(18), Ui.dp(14));
            int fg = fg();
            FrameLayout box = new FrameLayout(c);
            box.setBackground(Ui.rect(Ui.alpha(fg, 28), Ui.dp(14)));
            box.addView(new IconView(c, devIcon(a.dev), fg), new FrameLayout.LayoutParams(Ui.dp(28), Ui.dp(28), Gravity.CENTER));
            addView(box, new LayoutParams(Ui.dp(48), Ui.dp(48)));

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            LayoutParams lc = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            lc.leftMargin = Ui.dp(12);
            lc.rightMargin = Ui.dp(8);
            addView(col, lc);
            col.addView(Ui.oneLine(c, a.title == null ? "蓝牙设备" : a.title, 15, fg, true));
            LinearLayout st = new LinearLayout(c);
            st.setOrientation(HORIZONTAL);
            st.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams lst = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lst.topMargin = Ui.dp(4);
            col.addView(st, lst);
            st.addView(new IconView(c, IconView.BLUETOOTH, Prefs.i(Prefs.ACCENT)), new LayoutParams(Ui.dp(13), Ui.dp(13)));
            TextView t = Ui.oneLine(c, a.text == null ? "已连接" : a.text, 12, dim(), false);
            LayoutParams lt = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lt.leftMargin = Ui.dp(4);
            st.addView(t, lt);

            if (a.level >= 0) {   // 电量(设备支持上报时)
                LinearLayout bat = new LinearLayout(c);
                bat.setOrientation(VERTICAL);
                bat.setGravity(Gravity.CENTER_HORIZONTAL);
                FrameLayout ring = new FrameLayout(c);
                IconView rv = new IconView(c, IconView.RING, a.level <= 20 ? RED : GREEN);
                rv.progress = a.level;
                ring.addView(rv, new FrameLayout.LayoutParams(Ui.dp(40), Ui.dp(40), Gravity.CENTER));
                TextView pct = Ui.text(c, String.valueOf(a.level), 12, fg, true);
                pct.setGravity(Gravity.CENTER);
                ring.addView(pct, new FrameLayout.LayoutParams(Ui.dp(40), Ui.dp(40), Gravity.CENTER));
                bat.addView(ring, new LayoutParams(Ui.dp(40), Ui.dp(40)));
                addView(bat);
            }
        }
    }

    // ───────────── 展开态:快捷菜单(简约线性图标) ─────────────
    static final String[][] MENU_ITEMS = {
            {"back", "返回"},
            {"home", "主页"},
            {"recents", "最近任务"},
            {"notif", "通知栏"},
            {"qs", "快捷设置"},
            {"lock", "锁屏"},
            {"shot", "截屏"},
            {"flash", "手电筒"},
            {"sound", "响铃模式"},
            {"camera", "相机"},
            {"bluetooth", "蓝牙"},
            {"output", "输出设备"},
            {"volup", "音量+"},
            {"voldown", "音量-"},
            {"settings", "灵动岛设置"},
    };

    static int menuIcon(String id) {
        switch (id) {
            case "back": return IconView.BACK;
            case "home": return IconView.HOME;
            case "recents": return IconView.RECENTS;
            case "notif": return IconView.NOTIF;
            case "qs": return IconView.QS;
            case "lock": return IconView.LOCK;
            case "shot": return IconView.SHOT;
            case "flash": return IconView.FLASH;
            case "sound": return IconView.BELL;
            case "camera": return IconView.CAMERA;
            case "bluetooth": return IconView.BLUETOOTH;
            case "output": return IconView.OUTPUT;
            case "volup": return IconView.VOL_UP;
            case "voldown": return IconView.VOL_DOWN;
            default: return IconView.GEAR;
        }
    }

    static final class MenuPanel extends LinearLayout {
        MenuPanel(Context c, ArrayList<String> ids, boolean torchOn, int ringer, boolean btOn, String btLabel) {
            super(c);
            setOrientation(VERTICAL);
            setPadding(Ui.dp(14), Ui.dp(16), Ui.dp(14), Ui.dp(10));
            final IslandController ctl = IslandController.get();
            int fg = fg();
            if (ids.isEmpty()) {
                TextView t = Ui.text(c, "还没有选择快捷项,请到应用内设置", 13, dim(), false);
                t.setGravity(Gravity.CENTER);
                addView(t, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(50)));
                return;
            }
            LinearLayout row = null;
            int col = 0;
            for (int idx = 0; idx < ids.size(); idx++) {
                final String id = ids.get(idx);
                String[] it = null;
                for (String[] x : MENU_ITEMS) if (x[0].equals(id)) it = x;
                if (it == null) continue;
                if (col == 0) {
                    row = new LinearLayout(c);
                    row.setOrientation(HORIZONTAL);
                    LayoutParams lr = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                    lr.bottomMargin = Ui.dp(8);
                    addView(row, lr);
                }
                String label = it[1];
                int icon = menuIcon(id);
                boolean active = false;
                if (id.equals("flash")) { active = torchOn; if (torchOn) icon = IconView.FLASH_ON; }
                if (id.equals("bluetooth")) { active = btOn; label = btLabel; }
                if (id.equals("sound")) {
                    if (ringer == AudioManager.RINGER_MODE_VIBRATE) { icon = IconView.VIBRATE; label = "振动"; active = true; }
                    else if (ringer == AudioManager.RINGER_MODE_SILENT) { icon = IconView.BELL_OFF; label = "静音"; active = true; }
                    else { icon = IconView.BELL; label = "响铃"; }
                }
                LinearLayout cell = new LinearLayout(c);
                cell.setOrientation(VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { ctl.onMenu(id); }
                });
                FrameLayout circle = new FrameLayout(c);
                circle.setBackground(Ui.oval(active ? Prefs.i(Prefs.ACCENT) : Ui.alpha(fg, 26)));
                IconView g = new IconView(c, icon, active ? Color.WHITE : fg);
                circle.addView(g, new FrameLayout.LayoutParams(Ui.dp(24), Ui.dp(24), Gravity.CENTER));
                cell.addView(circle, new LayoutParams(Ui.dp(50), Ui.dp(50)));
                TextView lb = Ui.oneLine(c, label, 10, dim(), false);
                lb.setGravity(Gravity.CENTER);
                LayoutParams ll = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                ll.topMargin = Ui.dp(5);
                cell.addView(lb, ll);
                row.addView(cell, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
                col = (col + 1) % 4;
            }
            // 补齐最后一行
            if (col != 0 && row != null) {
                for (int k = col; k < 4; k++) row.addView(new View(c), new LayoutParams(0, 1, 1f));
            }
        }
    }
}
