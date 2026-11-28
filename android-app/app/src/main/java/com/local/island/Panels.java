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

/** 灵动岛各状态下的内容视图。全部用代码构建,无 XML 布局,无动画。 */
final class Panels {
    private Panels() {}

    static int fg() { return Prefs.i(Prefs.FG); }
    static int dim() { return Ui.alpha(fg(), 150); }

    // ───────────── 紧凑态:媒体(左封面 + 右均衡器) ─────────────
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
            addView(iv, l1);
            IconView eq = new IconView(c, m.playing() ? IconView.EQ : IconView.EQ_OFF, Prefs.i(Prefs.ACCENT));
            LayoutParams l2 = new LayoutParams(Ui.dp(24), s, Gravity.END | Gravity.CENTER_VERTICAL);
            l2.rightMargin = mx + Ui.dp(2);
            addView(eq, l2);
        }
    }

    // ───────────── 紧凑态:实时活动(来电/计时) ─────────────
    static final class CompactLive extends FrameLayout implements Tickable {
        private final TextView tv;
        private final Alert a;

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
            tv = Ui.oneLine(c, "", 13, 0xFF30D158, true);
            LayoutParams l2 = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
            l2.rightMargin = mx + Ui.dp(4);
            addView(tv, l2);
            tick();
        }

        @Override public void tick() {
            tv.setText(a.chrono ? a.chronoText() : (a.call ? "来电" : ""));
        }
    }

    // ───────────── 展开态:通知 / 实时活动 / 充电 ─────────────
    private static final Pattern DECLINE = Pattern.compile("(?i)(decline|reject|hang|end|dismiss|拒|挂|结束)");
    private static final Pattern ACCEPT = Pattern.compile("(?i)(answer|accept|接)");

    static final class AlertPanel extends LinearLayout implements Tickable {
        private TextView tvText;
        private final Alert a;

        AlertPanel(Context c, final Alert a) {
            super(c);
            this.a = a;
            setOrientation(VERTICAL);
            int pad = Ui.dp(18);
            setPadding(pad, Ui.dp(15), pad, Ui.dp(15));
            int fg = fg();

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            if (a.kind != Alert.NOTIF) {
                IconView bat = new IconView(c, IconView.BATTERY, fg);
                bat.level = a.level;
                bat.charging = a.kind == Alert.CHARGE;
                row.addView(bat, new LayoutParams(Ui.dp(34), Ui.dp(18)));
                TextView t = Ui.oneLine(c, a.title, 15, fg, true);
                LayoutParams lt = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                lt.leftMargin = Ui.dp(12);
                row.addView(t, lt);
                row.addView(Ui.oneLine(c, a.text, 15, a.kind == Alert.CHARGE ? 0xFF30D158 : 0xFFFF453A, true));
                return;
            }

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

            col.addView(Ui.oneLine(c, a.app == null ? "" : a.app, 11, dim(), false));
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

            if (!a.acts.isEmpty()) {
                LinearLayout br = new LinearLayout(c);
                br.setOrientation(HORIZONTAL);
                LayoutParams lb = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                lb.topMargin = Ui.dp(12);
                addView(br, lb);
                for (final Act act : a.acts) {
                    int bg = 0x33FFFFFF;
                    String t = act.title == null ? "" : act.title;
                    if (DECLINE.matcher(t).find()) bg = 0xFFFF453A;
                    else if (ACCEPT.matcher(t).find()) bg = 0xFF30D158;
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
        }

        @Override public void tick() {
            if (a.chrono && tvText != null) tvText.setText(a.chronoText());
        }
    }

    // ───────────── 展开态:媒体控制器 ─────────────
    static final class MediaPanel extends LinearLayout implements Tickable {
        private final ImageView art, appIcon;
        private final TextView title, artist, elapsed, remain;
        private final ProgressBarView bar;
        private final IconView play;
        private MediaInfo m;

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

            LinearLayout prog = new LinearLayout(c);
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

            LinearLayout ctr = new LinearLayout(c);
            ctr.setOrientation(HORIZONTAL);
            ctr.setGravity(Gravity.CENTER);
            addView(ctr, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(56)));
            IconView prev = new IconView(c, IconView.PREV, fg);
            prev.setClickable(true);
            prev.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaPrev(); }
            });
            play = new IconView(c, IconView.PLAY, fg);
            play.setClickable(true);
            play.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaToggle(); }
            });
            IconView next = new IconView(c, IconView.NEXT, fg);
            next.setClickable(true);
            next.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { ctl.mediaNext(); }
            });
            ctr.addView(prev, new LayoutParams(Ui.dp(64), Ui.dp(52)));
            LayoutParams lpl = new LayoutParams(Ui.dp(76), Ui.dp(52));
            lpl.leftMargin = Ui.dp(12);
            lpl.rightMargin = Ui.dp(12);
            ctr.addView(play, lpl);
            ctr.addView(next, new LayoutParams(Ui.dp(64), Ui.dp(52)));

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
            tick();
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

    // ───────────── 展开态:快捷菜单 ─────────────
    static final String[][] MENU_ITEMS = {
            {"back", "‹", "返回"},
            {"home", "🏠", "主页"},
            {"recents", "🗂", "最近任务"},
            {"notif", "⬇", "通知栏"},
            {"qs", "🎛", "快捷设置"},
            {"lock", "🔒", "锁屏"},
            {"shot", "📸", "截屏"},
            {"flash", "🔦", "手电筒"},
            {"sound", "🔔", "响铃模式"},
            {"volup", "🔊", "音量+"},
            {"voldown", "🔉", "音量-"},
            {"settings", "⚙", "灵动岛设置"},
    };

    static final class MenuPanel extends LinearLayout {
        MenuPanel(Context c, ArrayList<String> ids, boolean torchOn, int ringer) {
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
                String glyph = it[1], label = it[2];
                boolean active = false;
                if (id.equals("flash")) active = torchOn;
                if (id.equals("sound")) {
                    if (ringer == AudioManager.RINGER_MODE_VIBRATE) { glyph = "📳"; label = "振动"; active = true; }
                    else if (ringer == AudioManager.RINGER_MODE_SILENT) { glyph = "🔕"; label = "静音"; active = true; }
                    else { glyph = "🔔"; label = "响铃"; }
                }
                LinearLayout cell = new LinearLayout(c);
                cell.setOrientation(VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { ctl.onMenu(id); }
                });
                FrameLayout circle = new FrameLayout(c);
                circle.setBackground(Ui.rect(active ? Prefs.i(Prefs.ACCENT) : Ui.alpha(fg, 40), Ui.dp(26)));
                TextView g = Ui.text(c, glyph, id.equals("back") ? 28 : 21, fg, id.equals("back"));
                g.setGravity(Gravity.CENTER);
                circle.addView(g, new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52), Gravity.CENTER));
                cell.addView(circle, new LayoutParams(Ui.dp(52), Ui.dp(52)));
                TextView lb = Ui.oneLine(c, label, 10, dim(), false);
                lb.setGravity(Gravity.CENTER);
                LayoutParams ll = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                ll.topMargin = Ui.dp(4);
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
