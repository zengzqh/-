package com.local.island;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 灵动岛中枢(单例,运行在应用进程内)。
 * - 无障碍服务提供窗口(TYPE_ACCESSIBILITY_OVERLAY,无需"悬浮窗"权限)
 * - 通知监听服务提供通知与媒体会话
 * 省电原则:没有常驻轮询;仅在"媒体展开且正在播放"或"计时类实时活动可见"时每秒刷新一次。
 */
final class IslandController {
    static final int IDLE = 0, MEDIA_C = 1, LIVE_C = 2, ALERT = 3, MEDIA_X = 4, LIVE_X = 5, MENU = 6;
    static final int PREVIEW_PILL = 0, PREVIEW_EXPANDED = 1;

    private static IslandController inst;
    static IslandController get() {
        if (inst == null) inst = new IslandController();
        return inst;
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private Context app;

    // 窗口
    private AccessibilityService svc;
    private WindowManager wm;
    private FrameLayout root;
    private IslandView island;
    private WindowManager.LayoutParams lp;
    private int lastW = -1, lastH = -1, lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE, lastFlags = -1;

    // 状态
    private int mode = IDLE;
    private boolean screenOn = true, landscape, stickyLive;
    private long previewUntil;
    private Alert current, liveShown;
    private final ArrayDeque<Alert> queue = new ArrayDeque<>();
    private final LinkedHashMap<String, Alert> lives = new LinkedHashMap<>();
    private final HashMap<String, Integer> lastHash = new HashMap<>();

    // 媒体
    private MediaInfo media, demoMedia;
    private MediaController activeCtl;
    private MediaSessionManager msm;
    private final List<MediaController> tracked = new ArrayList<>();
    private final HashMap<MediaSession.Token, MediaController.Callback> cbs = new HashMap<>();

    // 快捷菜单
    private CameraManager cam;
    private String camId;
    private boolean torchOn;

    void init(Context c) { app = c.getApplicationContext(); }

    boolean isAttached() { return svc != null; }

    // ═════════════════ 生命周期 ═════════════════
    void attach(AccessibilityService s) {
        detach();
        svc = s;
        app = s.getApplicationContext();
        wm = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
        root = new FrameLayout(s);
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) onOutside();
                return false;
            }
        });
        island = new IslandView(s, this);
        root.addView(island, new FrameLayout.LayoutParams(Ui.dp(100), Ui.dp(30), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        lp = new WindowManager.LayoutParams(Ui.dp(100), Ui.dp(30),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flagsFor(IDLE), PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.setTitle("DynamicIsland");
        if (Build.VERSION.SDK_INT >= 30) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        else if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        try {
            wm.addView(root, lp);
        } catch (Throwable t) {
            svc = null;
            return;
        }
        lastW = lastH = -1;
        lastX = lastY = Integer.MIN_VALUE;
        lastFlags = lp.flags;

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_BATTERY_LOW);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(rcv, f, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(rcv, f);

        try {
            cam = (CameraManager) s.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cam.getCameraIdList()) {
                CameraCharacteristics cc = cam.getCameraCharacteristics(id);
                Boolean flash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (flash != null && flash && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    camId = id;
                    break;
                }
            }
            if (camId != null) cam.registerTorchCallback(torchCb, h);
        } catch (Throwable ignored) { }

        PowerManager pm = (PowerManager) s.getSystemService(Context.POWER_SERVICE);
        screenOn = pm.isInteractive();
        landscape = s.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        mode = baseMode();
        render(false);
    }

    void detach() {
        h.removeCallbacksAndMessages(null);
        if (svc != null) {
            try { app.unregisterReceiver(rcv); } catch (Throwable ignored) { }
            try { if (cam != null && camId != null) cam.unregisterTorchCallback(torchCb); } catch (Throwable ignored) { }
            try { wm.removeView(root); } catch (Throwable ignored) { }
        }
        svc = null;
        root = null;
        island = null;
        queue.clear();
        mode = IDLE;
        current = null;
        liveShown = null;
        stickyLive = false;
        demoMedia = null;
        // 媒体刷新回调在 h 上,被清掉后需要重建
        if (msm != null) h.post(refreshMediaR);
    }

    void onConfig(Configuration c) {
        landscape = c.orientation == Configuration.ORIENTATION_LANDSCAPE;
        render(false);
    }

    private final CameraManager.TorchCallback torchCb = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean enabled) {
            torchOn = enabled;
            if (mode == MENU) render(false);
        }
    };

    private final BroadcastReceiver rcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                screenOn = false;
                queue.clear();
                h.removeCallbacks(collapseR);
                h.removeCallbacks(tickR);
                if (mode == ALERT || mode >= MEDIA_X) { mode = baseMode(); }
                render(false);
            } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                screenOn = true;
                mode = baseMode();
                render(false);
            } else if (Intent.ACTION_POWER_CONNECTED.equals(a)) {
                h.postDelayed(chargeR, 700);
            } else if (Intent.ACTION_BATTERY_LOW.equals(a)) {
                if (Prefs.b(Prefs.SHOW_CHARGE) && screenOn) {
                    Alert al = new Alert();
                    al.kind = Alert.LOW;
                    al.key = "low";
                    al.title = "电量不足";
                    al.level = batteryLevel();
                    al.text = al.level + "%";
                    postAlert(al);
                }
            }
        }
    };

    private final Runnable chargeR = new Runnable() {
        @Override public void run() {
            if (svc == null || !screenOn || !Prefs.b(Prefs.SHOW_CHARGE)) return;
            Alert al = new Alert();
            al.kind = Alert.CHARGE;
            al.key = "charge";
            al.title = "充电中";
            al.level = batteryLevel();
            al.text = al.level + "%";
            postAlert(al);
        }
    };

    private int batteryLevel() {
        try {
            Intent b = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int l = b.getIntExtra("level", 0), sc = b.getIntExtra("scale", 100);
            return Math.round(l * 100f / sc);
        } catch (Throwable t) {
            return 0;
        }
    }

    // ═════════════════ 状态计算 ═════════════════
    private MediaInfo curMedia() { return demoMedia != null ? demoMedia : media; }

    private boolean mediaVisible() {
        MediaInfo m = curMedia();
        if (m == null || !Prefs.b(Prefs.SHOW_MEDIA)) return false;
        if (m.playing()) return true;
        if (m.state == PlaybackState.STATE_PAUSED) {
            if (m.demo) return true;
            return SystemClock.elapsedRealtime() - m.pausedAt < Prefs.i(Prefs.MEDIA_KEEP) * 1000L;
        }
        return false;
    }

    private Alert bestLive() {
        Alert best = null;
        for (Alert a : lives.values()) {
            if (best == null || a.call || !best.call) best = a;
        }
        return best;
    }

    private int baseMode() {
        if (SystemClock.uptimeMillis() < previewUntil) return IDLE;
        Alert lv = bestLive();
        boolean mv = mediaVisible();
        if (lv != null && (lv.call || !mv)) return LIVE_C;
        if (mv) return MEDIA_C;
        return IDLE;
    }

    private boolean isBase(int m) { return m == IDLE || m == MEDIA_C || m == LIVE_C; }

    private void goBase() {
        h.removeCallbacks(collapseR);
        demoMedia = null;
        stickyLive = false;
        mode = baseMode();
        render(true);
    }

    // ═════════════════ 渲染 ═════════════════
    private int flagsFor(int m) {
        int f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (m == MEDIA_X || m == LIVE_X || m == MENU) f |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        if (m == IDLE && !idleTouchable()) f |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        return f;
    }

    private boolean idleVisible() {
        return !Prefs.b(Prefs.HIDE_IDLE) || SystemClock.uptimeMillis() < previewUntil;
    }

    private boolean idleTouchable() {
        return Prefs.b(Prefs.IDLE_MENU) || idleVisible();
    }

    private void render(boolean allowAnim) {
        if (svc == null || island == null) return;
        if (!screenOn || (landscape && Prefs.b(Prefs.HIDE_LAND))) {
            root.setVisibility(View.GONE);
            h.removeCallbacks(tickR);
            return;
        }
        root.setVisibility(View.VISIBLE);
        Context c = svc;
        int sw = c.getResources().getDisplayMetrics().widthPixels;
        int idleW = Ui.dp(Prefs.i(Prefs.IDLE_W)), idleH = Ui.dp(Prefs.i(Prefs.IDLE_H));
        int compactW = Math.min(idleW + Ui.dp(84), sw - Ui.dp(16));
        int expW = Math.min(Ui.dp(Prefs.i(Prefs.EXP_W)), sw - Ui.dp(16));

        // 数据缺失时回退
        if ((mode == ALERT && current == null) || (mode == MEDIA_X && curMedia() == null)
                || (mode == LIVE_X && liveShown == null) || (mode == LIVE_C && bestLive() == null)
                || (mode == MEDIA_C && curMedia() == null)) {
            mode = baseMode();
        }
        View v;
        int tw, th;
        boolean expanded = false;
        switch (mode) {
            case MEDIA_C:
                v = new Panels.CompactMedia(c, curMedia(), compactW, idleH);
                tw = compactW; th = idleH;
                break;
            case LIVE_C: {
                Alert a = bestLive();
                v = new Panels.CompactLive(c, a, compactW, idleH);
                tw = compactW; th = idleH;
                break;
            }
            case ALERT:
                v = new Panels.AlertPanel(c, current);
                tw = current.kind == Alert.NOTIF ? expW : Math.min(expW, Ui.dp(270));
                expanded = true;
                break;
            case MEDIA_X:
                v = new Panels.MediaPanel(c, curMedia());
                tw = expW;
                expanded = true;
                break;
            case LIVE_X:
                v = new Panels.AlertPanel(c, liveShown);
                tw = expW;
                expanded = true;
                break;
            case MENU: {
                AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                v = new Panels.MenuPanel(c, menuIds(), torchOn, am.getRingerMode());
                tw = expW;
                expanded = true;
                break;
            }
            default:
                v = new View(c);
                tw = idleW; th = idleH;
        }
        if (expanded) {
            v.measure(View.MeasureSpec.makeMeasureSpec(tw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            th = Math.max(v.getMeasuredHeight(), idleH);
        } else {
            th = idleH;
        }

        // 窗口:只在尺寸/位置/标志变化时更新
        int x = Ui.dp(Prefs.i(Prefs.X)), y = Ui.dp(Prefs.i(Prefs.Y));
        int fl = flagsFor(mode);
        if (tw != lastW || th != lastH || x != lastX || y != lastY || fl != lastFlags) {
            lp.width = tw; lp.height = th; lp.x = x; lp.y = y; lp.flags = fl;
            lastW = tw; lastH = th; lastX = x; lastY = y; lastFlags = fl;
            try { wm.updateViewLayout(root, lp); } catch (Throwable ignored) { }
        }
        island.setRadius(Ui.dp(Prefs.i(Prefs.RADIUS)));
        boolean show = mode != IDLE || idleVisible();
        island.setBackgroundColor(show ? Prefs.i(Prefs.BG) : 0);
        island.transition(v, tw, th, allowAnim);
        updateTick();
    }

    private ArrayList<String> menuIds() {
        ArrayList<String> l = new ArrayList<>();
        String s = Prefs.s(Prefs.MENU_ITEMS);
        if (!s.isEmpty()) for (String p : s.split(",")) l.add(p);
        return l;
    }

    // ═════════════════ 每秒刷新(仅必要时) ═════════════════
    private final Runnable tickR = new Runnable() {
        @Override public void run() {
            if (island != null && island.content() instanceof Tickable) ((Tickable) island.content()).tick();
            updateTick();
        }
    };

    private void updateTick() {
        h.removeCallbacks(tickR);
        if (svc == null || !screenOn || island == null || root.getVisibility() != View.VISIBLE) return;
        boolean need = false;
        if (mode == MEDIA_X) {
            MediaInfo m = curMedia();
            need = m != null && m.playing() && m.duration > 0;
        } else if (mode == LIVE_C) {
            Alert a = bestLive();
            need = a != null && a.chrono;
        } else if (mode == LIVE_X) {
            need = liveShown != null && liveShown.chrono;
        }
        if (need) h.postDelayed(tickR, 1000);
    }

    // ═════════════════ 计时器 ═════════════════
    private final Runnable collapseR = new Runnable() {
        @Override public void run() {
            if (mode == ALERT) nextAlertOrBase();
            else if (mode == MEDIA_X || mode == MENU || (mode == LIVE_X && !stickyLive)) goBase();
        }
    };

    private void armCollapse(long ms) {
        h.removeCallbacks(collapseR);
        h.postDelayed(collapseR, ms);
    }

    void touchPing() {
        if (mode == MEDIA_X || mode == MENU || (mode == LIVE_X && !stickyLive)) {
            armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
        }
    }

    // ═════════════════ 通知 / 提示 ═════════════════
    private void postAlert(Alert a) {
        if (svc == null || !screenOn) return;
        if (mode == ALERT) {
            if (current != null && current.key != null && current.key.equals(a.key)) { showAlert(a); return; }
            if (queue.size() < 4) queue.add(a);
            return;
        }
        showAlert(a);
    }

    private void showAlert(Alert a) {
        current = a;
        mode = ALERT;
        stickyLive = false;
        render(true);
        long ms = Prefs.i(Prefs.DURATION) * 1000L;
        if (a.kind != Alert.NOTIF) ms = Math.min(ms, 4000);
        armCollapse(ms);
    }

    private void nextAlertOrBase() {
        Alert n = queue.poll();
        if (n != null) showAlert(n); else { current = null; goBase(); }
    }

    void onNotification(Context ctx, StatusBarNotification sbn, int importance, boolean initial) {
        try {
            String pkg = sbn.getPackageName();
            if (pkg.equals(ctx.getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null) return;
            Bundle ex = n.extras;
            if (ex != null && ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) return;
            if (Notification.CATEGORY_TRANSPORT.equals(n.category)) return;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
            boolean chrono = ex != null && ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
            boolean call = Notification.CATEGORY_CALL.equals(n.category);

            if (call || (ongoing && chrono)) {
                Alert a = build(ctx, sbn, call);
                a.call = call;
                a.chrono = chrono;
                onLive(a);
                return;
            }
            if (initial || ongoing || importance < 3) return;
            if (!Prefs.b(Prefs.SHOW_NOTIF) || Prefs.blocked(pkg)) return;
            Alert a = build(ctx, sbn, false);
            int hash = (a.title + "|" + a.text).hashCode();
            Integer old = lastHash.get(a.key);
            if (old != null && old == hash) return;
            if (lastHash.size() > 60) lastHash.clear();
            lastHash.put(a.key, hash);
            postAlert(a);
        } catch (Throwable ignored) { }
    }

    void onNotifRemoved(String key) {
        lastHash.remove(key);
        if (lives.remove(key) != null) {
            if (liveShown != null && key.equals(liveShown.key)) {
                liveShown = null;
                if (mode == LIVE_X) { goBase(); return; }
            }
            if (isBase(mode)) { mode = baseMode(); render(true); }
        }
        if (mode == ALERT && current != null && key.equals(current.key)) nextAlertOrBase();
    }

    private void onLive(Alert a) {
        lives.put(a.key, a);
        if (svc == null || !screenOn) return;
        if (a.call && !a.chrono) {            // 来电响铃:自动展开并常驻
            liveShown = a;
            stickyLive = true;
            mode = LIVE_X;
            h.removeCallbacks(collapseR);
            render(true);
        } else if (mode == LIVE_X && liveShown != null && a.key.equals(liveShown.key)) {
            if (a.chrono) goBack(a); else { liveShown = a; render(false); }
        } else if (isBase(mode)) {
            mode = baseMode();
            render(true);
        }
    }

    private void goBack(Alert a) {  // 接听后收为紧凑计时
        liveShown = null;
        goBase();
    }

    private Alert build(Context ctx, StatusBarNotification sbn, boolean withActions) {
        Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        Alert a = new Alert();
        a.key = sbn.getKey();
        a.pkg = sbn.getPackageName();
        a.app = label(ctx, a.pkg);
        CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE);
        if (t == null) t = ex.getCharSequence(Notification.EXTRA_TITLE_BIG);
        CharSequence x = ex.getCharSequence(Notification.EXTRA_TEXT);
        if (x == null) x = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        a.title = t != null ? t.toString() : a.app;
        a.text = x != null ? x.toString() : "";
        if (Prefs.b(Prefs.PRIVACY) && !withActions) { a.title = a.app; a.text = "收到新通知"; }
        a.icon = loadIcon(ctx, sbn);
        a.content = n.contentIntent;
        a.when = n.when;
        a.countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN);
        if (withActions && n.actions != null) {
            for (Notification.Action ac : n.actions) {
                if (ac.actionIntent == null || ac.title == null || a.acts.size() >= 3) continue;
                if (ac.getRemoteInputs() != null && ac.getRemoteInputs().length > 0) continue;
                Act act = new Act();
                act.title = ac.title.toString();
                act.pi = ac.actionIntent;
                a.acts.add(act);
            }
        }
        return a;
    }

    private String label(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    private Drawable loadIcon(Context ctx, StatusBarNotification sbn) {
        try {
            Icon li = sbn.getNotification().getLargeIcon();
            if (li != null) {
                Context pc = ctx.createPackageContext(sbn.getPackageName(), 0);
                Drawable d = li.loadDrawable(pc != null ? pc : ctx);
                if (d != null) return d;
            }
        } catch (Throwable ignored) { }
        try { return ctx.getPackageManager().getApplicationIcon(sbn.getPackageName()); }
        catch (Throwable t) { return null; }
    }

    // ═════════════════ 用户交互 ═════════════════
    private void haptic() {
        if (Prefs.b(Prefs.HAPTIC) && island != null) island.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    void onTap() {
        switch (mode) {
            case IDLE:
                if (Prefs.b(Prefs.IDLE_MENU)) { haptic(); showMenu(); }
                break;
            case MEDIA_C:
                haptic();
                mode = MEDIA_X;
                render(true);
                armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
                break;
            case LIVE_C:
                haptic();
                liveShown = bestLive();
                stickyLive = false;
                mode = LIVE_X;
                render(true);
                armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
                break;
            case ALERT:
                if (current != null && current.content != null) send(current.content);
                nextAlertOrBase();
                break;
            case LIVE_X:
                if (liveShown != null && liveShown.content != null) send(liveShown.content);
                goBase();
                break;
            default:
                break;
        }
    }

    void onLongPress() {
        if (isBase(mode)) openSettings();
        else goBase();
    }

    void onSwipeUp() {
        if (mode == ALERT) nextAlertOrBase();
        else if (mode >= MEDIA_X) goBase();
    }

    void onOutside() {
        if (mode == MEDIA_X || mode == MENU || mode == LIVE_X) goBase();
    }

    void onAction(Act a) {
        send(a.pi);
        if (mode == ALERT) nextAlertOrBase(); else goBase();
    }

    private void showMenu() {
        mode = MENU;
        render(true);
        armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
    }

    private void send(PendingIntent pi) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                pi.send(app, 0, null, null, null, null, o.toBundle());
            } else {
                pi.send();
            }
        } catch (Throwable ignored) { }
    }

    private void openSettings() {
        try {
            Intent i = new Intent(app, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(i);
        } catch (Throwable ignored) { }
    }

    // ═════════════════ 快捷菜单动作 ═════════════════
    void onMenu(final String id) {
        switch (id) {
            case "flash":
                try { if (cam != null && camId != null) cam.setTorchMode(camId, !torchOn); }
                catch (Throwable t) { toast("手电筒不可用"); }
                break;
            case "sound": {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                try {
                    am.setRingerMode(am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL
                            ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
                } catch (Throwable t) { toast("无法切换响铃模式"); }
                render(false);
                break;
            }
            case "volup":
            case "voldown": {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        id.equals("volup") ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                break;
            }
            case "settings":
                goBase();
                openSettings();
                break;
            default: {
                final int action;
                long delay = 80;
                switch (id) {
                    case "back": action = AccessibilityService.GLOBAL_ACTION_BACK; break;
                    case "home": action = AccessibilityService.GLOBAL_ACTION_HOME; break;
                    case "recents": action = AccessibilityService.GLOBAL_ACTION_RECENTS; break;
                    case "notif": action = AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS; break;
                    case "qs": action = AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS; break;
                    case "lock": action = Build.VERSION.SDK_INT >= 28 ? AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN : -1; break;
                    case "shot": action = Build.VERSION.SDK_INT >= 28 ? AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT : -1; delay = 450; break;
                    default: action = -1;
                }
                goBase();
                if (action < 0) { toast("当前系统版本不支持"); break; }
                h.postDelayed(new Runnable() {
                    @Override public void run() { if (svc != null) svc.performGlobalAction(action); }
                }, delay);
            }
        }
    }

    private void toast(String s) { Toast.makeText(app, s, Toast.LENGTH_SHORT).show(); }

    // ═════════════════ 媒体控制器 ═════════════════
    void startMedia(Context c) {
        try {
            msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName cn = new ComponentName(c, IslandNotificationListener.class);
            msm.addOnActiveSessionsChangedListener(sessionsListener, cn, h);
            onSessions(msm.getActiveSessions(cn));
        } catch (Throwable ignored) { }
    }

    void stopMedia() {
        try { if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsListener); } catch (Throwable ignored) { }
        for (MediaController mc : tracked) {
            MediaController.Callback cb = cbs.get(mc.getSessionToken());
            if (cb != null) mc.unregisterCallback(cb);
        }
        tracked.clear();
        cbs.clear();
        msm = null;
        media = null;
        activeCtl = null;
        h.removeCallbacks(refreshMediaR);
        onMediaChanged();
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) { onSessions(list); }
            };

    private void onSessions(List<MediaController> list) {
        if (list == null) list = new ArrayList<>();
        // 注销已不在列表里的
        for (MediaController old : tracked) {
            boolean still = false;
            for (MediaController n : list) if (n.getSessionToken().equals(old.getSessionToken())) still = true;
            if (!still) {
                MediaController.Callback cb = cbs.remove(old.getSessionToken());
                if (cb != null) try { old.unregisterCallback(cb); } catch (Throwable ignored) { }
            }
        }
        tracked.clear();
        tracked.addAll(list);
        for (MediaController mc : list) {
            if (!cbs.containsKey(mc.getSessionToken())) {
                MediaController.Callback cb = new MediaController.Callback() {
                    @Override public void onPlaybackStateChanged(PlaybackState s) { scheduleRefresh(); }
                    @Override public void onMetadataChanged(MediaMetadata m) { scheduleRefresh(); }
                    @Override public void onSessionDestroyed() { scheduleRefresh(); }
                };
                cbs.put(mc.getSessionToken(), cb);
                mc.registerCallback(cb, h);
            }
        }
        refreshMediaR.run();
    }

    private void scheduleRefresh() {
        h.removeCallbacks(refreshMediaR);
        h.postDelayed(refreshMediaR, 80);   // 合并连续回调,避免界面频繁重建
    }

    private final Runnable refreshMediaR = new Runnable() {
        @Override public void run() { refreshMedia(); }
    };

    private void refreshMedia() {
        MediaController best = null;
        for (MediaController mc : tracked) {
            PlaybackState ps = mc.getPlaybackState();
            if (ps != null && (ps.getState() == PlaybackState.STATE_PLAYING || ps.getState() == PlaybackState.STATE_BUFFERING)) { best = mc; break; }
        }
        if (best == null) {
            for (MediaController mc : tracked) {
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PAUSED) { best = mc; break; }
            }
        }
        MediaInfo prev = media;
        if (best == null) {
            media = null;
            activeCtl = null;
        } else {
            activeCtl = best;
            PlaybackState ps = best.getPlaybackState();
            MediaMetadata md = best.getMetadata();
            MediaInfo m = new MediaInfo();
            m.pkg = best.getPackageName();
            m.state = ps.getState();
            m.position = ps.getPosition();
            m.updateTime = ps.getLastPositionUpdateTime();
            m.speed = ps.getPlaybackSpeed();
            m.actions = ps.getActions();
            if (md != null) {
                m.title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                m.artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (m.artist == null) m.artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                if (m.artist == null) m.artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
                m.duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            }
            m.key = m.pkg + "|" + m.title + "|" + m.artist + "|" + m.duration;
            if (prev != null && m.key.equals(prev.key) && prev.art != null) {
                m.art = prev.art;
            } else if (md != null) {
                Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (b != null) m.art = shrink(b);
            }
            if (prev != null && prev.pkg != null && prev.pkg.equals(m.pkg) && prev.appIcon != null) m.appIcon = prev.appIcon;
            else {
                try { m.appIcon = app.getPackageManager().getApplicationIcon(m.pkg); } catch (Throwable ignored) { }
            }
            if (m.state == PlaybackState.STATE_PAUSED) {
                m.pausedAt = (prev != null && prev.state == PlaybackState.STATE_PAUSED && m.pkg.equals(prev.pkg))
                        ? prev.pausedAt : SystemClock.elapsedRealtime();
            }
            media = m;
        }
        onMediaChanged();
    }

    private Bitmap shrink(Bitmap b) {
        int max = 256;
        if (b.getWidth() <= max && b.getHeight() <= max) return b;
        float s = max / (float) Math.max(b.getWidth(), b.getHeight());
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * s)), Math.max(1, Math.round(b.getHeight() * s)), true);
    }

    private final Runnable mediaExpireR = new Runnable() {
        @Override public void run() { if (mode == MEDIA_C) goBase(); }
    };

    private void onMediaChanged() {
        h.removeCallbacks(mediaExpireR);
        MediaInfo m = media;
        if (m != null && m.state == PlaybackState.STATE_PAUSED) {
            long left = Prefs.i(Prefs.MEDIA_KEEP) * 1000L - (SystemClock.elapsedRealtime() - m.pausedAt);
            h.postDelayed(mediaExpireR, Math.max(100, left + 50));
        }
        if (svc == null) return;
        if (mode == MEDIA_X) {
            if (!mediaVisible()) { goBase(); return; }
            if (island.content() instanceof Panels.MediaPanel) ((Panels.MediaPanel) island.content()).bind(curMedia());
            updateTick();
        } else if (isBase(mode)) {
            mode = baseMode();
            render(true);
        }
    }

    void mediaPrev() {
        if (activeCtl != null && demoMedia == null) activeCtl.getTransportControls().skipToPrevious();
    }

    void mediaNext() {
        if (activeCtl != null && demoMedia == null) activeCtl.getTransportControls().skipToNext();
    }

    void mediaToggle() {
        if (activeCtl == null || demoMedia != null) return;
        if (media != null && media.playing()) activeCtl.getTransportControls().pause();
        else activeCtl.getTransportControls().play();
    }

    void mediaSeek(float f) {
        MediaInfo m = curMedia();
        if (activeCtl != null && demoMedia == null && m != null && m.duration > 0) {
            activeCtl.getTransportControls().seekTo((long) (m.duration * f));
        }
    }

    void mediaOpen() {
        if (demoMedia != null) return;
        try {
            PendingIntent pi = activeCtl != null ? activeCtl.getSessionActivity() : null;
            if (pi != null) send(pi);
            else if (media != null) {
                Intent li = app.getPackageManager().getLaunchIntentForPackage(media.pkg);
                if (li != null) { li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); app.startActivity(li); }
            }
        } catch (Throwable ignored) { }
        goBase();
    }

    // ═════════════════ 设置页预览 ═════════════════
    private final Runnable previewR = new Runnable() {
        @Override public void run() {
            previewUntil = 0;
            if (isBase(mode)) { mode = baseMode(); render(true); }
        }
    };

    /** 设置变化时调用:让用户立刻看到效果 */
    void preview(int kind) {
        if (svc == null) return;
        if (kind == PREVIEW_PILL) {
            previewUntil = SystemClock.uptimeMillis() + 2500;
            h.removeCallbacks(previewR);
            h.postDelayed(previewR, 2600);
            if (isBase(mode)) mode = baseMode();
            render(false);
        } else {
            if (mode == ALERT && current != null && "demo".equals(current.key)) { render(false); armCollapse(Prefs.i(Prefs.DURATION) * 1000L); }
            else demoAlert();
        }
    }

    void demoAlert() {
        if (svc == null) return;
        Alert a = new Alert();
        a.key = "demo";
        a.app = "预览";
        a.title = "灵动岛";
        a.text = "这是一条预览通知,可用来调整大小、颜色和显示时长。";
        try { a.icon = app.getPackageManager().getApplicationIcon(app.getPackageName()); } catch (Throwable ignored) { }
        queue.clear();
        showAlert(a);
    }

    void demoMenu() {
        if (svc == null) return;
        showMenu();
    }

    void demoMedia() {
        if (svc == null) return;
        MediaInfo m = new MediaInfo();
        m.demo = true;
        m.pkg = app.getPackageName();
        m.title = "示例歌曲";
        m.artist = "灵动岛";
        m.duration = 215000;
        m.position = 62000;
        m.state = PlaybackState.STATE_PLAYING;
        m.updateTime = SystemClock.elapsedRealtime();
        try { m.appIcon = app.getPackageManager().getApplicationIcon(m.pkg); } catch (Throwable ignored) { }
        demoMedia = m;
        mode = MEDIA_X;
        render(true);
        armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
    }
}
