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
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.media.AudioAttributes;
import android.media.AudioPlaybackConfiguration;
import android.media.Rating;
import android.content.pm.ApplicationInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.provider.Settings;
import java.util.regex.Pattern;
import android.graphics.Color;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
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
import android.os.IBinder;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.ResultReceiver;
import android.view.KeyEvent;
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
import java.util.HashSet;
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
    static final int PREVIEW_PILL = 0, PREVIEW_EXPANDED = 1, PREVIEW_MEDIA = 2;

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
    /** 最近消息栈(最新在前):展开通知时在底部左右滑动切换 */
    private final ArrayList<Alert> recent = new ArrayList<>();
    private static final int RECENT_MAX = 8;
    // 紧凑态左右滑"暂时隐藏"的活动
    private String hiddenMediaKey;
    private final HashSet<String> hiddenLives = new HashSet<>();
    // 分离小圆岛
    private View bubble;
    private boolean bubbleOn, bubbleMedia;
    private Alert bubbleLive;
    // 静音 / 勿扰 / 耳机
    private int lastRinger = -1, lastDnd = -1;
    private AudioManager audio;
    private final HashSet<Integer> knownAudio = new HashSet<>();
    private String lastAudioName;
    private long lastAudioAt;
    // 媒体:喜欢 / 播放模式(本地记录,用于应用不回报状态时)
    private final HashMap<String, Boolean> likedLocal = new HashMap<>();
    private final HashSet<String> likeByName = new HashSet<>();
    private final HashMap<String, Integer> modeByPkg = new HashMap<>();
    // MediaSessionCompat 的"扩展接口"(用来读取真实的 循环/随机 状态)
    private final HashMap<MediaSession.Token, IBinder> extraBinders = new HashMap<>();
    private final HashSet<MediaSession.Token> extraAsked = new HashSet<>();
    // 媒体通知上的按钮(部分国产音乐应用只在通知里提供 喜欢/播放模式)
    private final HashMap<String, PendingIntent> notifModePi = new HashMap<>(), notifLikePi = new HashMap<>();
    private long skipGraceUntil;
    // 任意来源的播放检测(系统音频回调,无需权限;不请求音频焦点,不影响播放)
    private boolean audioActive;
    private long audioStopAt;
    private String fgPkg, audioPkg, homePkg;
    private final HashSet<String> imePkgs = new HashSet<>();
    private static final long AUDIO_GRACE = 2500;
    private int modeBeforeTap = -2;
    // 蓝牙
    private final LinkedHashMap<String, String> btConnected = new LinkedHashMap<>();
    private final HashMap<String, Integer> btBattery = new HashMap<>();
    private final HashMap<String, Long> btLastEvt = new HashMap<>();
    private static final String ACTION_BT_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BT_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL";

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
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(rcv, f, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(rcv, f);

        // 蓝牙广播由蓝牙进程(非 system_server)发出,且均为受保护广播,需用 EXPORTED 才能收到
        IntentFilter bf = new IntentFilter();
        bf.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        bf.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        bf.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        bf.addAction(ACTION_BT_BATTERY);
        try {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(btRcv, bf, Context.RECEIVER_EXPORTED);
            else app.registerReceiver(btRcv, bf);
        } catch (Throwable ignored) { }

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

        try {
            audio = (AudioManager) s.getSystemService(Context.AUDIO_SERVICE);
            lastRinger = audio.getRingerMode();
            knownAudio.clear();
            for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) knownAudio.add(d.getId());
            audio.registerAudioDeviceCallback(audioCb, h);
            audio.registerAudioPlaybackCallback(playCb, h);
            onAudioConfigs(audio.getActivePlaybackConfigurations());
        } catch (Throwable ignored) { }
        try {
            Intent hi = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = s.getPackageManager().resolveActivity(hi, 0);
            homePkg = ri != null && ri.activityInfo != null ? ri.activityInfo.packageName : null;
            InputMethodManager imm = (InputMethodManager) s.getSystemService(Context.INPUT_METHOD_SERVICE);
            imePkgs.clear();
            for (InputMethodInfo ii : imm.getEnabledInputMethodList()) imePkgs.add(ii.getPackageName());
        } catch (Throwable ignored) { }
        try {
            NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
            lastDnd = nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL ? 0 : 1;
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
            try { app.unregisterReceiver(btRcv); } catch (Throwable ignored) { }
            try { if (cam != null && camId != null) cam.unregisterTorchCallback(torchCb); } catch (Throwable ignored) { }
            try { if (audio != null) audio.unregisterAudioDeviceCallback(audioCb); } catch (Throwable ignored) { }
            try { if (audio != null) audio.unregisterAudioPlaybackCallback(playCb); } catch (Throwable ignored) { }
            try { wm.removeView(root); } catch (Throwable ignored) { }
        }
        svc = null;
        root = null;
        island = null;
        bubble = null;
        bubbleOn = false;
        lives.remove("demo-live");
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
            } else if ("android.media.VOLUME_CHANGED_ACTION".equals(a)) {
                if (mode == MEDIA_X && island != null && island.content() instanceof Panels.MediaPanel) {
                    ((Panels.MediaPanel) island.content()).updateVolume();
                }
            } else if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(a)) {
                if (isInitialStickyBroadcast()) return;
                int m = i.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1);
                if (m < 0 || m == lastRinger) return;
                lastRinger = m;
                if (mode == MENU) render(false);
                if (!Prefs.b(Prefs.SHOW_RINGER) || !screenOn) return;
                Alert al = new Alert();
                al.kind = Alert.RINGER;
                al.key = "ringer";
                al.level = m;
                al.title = m == AudioManager.RINGER_MODE_VIBRATE ? "振动模式" : "静音模式";
                al.text = m == AudioManager.RINGER_MODE_NORMAL ? "关闭" : "开启";
                postAlert(al);
            } else if (NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED.equals(a)) {
                int on;
                try {
                    NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                    on = nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL ? 0 : 1;
                } catch (Throwable t) { return; }
                if (on == lastDnd) return;
                lastDnd = on;
                if (!Prefs.b(Prefs.SHOW_RINGER) || !screenOn) return;
                Alert al = new Alert();
                al.kind = Alert.DND;
                al.key = "dnd";
                al.level = on;
                al.title = "勿扰模式";
                al.text = on == 1 ? "开启" : "关闭";
                postAlert(al);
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

    /** 耳机 / 蓝牙音频设备连接(无需蓝牙权限,系统音频路由回调) */
    private final AudioDeviceCallback audioCb = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
            for (AudioDeviceInfo d : added) {
                if (!d.isSink() || !knownAudio.add(d.getId())) continue;
                int t = d.getType();
                boolean bt = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 /* BLE_HEADSET */ || t == 27 /* BLE_SPEAKER */;
                boolean wired = t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET;
                if (!bt && !wired) continue;
                if (bt && hasBtPerm() && Prefs.b(Prefs.SHOW_BT)) continue;   // 蓝牙设备由蓝牙连接弹窗负责
                CharSequence pn = d.getProductName();
                String name = pn != null && pn.length() > 0 && !Build.MODEL.contentEquals(pn) ? pn.toString() : (bt ? "蓝牙耳机" : "耳机");
                long now = SystemClock.uptimeMillis();
                if (name.equals(lastAudioName) && now - lastAudioAt < 4000) continue;   // A2DP/SCO 重复上报
                lastAudioName = name;
                lastAudioAt = now;
                if (!Prefs.b(Prefs.SHOW_AUDIO) || !screenOn) continue;
                Alert al = new Alert();
                al.kind = Alert.AUDIO;
                al.key = "audio";
                al.title = name;
                al.text = "已连接";
                postAlert(al);
            }
            refreshOutputChip();
        }

        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            for (AudioDeviceInfo d : removed) knownAudio.remove(d.getId());
            refreshOutputChip();
        }
    };

    private void refreshOutputChip() {
        if (mode == MEDIA_X && island != null && island.content() instanceof Panels.MediaPanel) {
            ((Panels.MediaPanel) island.content()).updateOutput();
        }
    }

    // ═════════════════ 蓝牙设备 ═════════════════
    boolean hasBtPerm() {
        return Build.VERSION.SDK_INT < 31
                || app.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean btEnabled() {
        try {
            BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
            return bm != null && bm.getAdapter() != null && bm.getAdapter().isEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 快捷菜单"蓝牙"按钮下方的文字:已连接设备名 或 开/关 */
    private String btLabel() {
        String last = null;
        for (String n : btConnected.values()) last = n;
        if (last != null) return last;
        return btEnabled() ? "蓝牙" : "蓝牙已关";
    }

    private static String btName(BluetoothDevice d) {
        String n = null;
        try { if (Build.VERSION.SDK_INT >= 30) n = d.getAlias(); } catch (Throwable ignored) { }
        try { if (n == null || n.isEmpty()) n = d.getName(); } catch (Throwable ignored) { }
        return n == null || n.isEmpty() ? "蓝牙设备" : n;
    }

    private static int btType(BluetoothDevice d) {
        try {
            BluetoothClass bc = d.getBluetoothClass();
            if (bc == null) return Alert.DEV_GENERIC;
            int dc = bc.getDeviceClass();
            switch (bc.getMajorDeviceClass()) {
                case BluetoothClass.Device.Major.AUDIO_VIDEO:
                    if (dc == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) return Alert.DEV_CAR;
                    if (dc == BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER || dc == BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO
                            || dc == BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO) return Alert.DEV_SPEAKER;
                    return Alert.DEV_HEADPHONES;
                case BluetoothClass.Device.Major.WEARABLE: return Alert.DEV_WATCH;
                case BluetoothClass.Device.Major.PERIPHERAL: return Alert.DEV_KEYBOARD;
                case BluetoothClass.Device.Major.PHONE: return Alert.DEV_PHONE;
                case BluetoothClass.Device.Major.COMPUTER: return Alert.DEV_COMPUTER;
                default: return Alert.DEV_GENERIC;
            }
        } catch (Throwable t) {
            return Alert.DEV_GENERIC;
        }
    }

    /** 电量:系统未公开接口,部分设备/系统可用;拿不到返回 -1(随后可能通过广播补上) */
    private static int btBatteryOf(BluetoothDevice d) {
        try {
            Object v = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d);
            return v instanceof Integer ? (Integer) v : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private final BroadcastReceiver btRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) {
                int st = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
                if (st == BluetoothAdapter.STATE_OFF) btConnected.clear();
                if (mode == MENU) render(false);
                return;
            }
            BluetoothDevice d;
            try {
                d = Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                        : (BluetoothDevice) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            } catch (Throwable t) { d = null; }
            if (d == null) return;
            String addr = d.getAddress();
            if (ACTION_BT_BATTERY.equals(a)) {
                int lv = i.getIntExtra(EXTRA_BT_BATTERY, -1);
                if (lv < 0) return;
                btBattery.put(addr, lv);
                if (mode == ALERT && current != null && current.kind == Alert.BT && addr.equals(current.address) && current.level != lv) {
                    current.level = lv;
                    if (island != null && !island.busy()) render(false);
                }
                return;
            }
            boolean on = BluetoothDevice.ACTION_ACL_CONNECTED.equals(a);
            // 同一设备的 经典/LE 两条链路会各报一次:5 秒内去重
            long now = SystemClock.uptimeMillis();
            Long last = btLastEvt.get(addr + on);
            btLastEvt.put(addr + on, now);
            if (on && last != null && now - last < 5000) return;
            String name = btName(d);
            if (on) {
                btConnected.remove(addr);
                btConnected.put(addr, name);
            } else {
                if (btConnected.remove(addr) == null && last != null && now - last < 5000) return;
            }
            if (mode == MENU) render(false);
            refreshOutputChip();
            if (!screenOn) return;
            if (on && !Prefs.b(Prefs.SHOW_BT)) return;
            if (!on && !Prefs.b(Prefs.BT_OFF_TIP)) return;
            Alert al = new Alert();
            al.kind = on ? Alert.BT : Alert.BT_OFF;
            al.key = "bt";
            al.address = addr;
            al.title = name;
            al.text = on ? "已连接" : "已断开";
            al.dev = btType(d);
            int lv = btBatteryOf(d);
            if (lv < 0) { Integer cached = btBattery.get(addr); lv = cached != null ? cached : -1; }
            al.level = lv;
            lastAudioName = name;      // 避免与"耳机连接"重复提示
            lastAudioAt = now;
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
        if (!m.demo && m.key != null && m.key.equals(hiddenMediaKey)) return false;
        if (m.generic) return audioOn();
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
            if (hiddenLives.contains(a.key)) continue;
            if (best == null || a.call || !best.call) best = a;
        }
        return best;
    }

    /** 第二个可见的实时活动(分离小圆岛用) */
    private Alert secondLive(Alert primary) {
        Alert r = null;
        for (Alert a : lives.values()) {
            if (a == primary || hiddenLives.contains(a.key)) continue;
            r = a;
        }
        return r;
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
        for (int i = recent.size() - 1; i >= 0; i--) if (recent.get(i).demo) recent.remove(i);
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
                || (mode == MEDIA_C && !mediaVisible())) {
            mode = baseMode();
        }
        View v;
        int tw, th;
        boolean expanded = false;
        switch (mode) {
            case MEDIA_C: {
                int mw = Math.min(Ui.dp(Prefs.i(Prefs.MEDIA_W)), sw - Ui.dp(16));
                int mh = Ui.dp(Prefs.i(Prefs.MEDIA_H));
                v = new Panels.CompactMedia(c, curMedia(), mw, mh);
                tw = mw; th = mh;
                break;
            }
            case LIVE_C: {
                Alert a = bestLive();
                v = new Panels.CompactLive(c, a, compactW, idleH);
                tw = compactW; th = idleH;
                break;
            }
            case ALERT:
                if (current.kind == Alert.BT) {   // 蓝牙设备连接卡片(iOS AirPods 弹窗风格)
                    v = new Panels.DevicePanel(c, current);
                    tw = Math.min(expW, Ui.dp(330));
                    th = 0;
                    expanded = true;
                } else if (current.kind == Alert.NOTIF) {
                    int idx = recentIndex(current.key);
                    v = new Panels.AlertPanel(c, current, Math.max(0, idx), idx >= 0 ? recent.size() : 0);
                    tw = expW;
                    th = 0;
                    expanded = true;
                } else {   // 横向小胶囊(iOS 充电/静音样式):高度不变,只横向拉长
                    th = Math.max(idleH, Ui.dp(30));
                    tw = Math.min(expW, Math.max(compactW + Ui.dp(70), Ui.dp(250)));
                    v = new Panels.StatusPill(c, current, th);
                }
                break;
            case MEDIA_X:
                v = new Panels.MediaPanel(c, curMedia());
                tw = expW; th = 0;
                expanded = true;
                break;
            case LIVE_X:
                v = new Panels.AlertPanel(c, liveShown);
                tw = expW; th = 0;
                expanded = true;
                break;
            case MENU: {
                AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                v = new Panels.MenuPanel(c, menuIds(), torchOn, am.getRingerMode(), btEnabled(), btLabel());
                tw = expW; th = 0;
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
        }

        // ── 分离小圆岛:两个活动同时存在时(iOS 同款),第二个活动显示为右侧小圆 ──
        View bub = null;
        bubbleLive = null;
        bubbleMedia = false;
        if (Prefs.b(Prefs.SPLIT) && (mode == MEDIA_C || mode == LIVE_C)) {
            if (mode == MEDIA_C) bubbleLive = bestLive();
            else if (mediaVisible()) bubbleMedia = true;
            else bubbleLive = secondLive(bestLive());
            if (bubbleMedia) bub = new Panels.Bubble(c, curMedia(), null, th);
            else if (bubbleLive != null) bub = new Panels.Bubble(c, null, bubbleLive, th);
            if (bub != null) {
                bub.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View vv) { onBubbleTap(); }
                });
            }
        }
        int gap = Ui.dp(7);
        int extra = bub != null ? gap + th : 0;
        final int winW = tw + extra, winH = th;
        final int x = Ui.dp(Prefs.i(Prefs.X)), y = Ui.dp(Prefs.i(Prefs.Y));
        final int winX = x + extra / 2;
        final int fl = flagsFor(mode);

        island.setRadius(Ui.dp(Prefs.i(Prefs.RADIUS)));
        boolean show = mode != IDLE || idleVisible();
        island.setBackgroundColor(show ? Prefs.i(Prefs.BG) : 0);

        // 收回:直接切换到目标尺寸(无动画,避免抖动);只有展开变大时才播放动画
        boolean grow = island.curW() <= 0 || (tw >= island.curW() && th >= island.curH());
        removeBubble();
        applyWindow(winW, winH, winX, y, fl);
        island.setGravityStart(bub != null);
        addBubble(bub, th);
        island.transition(v, tw, th, allowAnim && grow, null);
        updateTick();
    }

    private void applyWindow(int w, int hh, int x, int y, int fl) {
        if (w != lastW || hh != lastH || x != lastX || y != lastY || fl != lastFlags) {
            lp.width = w; lp.height = hh; lp.x = x; lp.y = y; lp.flags = fl;
            lastW = w; lastH = hh; lastX = x; lastY = y; lastFlags = fl;
            try { wm.updateViewLayout(root, lp); } catch (Throwable ignored) { }
        }
    }

    private void removeBubble() {
        if (bubble != null && root != null) root.removeView(bubble);
        bubble = null;
        bubbleOn = false;
    }

    private void addBubble(View b, int size) {
        removeBubble();
        if (b == null || root == null) return;
        bubble = b;
        bubbleOn = true;
        root.addView(b, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.END));
        b.setScaleX(0.4f);
        b.setScaleY(0.4f);
        b.setAlpha(0f);
        b.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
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

    /** 手指按住时暂停自动收起(iOS:触摸中的通知不会消失),松手后重新计时 */
    void touchDown() {
        if (mode == ALERT) h.removeCallbacks(collapseR);
        else touchUp();
    }

    void touchUp() {
        if (mode == ALERT) armCollapse(alertMs(current));
        else if (mode == MEDIA_X || mode == MENU || (mode == LIVE_X && !stickyLive)) {
            armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
        }
    }

    private long alertMs(Alert a) {
        long ms = Prefs.i(Prefs.DURATION) * 1000L;
        if (a != null && a.kind == Alert.BT) ms = Math.max(4000, Math.min(ms, 5000));
        else if (a != null && a.kind != Alert.NOTIF) ms = Math.min(ms, 3000);
        return ms;
    }

    // ═════════════════ 通知 / 提示 ═════════════════
    private void postAlert(Alert a) {
        if (a.kind == Alert.NOTIF) addRecent(a);
        if (svc == null || !screenOn) return;
        if (mode == ALERT) {
            if (current != null && current.key != null && current.key.equals(a.key)) { showAlert(a); return; }
            removeQueued(a.key);
            if (queue.size() < 6) queue.add(a);
            // 更新分页圆点数量
            if (current != null && current.kind == Alert.NOTIF && a.kind == Alert.NOTIF && !island.busy()) render(false);
            return;
        }
        showAlert(a);
    }

    private void showAlert(Alert a) {
        current = a;
        removeQueued(a.key);
        mode = ALERT;
        stickyLive = false;
        render(true);
        armCollapse(alertMs(a));
    }

    private void nextAlertOrBase() {
        Alert n = queue.poll();
        if (n != null) showAlert(n); else { current = null; goBase(); }
    }

    // ── 最近消息栈 ──
    private int recentIndex(String key) {
        if (key == null) return -1;
        for (int i = 0; i < recent.size(); i++) if (key.equals(recent.get(i).key)) return i;
        return -1;
    }

    private void addRecent(Alert a) {
        int i = recentIndex(a.key);
        if (i >= 0) recent.remove(i);
        recent.add(0, a);
        while (recent.size() > RECENT_MAX) recent.remove(recent.size() - 1);
    }

    private boolean removeRecent(String key) {
        int i = recentIndex(key);
        if (i < 0) return false;
        recent.remove(i);
        return true;
    }

    private void removeQueued(String key) {
        if (key == null) return;
        java.util.Iterator<Alert> it = queue.iterator();
        while (it.hasNext()) if (key.equals(it.next().key)) it.remove();
    }

    void onNotification(Context ctx, StatusBarNotification sbn, int importance, boolean initial) {
        try {
            String pkg = sbn.getPackageName();
            if (pkg.equals(ctx.getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null) return;
            Bundle ex = n.extras;
            if (ex != null && ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
                captureMediaNotifActions(pkg, n);
                scheduleRefresh();     // 有的应用切歌时只更新通知,会话回调来得晚
                return;
            }
            if (Notification.CATEGORY_TRANSPORT.equals(n.category)) return;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
            boolean chrono = ex != null && ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
            boolean call = Notification.CATEGORY_CALL.equals(n.category);
            int pMax = ex != null ? ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0) : 0;
            boolean progress = ongoing && pMax > 0 && ex != null && !ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
                    && Prefs.b(Prefs.SHOW_PROGRESS) && !Prefs.blocked(pkg);

            if (call || (ongoing && chrono) || progress) {
                Alert a = build(ctx, sbn, call);
                a.call = call;
                a.chrono = chrono;
                if (progress && !chrono && !call) {
                    a.progress = Math.max(0, Math.min(100, Math.round(ex.getInt(Notification.EXTRA_PROGRESS, 0) * 100f / pMax)));
                }
                onLive(a);
                return;
            }
            // 原本是实时活动、现在不再满足(下载完成 / 计时结束):移出
            if (lives.containsKey(sbn.getKey())) onLiveEnded(sbn.getKey());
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
        removeQueued(key);
        boolean inRecent = removeRecent(key);
        if (lives.containsKey(key)) { onLiveEnded(key); return; }
        if (mode == ALERT && current != null && key.equals(current.key)) nextAlertOrBase();
        else if (inRecent && mode == ALERT && current != null && current.kind == Alert.NOTIF && island != null && !island.busy()) render(false);
    }

    private void onLiveEnded(String key) {
        lives.remove(key);
        hiddenLives.remove(key);
        if (liveShown != null && key.equals(liveShown.key)) {
            liveShown = null;
            if (mode == LIVE_X) { goBase(); return; }
        }
        if (isBase(mode)) { mode = baseMode(); render(true); }
    }

    private void onLive(Alert a) {
        Alert old = lives.put(a.key, a);
        if (old != null && old.call && !old.chrono && a.chrono) hiddenLives.remove(a.key);   // 接通后重新显示
        if (svc == null || !screenOn) return;
        // 进度更新:原地刷新紧凑视图,不重建
        if (old != null && mode == LIVE_C && island.content() instanceof Panels.CompactLive
                && a.key.equals(((Panels.CompactLive) island.content()).key()) && bestLive() == a
                && old.chrono == a.chrono && old.call == a.call) {
            ((Panels.CompactLive) island.content()).update(a);
            return;
        }
        if (old != null && mode == LIVE_C && !a.call && bestLive() != a && bubbleLive != null && a.key.equals(bubbleLive.key)
                && old.progress / 5 == a.progress / 5) {
            return;   // 小圆岛进度变化很小时不重绘,省电
        }
        if (a.call && !a.chrono) {            // 来电响铃:自动展开并常驻
            liveShown = a;
            stickyLive = true;
            mode = LIVE_X;
            h.removeCallbacks(collapseR);
            render(true);
        } else if (mode == LIVE_X && liveShown != null && a.key.equals(liveShown.key)) {
            if (a.call && a.chrono && (old == null || !old.chrono)) goBack(a);   // 来电接通 → 收为紧凑计时
            else { liveShown = a; render(false); }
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
        a.postTime = sbn.getPostTime();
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
                if (current != null && (current.kind == Alert.BT || current.kind == Alert.BT_OFF)) {
                    nextAlertOrBase();
                    openBtSettings();
                    break;
                }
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

    /** 下滑:紧凑态展开(与点按相同) */
    void onSwipeDown() {
        if (mode == MEDIA_C || mode == LIVE_C || (mode == IDLE && Prefs.b(Prefs.IDLE_MENU))) onTap();
    }

    boolean canSwipeDown() { return mode == MEDIA_C || mode == LIVE_C || (mode == IDLE && Prefs.b(Prefs.IDLE_MENU)); }

    /** 左右滑消去:通知、所有展开态、以及紧凑态的媒体/实时活动 */
    boolean canSwipeH() { return mode != IDLE; }

    /** 展开通知且最近消息不止一条:底部区域左右滑切换 */
    boolean canSwitch() {
        return mode == ALERT && current != null && current.kind == Alert.NOTIF
                && recentIndex(current.key) >= 0 && recent.size() > 1;
    }

    /** dir = +1 更早的一条(左滑),-1 更新的一条(右滑) */
    boolean hasPage(int dir) {
        if (!canSwitch()) return false;
        int ni = recentIndex(current.key) + dir;
        return ni >= 0 && ni < recent.size();
    }

    void onSwitch(int dir) {
        if (!hasPage(dir)) return;
        haptic();
        Alert n = recent.get(recentIndex(current.key) + dir);
        current = n;
        removeQueued(n.key);   // 已经看过,不再自动弹出
        render(true);
        armCollapse(alertMs(n));
    }

    /** 左右滑出后:通知 → 消去(移出消息栈,可选清除系统通知);紧凑活动 → 暂时隐藏;展开态 → 收起 */
    void onSwipeDismiss() {
        haptic();
        switch (mode) {
            case ALERT: {
                Alert a = current;
                if (a != null) {
                    removeRecent(a.key);
                    removeQueued(a.key);
                    lastHash.remove(a.key);
                    if (a.kind == Alert.NOTIF && !a.demo && Prefs.b(Prefs.SWIPE_CLEAR)) IslandNotificationListener.cancel(a.key);
                }
                nextAlertOrBase();
                break;
            }
            case MEDIA_C: {
                MediaInfo m = curMedia();
                if (m != null) { if (m.demo) demoMedia = null; else hiddenMediaKey = m.key; }
                goBase();
                break;
            }
            case LIVE_C: {
                Alert lv = bestLive();
                if (lv != null) { if (lv.demo) lives.remove(lv.key); else hiddenLives.add(lv.key); }
                goBase();
                break;
            }
            default:
                goBase();
        }
    }

    /** 点分离小圆岛:展开第二个活动 */
    void onBubbleTap() {
        haptic();
        if (bubbleMedia && curMedia() != null) {
            mode = MEDIA_X;
            render(true);
            armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
        } else if (bubbleLive != null) {
            liveShown = bubbleLive;
            stickyLive = false;
            mode = LIVE_X;
            render(true);
            armCollapse(Prefs.i(Prefs.MENU_TIMEOUT) * 1000L);
        }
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
            case "bluetooth":
                goBase();
                openBtSettings();
                break;
            case "output":
                openOutputSwitcher();
                break;
            case "camera":
                goBase();
                try {
                    Intent ci = new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
                    ci.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    (svc != null ? svc : app).startActivity(ci);
                } catch (Throwable t) { toast("没有找到相机应用"); }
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
        extraBinders.clear();
        extraAsked.clear();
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
                extraBinders.remove(old.getSessionToken());
                extraAsked.remove(old.getSessionToken());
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

    private static final Pattern P_NOTIF_MODE = Pattern.compile("(?i)(repeat|loop|shuffle|random|循环|单曲|随机|顺序|播放模式|play ?mode)");
    private static final Pattern P_NOTIF_LIKE = Pattern.compile("(?i)(like|love|heart|favou?rite|喜欢|收藏|红心)");

    private void captureMediaNotifActions(String pkg, Notification n) {
        PendingIntent mode = null, like = null;
        if (n.actions != null) for (Notification.Action ac : n.actions) {
            if (ac == null || ac.actionIntent == null || ac.title == null) continue;
            String t = ac.title.toString();
            if (mode == null && P_NOTIF_MODE.matcher(t).find()) mode = ac.actionIntent;
            else if (like == null && P_NOTIF_LIKE.matcher(t).find() && !P_DISLIKE.matcher(t).find()) like = ac.actionIntent;
        }
        if (mode != null) notifModePi.put(pkg, mode); else notifModePi.remove(pkg);
        if (like != null) notifLikePi.put(pkg, like); else notifLikePi.remove(pkg);
    }

    private void scheduleRefresh() {
        h.removeCallbacks(refreshMediaR);
        h.postDelayed(refreshMediaR, 80);   // 合并连续回调,避免界面频繁重建
    }

    private final Runnable refreshMediaR = new Runnable() {
        @Override public void run() { refreshMedia(); }
    };

    private static int stateOf(MediaController mc) {
        try {
            PlaybackState ps = mc.getPlaybackState();
            return ps == null ? PlaybackState.STATE_NONE : ps.getState();
        } catch (Throwable t) {
            return PlaybackState.STATE_NONE;
        }
    }

    private void refreshMedia() {
        // 1) 优先保持当前会话(避免切歌的过渡状态里跳到别的应用)
        MediaController cur = null;
        if (activeCtl != null) {
            for (MediaController mc : tracked) if (mc.getSessionToken().equals(activeCtl.getSessionToken())) { cur = mc; break; }
        }
        boolean inGrace = SystemClock.uptimeMillis() < skipGraceUntil;
        MediaController best = null;
        if (cur != null && (MediaInfo.active(stateOf(cur)) || inGrace)) best = cur;
        if (best == null) for (MediaController mc : tracked) if (MediaInfo.active(stateOf(mc))) { best = mc; break; }
        if (best == null && cur != null && stateOf(cur) == PlaybackState.STATE_PAUSED) best = cur;
        if (best == null) for (MediaController mc : tracked) if (stateOf(mc) == PlaybackState.STATE_PAUSED) { best = mc; break; }
        MediaInfo prev = media;
        // 2) 有媒体声音在播放,但没有"播放中"的会话:
        //    - 来源应用有会话但状态没报对(NONE/STOPPED)→ 当作播放中,仍可控制该应用
        //    - 来源应用没有会话(视频/浏览器等)→ 只显示"正在播放",不发送任何控制
        boolean forcePlay = false;
        if ((best == null || !MediaInfo.active(stateOf(best))) && audioOn() && Prefs.b(Prefs.SHOW_ANY_AUDIO) && !inGrace) {
            MediaController same = null;
            if (audioPkg != null) for (MediaController mc : tracked) if (audioPkg.equals(mc.getPackageName())) { same = mc; break; }
            int ss = same != null ? stateOf(same) : -1;
            if (same != null && audioActive && ss != PlaybackState.STATE_PAUSED) {
                best = same;
                forcePlay = true;
            } else if (same == null && (best == null || stateOf(best) != PlaybackState.STATE_PAUSED || audioActive)
                    && (audioPkg == null || !isGame(audioPkg))) {
                activeCtl = null;
                media = genericMedia(prev);
                onMediaChanged();
                return;
            }
        }
        if (best == null && inGrace && prev != null) {
            // 切歌途中会话短暂消失/停止:保持原样,稍后再看
            h.removeCallbacks(refreshMediaR);
            h.postDelayed(refreshMediaR, Math.max(100, skipGraceUntil - SystemClock.uptimeMillis() + 50));
            return;
        }
        if (best == null) {
            media = null;
            activeCtl = null;
        } else {
            requestExtraBinder(best);
            activeCtl = best;
            PlaybackState ps = best.getPlaybackState();
            MediaMetadata md = best.getMetadata();
            MediaInfo m = new MediaInfo();
            m.pkg = best.getPackageName();
            if (ps == null) ps = new PlaybackState.Builder().setState(PlaybackState.STATE_NONE, 0, 1f).build();
            m.state = ps.getState();
            if (forcePlay) {   // 状态没报对:显示为播放中,进度不推算
                m.state = PlaybackState.STATE_PLAYING;
            }
            if (inGrace && !MediaInfo.active(m.state) && prev != null && prev.playing()) m.state = PlaybackState.STATE_BUFFERING;
            m.position = ps.getPosition();
            m.updateTime = ps.getLastPositionUpdateTime();
            m.speed = forcePlay ? 0f : ps.getPlaybackSpeed();
            m.actions = ps.getActions();
            if (md != null) {
                m.title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                m.artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (m.artist == null) m.artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                if (m.artist == null) m.artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
                m.duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            }
            if ((m.title == null || m.title.isEmpty()) && (m.artist == null || m.artist.isEmpty())) {
                m.title = label(app, m.pkg);    // 没有歌曲信息的应用(视频等):显示应用名
                m.artist = "正在播放";
            }
            m.key = m.pkg + "|" + m.title + "|" + m.artist + "|" + m.duration;
            parseMediaExtras(best, ps, md, m);
            // 封面:按应用提供的原图判断是否更换(有的应用先发新歌名、稍后才发新封面)
            Bitmap src = null;
            if (md != null) {
                src = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (src == null) src = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (src == null) src = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }
            if (src != null && prev != null && src == prev.artSrc) { m.art = prev.art; m.artSrc = prev.artSrc; }
            else if (src != null) { m.art = shrink(src); m.artSrc = src; }
            m.tint = (prev != null && m.art != null && m.art == prev.art && prev.tint != 0) ? prev.tint : dominant(m.art);
            if (prev != null && prev.pkg != null && prev.pkg.equals(m.pkg) && prev.appIcon != null) m.appIcon = prev.appIcon;
            else {
                try { m.appIcon = app.getPackageManager().getApplicationIcon(m.pkg); } catch (Throwable ignored) { }
            }
            if (m.state == PlaybackState.STATE_PAUSED) {
                m.pausedAt = (prev != null && prev.state == PlaybackState.STATE_PAUSED && m.pkg.equals(prev.pkg))
                        ? prev.pausedAt : SystemClock.elapsedRealtime();
                if (prev != null && prev.generic) m.pausedAt = 0;   // 视频等播放结束后,不让旧的暂停会话突然冒出来
            }
            media = m;
        }
        onMediaChanged();
    }

    /** 封面主色:缩成 12×12 后按饱和度加权平均,并保证在黑色背景上足够亮 */
    private static int dominant(Bitmap b) {
        if (b == null) return 0;
        try {
            Bitmap s = Bitmap.createScaledBitmap(b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b, 12, 12, true);
            float r = 0, g = 0, bl = 0, wsum = 0;
            float[] hsv = new float[3];
            for (int yy = 0; yy < 12; yy++) for (int xx = 0; xx < 12; xx++) {
                int c = s.getPixel(xx, yy);
                Color.colorToHSV(c, hsv);
                float w = 0.05f + hsv[1] * hsv[2];
                r += Color.red(c) * w; g += Color.green(c) * w; bl += Color.blue(c) * w; wsum += w;
            }
            int col = Color.rgb(Math.round(r / wsum), Math.round(g / wsum), Math.round(bl / wsum));
            Color.colorToHSV(col, hsv);
            if (hsv[1] < 0.18f) return 0;            // 接近灰色:用强调色
            hsv[1] = Math.min(1f, Math.max(hsv[1], 0.45f));
            hsv[2] = Math.max(hsv[2], 0.85f);
            return Color.HSVToColor(hsv);
        } catch (Throwable t) {
            return 0;
        }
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

    // ═════════════════ 媒体:喜欢 / 播放模式 / 音量 / 输出 ═════════════════
    // MediaSessionCompat(AndroidX)约定的命令,绝大多数音乐应用都支持
    private static final long ACTION_SET_REPEAT_MODE = 1L << 18, ACTION_SET_SHUFFLE_MODE = 1L << 21;
    private static final String CMD_REPEAT = "android.support.v4.media.session.action.SET_REPEAT_MODE",
            ARG_REPEAT = "android.support.v4.media.session.action.ARGUMENT_REPEAT_MODE",
            CMD_SHUFFLE = "android.support.v4.media.session.action.SET_SHUFFLE_MODE",
            ARG_SHUFFLE = "android.support.v4.media.session.action.ARGUMENT_SHUFFLE_MODE";
    private static final Pattern P_LIKE = Pattern.compile("(?i)(like|love|heart|favou?rite|喜欢|收藏|红心|♥|❤)");
    private static final Pattern P_DISLIKE = Pattern.compile("(?i)(dislike|thumbs? ?down|不喜欢|讨厌|trash)");
    private static final Pattern P_LIKED = Pattern.compile("(?i)(unlike|unlove|unfavou?rite|remove|取消|已喜欢|已收藏|^liked$|^loved$|^favou?rited$)");
    private static final Pattern P_MODE = Pattern.compile("(?i)(repeat|loop|shuffle|random|循环|单曲|随机|顺序|播放模式|play ?mode)");

    private static String caName(PlaybackState.CustomAction ca) {
        return ca.getName() == null ? "" : ca.getName().toString().trim();
    }

    static int modeFromName(String n) {
        if (n == null) return MediaInfo.MODE_UNKNOWN;
        if (Pattern.compile("(?i)(repeat.?one|single|单曲)").matcher(n).find()) return MediaInfo.MODE_ONE;
        if (Pattern.compile("(?i)(shuffle|random|随机)").matcher(n).find()) return MediaInfo.MODE_SHUFFLE;
        if (Pattern.compile("(?i)(顺序|order|sequen|no.?repeat|repeat.?off)").matcher(n).find()) return MediaInfo.MODE_ORDER;
        if (Pattern.compile("(?i)(repeat|loop|循环|列表)").matcher(n).find()) return MediaInfo.MODE_ALL;
        return MediaInfo.MODE_UNKNOWN;
    }

    private void parseMediaExtras(MediaController mc, PlaybackState ps, MediaMetadata md, MediaInfo m) {
        try {
            List<PlaybackState.CustomAction> cas = ps.getCustomActions();
            if (cas != null) for (PlaybackState.CustomAction ca : cas) {
                String nm = caName(ca) + " " + ca.getAction();
                if (m.likeAct == null && P_LIKE.matcher(nm).find() && !P_DISLIKE.matcher(nm).find()) m.likeAct = ca;
                else if (m.modeAct == null && P_MODE.matcher(nm).find()) m.modeAct = ca;
            }
        } catch (Throwable ignored) { }
        Boolean local = likedLocal.get(m.key);
        if (m.likeAct != null) {
            m.likeVia = MediaInfo.LIKE_CUSTOM;
            String n = caName(m.likeAct), id = m.likeAct.getAction();
            boolean byName = P_LIKED.matcher(n).find() || (id != null && Pattern.compile("(?i)(unlike|unfav|remove)").matcher(id).find());
            if (byName) likeByName.add(m.pkg);
            // 应用会随状态改名(喜欢 ↔ 取消喜欢)时以名称为准;否则用本地记录
            m.liked = byName || (!likeByName.contains(m.pkg) && local != null && local);
        } else if ((m.actions & PlaybackState.ACTION_SET_RATING) != 0) {
            int rt = mc.getRatingType();
            if (rt == Rating.RATING_HEART || rt == Rating.RATING_THUMB_UP_DOWN) {
                m.likeVia = MediaInfo.LIKE_RATING;
                m.ratingStyle = rt;
                Rating r = md != null ? md.getRating(MediaMetadata.METADATA_KEY_USER_RATING) : null;
                if (r != null && r.isRated()) m.liked = rt == Rating.RATING_HEART ? r.hasHeart() : r.isThumbUp();
                else m.liked = local != null && local;
            }
        }
        m.canRepeat = (m.actions & ACTION_SET_REPEAT_MODE) != 0;
        m.canShuffle = (m.actions & ACTION_SET_SHUFFLE_MODE) != 0;
        m.notifMode = notifModePi.get(m.pkg);
        m.notifLike = notifLikePi.get(m.pkg);
        if (m.likeVia == MediaInfo.LIKE_NONE && m.notifLike != null) {
            m.likeVia = MediaInfo.LIKE_NOTIF;
            Boolean lk = likedLocal.get(m.key);
            m.liked = lk != null && lk;
        }
        // 真实状态:MediaSessionCompat / Media3 的扩展接口
        int real = readRealMode(mc);
        if (real != MediaInfo.MODE_UNKNOWN) {
            m.playMode = real;
            m.modeReal = true;
            m.rep = lastRep;
            m.shuf = lastShuf;
            if (lastShuf == 1 || lastShuf == 2) m.canShuffle = true;
            return;
        }
        int byName = m.modeAct != null ? modeFromName(caName(m.modeAct) + " " + m.modeAct.getAction()) : MediaInfo.MODE_UNKNOWN;
        Integer pm = modeByPkg.get(m.pkg);
        m.playMode = byName != MediaInfo.MODE_UNKNOWN ? byName : (pm != null ? pm : MediaInfo.MODE_UNKNOWN);
        m.modeReal = byName != MediaInfo.MODE_UNKNOWN;
    }

    // ── MediaSessionCompat 扩展接口(IMediaSession) ──
    private static final String COMPAT_DESC = "android.support.v4.media.session.IMediaSession";
    private static final int TX_GET_REPEAT = 36, TX_GET_SHUFFLE = 47;

    private void requestExtraBinder(MediaController mc) {
        final MediaSession.Token tk = mc.getSessionToken();
        if (!extraAsked.add(tk)) return;
        try {
            mc.sendCommand("android.support.v4.media.session.command.GET_EXTRA_BINDER", null, new ResultReceiver(h) {
                @Override protected void onReceiveResult(int code, Bundle data) {
                    try {
                        IBinder b = data == null ? null : data.getBinder("android.support.v4.media.session.EXTRA_BINDER");
                        if (b != null) { extraBinders.put(tk, b); scheduleRefresh(); }
                    } catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    private static int compatInt(IBinder b, int tx) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(COMPAT_DESC);
            if (!b.transact(IBinder.FIRST_CALL_TRANSACTION + tx, d, r, 0)) return -1;
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private int lastRep = -1, lastShuf = -1;

    private int readRealMode(MediaController mc) {
        lastRep = lastShuf = -1;
        IBinder b = extraBinders.get(mc.getSessionToken());
        if (b == null || !b.isBinderAlive()) return MediaInfo.MODE_UNKNOWN;
        int rep = compatInt(b, TX_GET_REPEAT), shuf = compatInt(b, TX_GET_SHUFFLE);
        lastRep = rep;
        lastShuf = shuf;
        if (rep < 0 && shuf < 0) return MediaInfo.MODE_UNKNOWN;
        if (shuf == 1 || shuf == 2) return MediaInfo.MODE_SHUFFLE;
        if (rep == 1) return MediaInfo.MODE_ONE;
        if (rep == 2 || rep == 3) return MediaInfo.MODE_ALL;
        if (rep == 0) return MediaInfo.MODE_ORDER;
        return MediaInfo.MODE_UNKNOWN;
    }

    private Panels.MediaPanel mediaPanel() {
        return (mode == MEDIA_X && island != null && island.content() instanceof Panels.MediaPanel)
                ? (Panels.MediaPanel) island.content() : null;
    }

    void mediaLike() {
        MediaInfo m = curMedia();
        if (m == null || m.generic) return;
        haptic();
        boolean nv = !m.liked;
        if (!m.demo) {
            if (activeCtl == null) return;
            try {
                MediaController.TransportControls tc = activeCtl.getTransportControls();
                if (m.likeVia == MediaInfo.LIKE_CUSTOM && m.likeAct != null) tc.sendCustomAction(m.likeAct, null);
                else if (m.likeVia == MediaInfo.LIKE_NOTIF && m.notifLike != null) send(m.notifLike);
                else if (m.likeVia == MediaInfo.LIKE_RATING) {
                    tc.setRating(m.ratingStyle == Rating.RATING_HEART ? Rating.newHeartRating(nv)
                            : (nv ? Rating.newThumbRating(true) : Rating.newUnratedRating(Rating.RATING_THUMB_UP_DOWN)));
                } else return;
            } catch (Throwable t) { toast("该应用不支持"); return; }
            if (m.key != null) likedLocal.put(m.key, nv);
            if (likedLocal.size() > 200) likedLocal.clear();
        }
        m.liked = nv;
        Panels.MediaPanel p = mediaPanel();
        if (p != null) { p.bind(m); p.flash(nv ? "已喜欢" : "已取消喜欢"); }
    }

    private static int nextMode(int cur, boolean rep, boolean shuf) {
        ArrayList<Integer> seq = new ArrayList<>();
        if (rep) { seq.add(MediaInfo.MODE_ALL); seq.add(MediaInfo.MODE_ONE); }
        if (shuf) seq.add(MediaInfo.MODE_SHUFFLE);
        seq.add(MediaInfo.MODE_ORDER);
        int i = seq.indexOf(cur);
        return seq.get(i < 0 ? 0 : (i + 1) % seq.size());
    }

    /**
     * 循环按钮:列表循环 → 单曲循环 → 随机播放 → 顺序播放。
     * 以应用的真实状态为起点;发出命令后重新读取,确认应用是否真的切换了。
     */
    void mediaMode() {
        MediaInfo m = curMedia();
        if (m == null || m.generic) return;
        haptic();
        if (m.demo) {
            m.playMode = nextMode(m.playMode, true, true);
            Panels.MediaPanel p = mediaPanel();
            if (p != null) { p.bind(m); p.flash(Panels.modeName(m.playMode)); }
            return;
        }
        if (activeCtl == null) return;
        // 起点:读不到真实状态时,先刷新一次再算(避免第一次点按设置成应用当前已经是的模式)
        if (!m.modeReal) {
            int real = readRealMode(activeCtl);
            if (real != MediaInfo.MODE_UNKNOWN) { m.playMode = real; m.modeReal = true; m.canRepeat = true; }
        }
        MediaController.TransportControls tc = activeCtl.getTransportControls();
        int nm;
        try {
            boolean rep = m.canRepeat || (m.modeReal && !m.canShuffle), shuf = m.canShuffle;
            if (rep || shuf) {
                // 标准命令(MediaSessionCompat / Media3):只发应用支持、且确实需要改变的那一项
                nm = nextMode(m.playMode, rep, shuf);
                int tr = nm == MediaInfo.MODE_ONE ? 1 : nm == MediaInfo.MODE_ORDER ? 0 : 2;
                int ts = nm == MediaInfo.MODE_SHUFFLE ? 1 : 0;
                if (rep && (m.rep < 0 || m.rep != tr)) {
                    Bundle br = new Bundle();
                    br.putInt(ARG_REPEAT, tr);
                    tc.sendCustomAction(CMD_REPEAT, br);
                }
                if (shuf && (m.shuf < 0 || m.shuf != ts)) {
                    Bundle bs = new Bundle();
                    bs.putInt(ARG_SHUFFLE, ts);
                    tc.sendCustomAction(CMD_SHUFFLE, bs);
                }
            } else if (m.modeAct != null) {
                tc.sendCustomAction(m.modeAct, null);           // 应用自己的"播放模式"按钮
                nm = nextMode(m.playMode, true, true);
            } else if (m.notifMode != null) {
                send(m.notifMode);                               // 媒体通知上的"播放模式"按钮
                nm = nextMode(m.playMode, true, true);
            } else { toast("该应用不支持切换播放模式"); return; }
        } catch (Throwable t) { toast("该应用不支持切换播放模式"); return; }
        modeBeforeTap = m.modeReal ? m.playMode : -2;
        if (m.pkg != null) modeByPkg.put(m.pkg, nm);
        m.playMode = nm;
        Panels.MediaPanel p = mediaPanel();
        if (p != null) { p.bind(m); p.flash(Panels.modeName(nm)); }
        h.removeCallbacks(modeVerifyR);
        h.postDelayed(modeVerifyR, 600);
    }

    /** 发出命令 600ms 后:读取应用的真实模式并显示;没变化说明应用不接受这个命令 */
    private final Runnable modeVerifyR = new Runnable() {
        @Override public void run() {
            int before = modeBeforeTap;
            modeBeforeTap = -2;
            refreshMedia();
            MediaInfo m = curMedia();
            if (m == null || m.demo) return;
            Panels.MediaPanel p = mediaPanel();
            if (m.modeReal) {
                if (m.pkg != null) modeByPkg.put(m.pkg, m.playMode);
                if (p != null) {
                    p.bind(m);
                    p.flash(before != -2 && before == m.playMode ? "应用未响应切换" : Panels.modeName(m.playMode));
                }
            }
        }
    };

    // ═════════════════ 任意来源的播放检测 ═════════════════
    private boolean audioOn() {
        return audioActive || (audioStopAt > 0 && SystemClock.uptimeMillis() - audioStopAt < AUDIO_GRACE);
    }

    private final AudioManager.AudioPlaybackCallback playCb = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) { onAudioConfigs(configs); }
    };

    private final Runnable audioSettleR = new Runnable() { @Override public void run() { refreshMedia(); } };

    /** 系统只把"正在出声"的播放器告诉普通应用:有媒体用途的即视为正在播放(排除铃声、通知、导航、游戏音效) */
    private void onAudioConfigs(List<AudioPlaybackConfiguration> cs) {
        boolean any = false;
        if (cs != null) for (AudioPlaybackConfiguration c : cs) {
            AudioAttributes aa = c.getAudioAttributes();
            if (aa == null) continue;
            int u = aa.getUsage();
            if ((u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_UNKNOWN)
                    && aa.getContentType() != AudioAttributes.CONTENT_TYPE_SONIFICATION) { any = true; break; }
        }
        if (any == audioActive) return;
        long now = SystemClock.uptimeMillis();
        if (any && (audioPkg == null || audioStopAt == 0 || now - audioStopAt > AUDIO_GRACE)) audioPkg = fgPkg;
        audioActive = any;
        if (!any) audioStopAt = now;
        h.removeCallbacks(audioSettleR);
        // 开始:稍等让应用的媒体会话先就位;停止:等一会儿再收起(歌曲之间的短暂静音)
        h.postDelayed(audioSettleR, any ? 700 : AUDIO_GRACE + 60);
    }

    /** 无障碍服务告知的前台应用(只看包名,不读取屏幕内容),用来推测播放来源 */
    void onForeground(String pkg) {
        if (pkg == null || pkg.equals(app.getPackageName()) || pkg.equals("com.android.systemui")
                || pkg.equals(homePkg) || imePkgs.contains(pkg) || pkg.equals("android")) return;
        fgPkg = pkg;
        if (audioActive && audioPkg == null) audioPkg = pkg;
    }

    private boolean isGame(String pkg) {
        try {
            ApplicationInfo ai = app.getPackageManager().getApplicationInfo(pkg, 0);
            return ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private MediaInfo genericMedia(MediaInfo prev) {
        MediaInfo m = new MediaInfo();
        m.generic = true;
        m.pkg = audioPkg;
        m.key = "generic|" + audioPkg;
        m.state = PlaybackState.STATE_PLAYING;
        m.title = audioPkg != null ? label(app, audioPkg) : "正在播放音频";
        m.artist = "正在播放";
        if (prev != null && prev.generic && audioPkg != null && audioPkg.equals(prev.pkg)) m.appIcon = prev.appIcon;
        else if (audioPkg != null) {
            try { m.appIcon = app.getPackageManager().getApplicationIcon(audioPkg); } catch (Throwable ignored) { }
        }
        return m;
    }

    float volumeFraction() {
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            return max > 0 ? am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max : 0f;
        } catch (Throwable t) {
            return 0f;
        }
    }

    void mediaVolume(float f) {
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int v = Math.round(f * max);
            if (v != am.getStreamVolume(AudioManager.STREAM_MUSIC)) am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
        } catch (Throwable ignored) { }
    }

    /** 当前音频输出:{名称, 类型 bt/wired/phone} */
    String[] outputInfo() {
        String wired = null;
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 || t == 27) {
                    CharSequence pn = d.getProductName();
                    return new String[]{pn != null && pn.length() > 0 ? pn.toString() : "蓝牙", "bt"};
                }
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET) wired = "有线耳机";
            }
        } catch (Throwable ignored) { }
        return wired != null ? new String[]{wired, "wired"} : new String[]{"本机", "phone"};
    }

    private Context uiCtx() { return svc != null ? svc : app; }

    /** 切换音频输出设备(系统"媒体输出"面板);不可用时打开蓝牙设置 */
    void openOutputSwitcher() {
        MediaInfo m = curMedia();
        String pkg = m != null && m.pkg != null ? m.pkg : app.getPackageName();
        goBase();
        try {
            Intent i = new Intent("com.android.settings.panel.action.MEDIA_OUTPUT");
            i.putExtra("com.android.settings.panel.extra.PACKAGE_NAME", pkg);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(app.getPackageManager()) != null) { uiCtx().startActivity(i); return; }
        } catch (Throwable ignored) { }
        try {
            Intent b = new Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG");
            b.setPackage("com.android.systemui");
            b.putExtra("package_name", pkg);
            app.sendBroadcast(b);
            return;
        } catch (Throwable ignored) { }
        openBtSettings();
    }

    void openBtSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            uiCtx().startActivity(i);
        } catch (Throwable t) { toast("无法打开蓝牙设置"); }
    }

    void mediaPrev() { mediaSkip(false); }

    void mediaNext() { mediaSkip(true); }

    /**
     * 切歌:优先用标准命令;应用没声明支持时改发媒体按键(耳机线控同款,兼容性最好)。
     * 之后 2 秒内忽略过渡状态,并主动再刷新几次,确保歌名/封面/进度更新到新歌。
     */
    static final int SKIP_TRACK = 0, SKIP_SEEK15 = 1, SKIP_KEY = 2;

    /**
     * 两侧按钮的作用(按应用声明的能力适配):
     *  支持切歌 → 上/下一首;不支持切歌但可拖进度的长内容(视频/播客)→ 后退/前进 15 秒;
     *  都没声明 → 向该应用(仅该应用)发送媒体按键。
     */
    static int skipMode(MediaInfo m, boolean next) {
        if (m == null) return SKIP_TRACK;
        long a = m.actions;
        if ((a & (next ? PlaybackState.ACTION_SKIP_TO_NEXT : PlaybackState.ACTION_SKIP_TO_PREVIOUS)) != 0) return SKIP_TRACK;
        if ((a & PlaybackState.ACTION_SEEK_TO) != 0 && m.duration >= 8 * 60_000L) return SKIP_SEEK15;
        if ((a & (PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)) != 0) return -1;  // 只支持另一侧
        return SKIP_KEY;
    }

    private void mediaSkip(boolean next) {
        if (demoMedia != null || activeCtl == null || media == null || media.generic) return;
        int sm = skipMode(media, next);
        if (sm < 0) return;
        haptic();
        if (sm == SKIP_SEEK15) {
            long np = Math.max(0, Math.min(media.duration, media.pos() + (next ? 15000 : -15000)));
            try { activeCtl.getTransportControls().seekTo(np); } catch (Throwable ignored) { }
            return;
        }
        try {
            if (sm == SKIP_TRACK) {
                if (next) activeCtl.getTransportControls().skipToNext();
                else activeCtl.getTransportControls().skipToPrevious();
            } else {
                int code = next ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS;
                long t = SystemClock.uptimeMillis();
                activeCtl.dispatchMediaButtonEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
                activeCtl.dispatchMediaButtonEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
            }
        } catch (Throwable ignored) { }
        skipGraceUntil = SystemClock.uptimeMillis() + 2000;
        h.removeCallbacks(skipRefresh1);
        h.removeCallbacks(skipRefresh2);
        h.postDelayed(skipRefresh1, 450);
        h.postDelayed(skipRefresh2, 2100);
    }

    private final Runnable skipRefresh1 = new Runnable() { @Override public void run() { refreshMedia(); } };
    private final Runnable skipRefresh2 = new Runnable() { @Override public void run() { refreshMedia(); } };

    void mediaToggle() {
        if (activeCtl == null || demoMedia != null || media == null || media.generic) return;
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
        if (kind == PREVIEW_MEDIA) {
            // 调整媒体缩小态尺寸时:显示示例媒体的缩小态,3 秒后恢复
            if (demoMedia == null || mode != MEDIA_C) {
                MediaInfo m = new MediaInfo();
                m.demo = true;
                m.pkg = app.getPackageName();
                m.title = "示例歌曲";
                m.artist = "灵动岛";
                m.duration = 215000;
                m.state = PlaybackState.STATE_PLAYING;
                m.updateTime = SystemClock.elapsedRealtime();
                try { m.appIcon = app.getPackageManager().getApplicationIcon(m.pkg); } catch (Throwable ignored) { }
                demoMedia = m;
            }
            h.removeCallbacks(collapseR);
            previewUntil = 0;
            mode = MEDIA_C;
            render(false);
            h.removeCallbacks(mediaPreviewEndR);
            h.postDelayed(mediaPreviewEndR, 3000);
            return;
        }
        if (kind == PREVIEW_PILL) {
            previewUntil = SystemClock.uptimeMillis() + 2500;
            h.removeCallbacks(previewR);
            h.postDelayed(previewR, 2600);
            if (isBase(mode)) mode = baseMode();
            render(false);
        } else {
            if (mode == ALERT && current != null && current.demo) { render(false); armCollapse(Prefs.i(Prefs.DURATION) * 1000L); }
            else demoAlert();
        }
    }

    private final Runnable mediaPreviewEndR = new Runnable() {
        @Override public void run() {
            if (demoMedia == null) return;
            if (mode == MEDIA_C || mode == MEDIA_X) goBase();
            else demoMedia = null;     // 不再残留示例媒体(否则会挡住真实媒体的控制)
        }
    };

    void demoAlert() {
        if (svc == null) return;
        Drawable icon = null;
        try { icon = app.getPackageManager().getApplicationIcon(app.getPackageName()); } catch (Throwable ignored) { }
        // 3 条预览消息:可试左右滑消去、在底部左右滑切换
        String[][] demo = {
                {"灵动岛", "这是一条预览通知。在消息底部左右滑动可以切换消息,其他位置左右滑动消去。"},
                {"小助手", "按住通知时不会自动收起,松手后重新计时。"},
                {"提醒", "左滑看更早的消息,右滑看更新的消息。"},
        };
        queue.clear();
        long now = System.currentTimeMillis();
        for (int i = demo.length - 1; i >= 0; i--) {
            Alert a = new Alert();
            a.key = "demo" + (i == 0 ? "" : String.valueOf(i));
            a.demo = true;
            a.app = "预览";
            a.title = demo[i][0];
            a.text = demo[i][1];
            a.icon = icon;
            a.postTime = now - i * 120_000L;
            addRecent(a);
        }
        showAlert(recent.get(0));
    }

    /** 预览"双活动":媒体 + 计时实时活动,展示分离小圆岛 */
    void demoSplit() {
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
        Alert lv = new Alert();
        lv.key = "demo-live";
        lv.demo = true;
        lv.app = "计时器";
        lv.title = "计时器";
        lv.chrono = true;
        lv.when = System.currentTimeMillis();
        lv.icon = m.appIcon;
        lives.put(lv.key, lv);
        h.removeCallbacks(collapseR);
        mode = baseMode();
        render(true);
        h.removeCallbacks(demoSplitEndR);
        h.postDelayed(demoSplitEndR, 15000);
    }

    private final Runnable demoSplitEndR = new Runnable() {
        @Override public void run() {
            lives.remove("demo-live");
            if (liveShown != null && "demo-live".equals(liveShown.key)) liveShown = null;
            demoMedia = null;
            if (isBase(mode) || mode == MEDIA_X || mode == LIVE_X) goBase();
        }
    };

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
