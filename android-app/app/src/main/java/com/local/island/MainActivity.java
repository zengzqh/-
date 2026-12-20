package com.local.island;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 应用内设置页:权限引导 / 位置 / 大小 / 颜色 / 行为 / 快捷菜单 / 预览 */
public class MainActivity extends Activity {
    private static final int PAGE = 0xFFF2F2F7, CARD = 0xFFFFFFFF, TXT = 0xFF000000, SUB = 0xFF8E8E93, BLUE = 0xFF0A84FF,
            GREEN = 0xFF30D158, LINE = 0xFFE5E5EA;

    private LinearLayout page;
    private TextView stA11y, stNotif, stBt;
    private Button btA11y, btNotif, btBt;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        Prefs.init(this);
        getWindow().setStatusBarColor(PAGE);
        getWindow().setNavigationBarColor(PAGE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshStatus();
        // 通知监听被系统杀掉后请求重连
        if (notifGranted() && !IslandNotificationListener.connected) {
            try {
                NotificationListenerService.requestRebind(new ComponentName(this, IslandNotificationListener.class));
            } catch (Throwable ignored) { }
        }
    }

    // ═════════════════ 构建界面 ═════════════════
    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(PAGE);
        sv.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(32));
        sv.addView(page, new ViewGroup.LayoutParams(-1, -2));
        setContentView(sv);

        TextView title = Ui.text(this, "灵动岛", 32, TXT, true);
        page.addView(title);
        TextView sub = Ui.text(this, "纯本地运行 · 不联网 · 无后台轮询", 13, SUB, false);
        lp(sub, 0, 4, 0, 4);
        page.addView(sub);

        // ── 权限 ──
        LinearLayout c1 = card("必要权限");
        Object[] r1 = permRow(c1, "无障碍服务", "显示灵动岛悬浮窗,并为快捷菜单提供返回/主页/锁屏/截屏等操作;识别前台应用以判断播放来源。不会读取屏幕内容。");
        stA11y = (TextView) r1[0];
        btA11y = (Button) r1[1];
        btA11y.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        divider(c1);
        Object[] r2 = permRow(c1, "通知使用权", "读取通知并获取媒体会话,用于通知弹出和媒体控制器。");
        stNotif = (TextView) r2[0];
        btNotif = (Button) r2[1];
        btNotif.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        if (Build.VERSION.SDK_INT >= 31) {
            divider(c1);
            Object[] r3 = permRow(c1, "蓝牙(可选)", "用于蓝牙设备连接弹窗:显示设备名称、类型和电量。不扫描、不配对。");
            stBt = (TextView) r3[0];
            btBt = (Button) r3[1];
            btBt.setOnClickListener(v -> {
                if (btGranted()) {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                } else if (!getSharedPreferences("island", MODE_PRIVATE).getBoolean("btAsked", false)
                        || shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)) {
                    getSharedPreferences("island", MODE_PRIVATE).edit().putBoolean("btAsked", true).apply();
                    requestPermissions(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT}, 7);
                } else {   // 已被永久拒绝:去应用信息里手动开启
                    Toast.makeText(this, "请在「权限」中允许「附近的设备」", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                }
            });
        }
        divider(c1);
        note(c1, "Android 13+ 侧载安装的应用,权限开关可能是灰色的:请点下方按钮进入「应用信息」,右上角 ⋮ →「允许受限制的设置」,再回来开启。");
        c1.addView(button("打开应用信息", v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        }, true));
        c1.addView(button("后台保活:忽略电池优化 / 允许自启动", v -> {
            try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            catch (Throwable t) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
        }, false));

        // ── 预览 ──
        LinearLayout c2 = card("预览");
        LinearLayout pr = new LinearLayout(this);
        pr.setOrientation(LinearLayout.HORIZONTAL);
        pr.addView(smallBtn("通知", v -> preview(() -> IslandController.get().demoAlert())), w1());
        pr.addView(smallBtn("媒体", v -> preview(() -> IslandController.get().demoMedia())), w1());
        pr.addView(smallBtn("快捷菜单", v -> preview(() -> IslandController.get().demoMenu())), w1());
        pr.addView(smallBtn("双活动", v -> preview(() -> IslandController.get().demoSplit())), w1());
        c2.addView(pr);
        note(c2, "操作:点胶囊或下滑展开 · 上滑/点空白处收起 · 长按胶囊打开本设置页。\n"
                + "通知:左右滑动即可消去;有多条消息时,在消息底部(分页圆点处)左右滑动切换消息——左滑看更早的,右滑看更新的。按住通知时不会自动收起。\n"
                + "媒体控制器:左侧 ♡ 喜欢,右侧切换 列表循环/单曲循环/随机/顺序(需音乐应用支持)。\n"
                + "紧凑态(音乐/计时)左右滑可暂时隐藏该活动。两个活动同时进行时,第二个会分离成右侧小圆岛,点它即可展开。");

        // ── 位置与大小 ──
        LinearLayout c3 = card("位置与大小");
        slider(c3, "距顶部", Prefs.Y, 0, 120, "dp", IslandController.PREVIEW_PILL);
        slider(c3, "水平偏移", Prefs.X, -160, 160, "dp", IslandController.PREVIEW_PILL);
        slider(c3, "待机宽度", Prefs.IDLE_W, 60, 240, "dp", IslandController.PREVIEW_PILL);
        slider(c3, "待机高度", Prefs.IDLE_H, 20, 56, "dp", IslandController.PREVIEW_PILL);
        slider(c3, "媒体缩小态宽度", Prefs.MEDIA_W, 100, 380, "dp", IslandController.PREVIEW_MEDIA);
        slider(c3, "媒体缩小态高度", Prefs.MEDIA_H, 20, 64, "dp", IslandController.PREVIEW_MEDIA);
        slider(c3, "展开宽度", Prefs.EXP_W, 240, 420, "dp", IslandController.PREVIEW_EXPANDED);
        slider(c3, "展开圆角", Prefs.RADIUS, 12, 44, "dp", IslandController.PREVIEW_EXPANDED);

        // ── 颜色 ──
        LinearLayout c4 = card("颜色");
        colorRow(c4, "背景色", Prefs.BG);
        divider(c4);
        colorRow(c4, "文字/图标色", Prefs.FG);
        divider(c4);
        colorRow(c4, "强调色(均衡器、选中项)", Prefs.ACCENT);

        // ── 显示 ──
        LinearLayout c5 = card("显示与时长");
        slider(c5, "通知显示时长", Prefs.DURATION, 2, 15, "秒", -1);
        slider(c5, "手动展开后自动收起", Prefs.MENU_TIMEOUT, 3, 30, "秒", -1);
        slider(c5, "暂停后媒体保留", Prefs.MEDIA_KEEP, 0, 120, "秒", -1);
        toggle(c5, "待机时隐藏灵动岛", "没有内容时胶囊完全透明,不遮挡状态栏", Prefs.HIDE_IDLE, IslandController.PREVIEW_PILL);
        toggle(c5, "待机时点击展开快捷菜单", "关闭后,隐藏状态下不再占用触摸区域", Prefs.IDLE_MENU, IslandController.PREVIEW_PILL);
        toggle(c5, "横屏时隐藏", "视频全屏观看时不打扰", Prefs.HIDE_LAND, -1);
        toggle(c5, "触感反馈", "点按展开时轻震一下", Prefs.HAPTIC, -1);

        // ── 功能开关 ──
        LinearLayout c6 = card("功能");
        toggle(c6, "通知提示", "收到通知时展开显示", Prefs.SHOW_NOTIF, -1);
        toggle(c6, "媒体控制器", "音乐/视频播放时显示封面,点开可控制", Prefs.SHOW_MEDIA, -1);
        toggle(c6, "适配所有播放来源", "视频、浏览器等没有媒体控件的应用播放时也显示;这类来源只显示,不发送任何控制,不影响播放", Prefs.SHOW_ANY_AUDIO, -1);
        toggle(c6, "充电/低电量提示", "插入充电器、电量不足时提示", Prefs.SHOW_CHARGE, -1);
        toggle(c6, "隐私模式", "通知只显示应用名,不显示内容", Prefs.PRIVACY, -1);
        toggle(c6, "静音 / 勿扰提示", "切换响铃、振动、静音或勿扰模式时显示", Prefs.SHOW_RINGER, -1);
        toggle(c6, "蓝牙设备连接弹窗", "耳机、音箱、手表、车载等连接时显示设备卡片(含电量)", Prefs.SHOW_BT, -1);
        toggle(c6, "蓝牙设备断开提示", "设备断开时显示一条小胶囊", Prefs.BT_OFF_TIP, -1);
        toggle(c6, "耳机连接提示", "插入有线耳机时显示;未授予蓝牙权限时也用于蓝牙耳机", Prefs.SHOW_AUDIO, -1);
        toggle(c6, "媒体控制器:音量与输出设备", "展开媒体时显示音量条和当前输出设备,点设备可切换", Prefs.MEDIA_VOLUME, -1);
        toggle(c6, "进度实时活动", "下载、上传等带进度条的通知显示为进度环", Prefs.SHOW_PROGRESS, -1);
        toggle(c6, "双岛分离", "两个活动同时进行时,第二个显示为右侧小圆岛", Prefs.SPLIT, -1);
        toggle(c6, "动态音频波形", "播放时波形跳动(仅在可见时绘制)", Prefs.WAVE, -1);
        toggle(c6, "波形使用封面颜色", "按专辑封面主色为波形着色", Prefs.TINT, -1);
        toggle(c6, "滑动消去时清除系统通知", "关闭时只从灵动岛消去,通知栏中保留", Prefs.SWIPE_CLEAR, -1);
        divider(c6);
        c6.addView(button("选择不显示通知的应用…", v -> pickBlockedApps(), false));

        // ── 快捷菜单 ──
        LinearLayout c7 = card("快捷菜单");
        note(c7, "灵动岛待机(无通知)时,点击一下展开。选择要显示的按钮:");
        c7.addView(button("选择快捷按钮…", v -> pickMenuItems(), true));

        // ── 其他 ──
        LinearLayout c8 = card("其他");
        c8.addView(button("恢复默认设置", v -> {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                    .setMessage("确定恢复所有设置为默认值?")
                    .setPositiveButton("恢复", (d, w) -> { Prefs.reset(); build(); refreshStatus(); IslandController.get().preview(IslandController.PREVIEW_PILL); })
                    .setNegativeButton("取消", null).show();
        }, false));
        note(c8, "版本 " + versionName() + " · 交互与动画效仿 iOS 灵动岛。");
        note(c8, "说明:系统自带的通知悬浮条无法被第三方应用关闭,可在系统设置里将各应用的「悬浮通知」关闭,以获得完整的灵动岛体验。");

        refreshStatus();
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable t) { return ""; }
    }

    private void preview(Runnable r) {
        if (!IslandController.get().isAttached()) {
            Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
            return;
        }
        r.run();
    }

    // ═════════════════ 权限状态 ═════════════════
    private boolean a11yGranted() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private boolean notifGranted() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName() + "/");
    }

    private boolean btGranted() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        refreshStatus();
    }

    private void refreshStatus() {
        if (stBt != null) {
            boolean g = btGranted();
            stBt.setText(g ? "已开启" : "未开启");
            stBt.setTextColor(g ? GREEN : SUB);
            btBt.setText(g ? "管理" : "去开启");
        }
        boolean a = a11yGranted(), n = notifGranted();
        stA11y.setText(a ? "已开启" : "未开启");
        stA11y.setTextColor(a ? GREEN : 0xFFFF453A);
        btA11y.setText(a ? "管理" : "去开启");
        stNotif.setText(n ? "已开启" : "未开启");
        stNotif.setTextColor(n ? GREEN : 0xFFFF453A);
        btNotif.setText(n ? "管理" : "去开启");
    }

    // ═════════════════ UI 组件 ═════════════════
    private LinearLayout.LayoutParams w1() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1f);
        l.leftMargin = Ui.dp(3);
        l.rightMargin = Ui.dp(3);
        return l;
    }

    private void lp(View v, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(Ui.dp(l), Ui.dp(t), Ui.dp(r), Ui.dp(b));
        v.setLayoutParams(p);
    }

    private LinearLayout card(String title) {
        TextView t = Ui.text(this, title, 13, SUB, true);
        lp(t, 8, 22, 0, 8);
        page.addView(t);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.rect(CARD, Ui.dp(16)));
        c.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        page.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private void divider(LinearLayout c) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(0.5f)));
        l.topMargin = Ui.dp(4);
        l.bottomMargin = Ui.dp(4);
        c.addView(v, l);
    }

    private void note(LinearLayout c, String s) {
        TextView t = Ui.text(this, s, 12, SUB, false);
        t.setLineSpacing(Ui.dp(2), 1f);
        lp(t, 0, 6, 0, 6);
        c.addView(t);
    }

    private Button button(String s, View.OnClickListener l, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(primary ? Color.WHITE : BLUE);
        b.setStateListAnimator(null);
        b.setBackground(Ui.rect(primary ? BLUE : 0xFFEAF3FF, Ui.dp(12)));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(44));
        p.topMargin = Ui.dp(8);
        b.setLayoutParams(p);
        return b;
    }

    private Button smallBtn(String s, View.OnClickListener l) {
        Button b = button(s, l, false);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.dp(44), 1f));
        return b;
    }

    private Object[] permRow(LinearLayout parent, String name, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.addView(Ui.text(this, name, 16, TXT, true));
        TextView st = Ui.text(this, "", 12, SUB, true);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-2, -2);
        ls.leftMargin = Ui.dp(8);
        ls.gravity = Gravity.CENTER_VERTICAL;
        nameRow.addView(st, ls);
        col.addView(nameRow);
        TextView d = Ui.text(this, desc, 12, SUB, false);
        d.setLineSpacing(Ui.dp(2), 1f);
        lp(d, 0, 3, 0, 0);
        col.addView(d);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(Color.WHITE);
        b.setStateListAnimator(null);
        b.setBackground(Ui.rect(BLUE, Ui.dp(18)));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-2, Ui.dp(36));
        lb.leftMargin = Ui.dp(10);
        row.addView(b, lb);
        parent.addView(row);
        return new Object[]{st, b};
    }

    private void slider(LinearLayout c, String label, final String key, final int min, final int max, final String unit, final int previewKind) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(6), 0, Ui.dp(4));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView name = Ui.text(this, label, 15, TXT, false);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView val = Ui.text(this, "", 14, SUB, false);
        top.addView(val);
        box.addView(top);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Prefs.i(key) - min);
        sb.setProgressTintList(android.content.res.ColorStateList.valueOf(BLUE));
        sb.setThumbTintList(android.content.res.ColorStateList.valueOf(BLUE));
        val.setText(Prefs.i(key) + unit);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                int v = p + min;
                val.setText(v + unit);
                if (!user) return;
                Prefs.put(key, v);
                if (previewKind >= 0) IslandController.get().preview(previewKind);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(sb, new LinearLayout.LayoutParams(-1, Ui.dp(32)));
        c.addView(box);
    }

    private void toggle(LinearLayout c, String label, String desc, final String key, final int previewKind) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, label, 15, TXT, false));
        TextView d = Ui.text(this, desc, 12, SUB, false);
        lp(d, 0, 2, 0, 0);
        col.addView(d);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(Prefs.b(key));
        sw.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            Prefs.put(key, on);
            if (previewKind >= 0) IslandController.get().preview(previewKind);
            else IslandController.get().preview(IslandController.PREVIEW_PILL);
        });
        row.addView(sw);
        c.addView(row);
    }

    // ═════════════════ 颜色选择 ═════════════════
    private static final int[] PRESETS = {
            0xFF000000, 0xFF1C1C1E, 0xFF3A3A3C, 0xFFFFFFFF, 0xFFFF453A, 0xFFFF9F0A,
            0xFFFFD60A, 0xFF30D158, 0xFF64D2FF, 0xFF0A84FF, 0xFFBF5AF2, 0xFFFF375F};

    private void colorRow(LinearLayout c, String label, final String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
        row.addView(Ui.text(this, label, 15, TXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        final View sw = new View(this);
        sw.setBackground(swatch(Prefs.i(key), true));
        row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        row.setOnClickListener(v -> pickColor(key, sw));
        c.addView(row);
    }

    private android.graphics.drawable.GradientDrawable swatch(int color, boolean ring) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        if (ring) g.setStroke(Ui.dp(1), 0xFFC7C7CC);
        return g;
    }

    private void pickColor(final String key, final View target) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(20), Ui.dp(14), Ui.dp(20), Ui.dp(4));
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        et.setText(String.format("#%06X", Prefs.i(key) & 0xFFFFFF));
        LinearLayout row = null;
        for (int i = 0; i < PRESETS.length; i++) {
            if (i % 6 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams lr = new LinearLayout.LayoutParams(-1, -2);
                lr.bottomMargin = Ui.dp(10);
                box.addView(row, lr);
            }
            final int col = PRESETS[i];
            View v = new View(this);
            v.setBackground(swatch(col, true));
            v.setOnClickListener(x -> et.setText(String.format("#%06X", col & 0xFFFFFF)));
            LinearLayout.LayoutParams lv = new LinearLayout.LayoutParams(0, Ui.dp(38), 1f);
            lv.leftMargin = Ui.dp(4);
            lv.rightMargin = Ui.dp(4);
            row.addView(v, lv);
        }
        TextView hint = Ui.text(this, "自定义色值(#RRGGBB):", 12, SUB, false);
        box.addView(hint);
        box.addView(et);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setView(box)
                .setPositiveButton("确定", (d, w) -> {
                    try {
                        int col = Color.parseColor(et.getText().toString().trim()) | 0xFF000000;
                        Prefs.put(key, col);
                        target.setBackground(swatch(col, true));
                        IslandController.get().preview(IslandController.PREVIEW_EXPANDED);
                    } catch (Throwable t) {
                        Toast.makeText(this, "色值格式不正确", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ═════════════════ 选择快捷按钮 / 屏蔽应用 ═════════════════
    private void pickMenuItems() {
        final String[][] items = Panels.MENU_ITEMS;
        String cur = "," + Prefs.s(Prefs.MENU_ITEMS) + ",";
        final boolean[] on = new boolean[items.length];
        CharSequence[] names = new CharSequence[items.length];
        for (int i = 0; i < items.length; i++) {
            names[i] = items[i][1];
            on[i] = cur.contains("," + items[i][0] + ",");
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("快捷按钮")
                .setMultiChoiceItems(names, on, (d, which, checked) -> on[which] = checked)
                .setPositiveButton("保存", (d, w) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < items.length; i++) {
                        if (on[i]) { if (sb.length() > 0) sb.append(','); sb.append(items[i][0]); }
                    }
                    Prefs.put(Prefs.MENU_ITEMS, sb.toString());
                    if (IslandController.get().isAttached()) IslandController.get().demoMenu();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickBlockedApps() {
        Toast.makeText(this, "正在读取应用列表…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = pm.queryIntentActivities(q, 0);
            final List<String[]> apps = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (ResolveInfo ri : ris) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                apps.add(new String[]{ri.loadLabel(pm).toString(), pkg});
            }
            Collections.sort(apps, new Comparator<String[]>() {
                @Override public int compare(String[] a, String[] b) { return a[0].compareToIgnoreCase(b[0]); }
            });
            runOnUiThread(() -> {
                final boolean[] on = new boolean[apps.size()];
                CharSequence[] names = new CharSequence[apps.size()];
                for (int i = 0; i < apps.size(); i++) {
                    names[i] = apps.get(i)[0];
                    on[i] = Prefs.blocked(apps.get(i)[1]);
                }
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                        .setTitle("勾选的应用不弹出通知")
                        .setMultiChoiceItems(names, on, (d, which, checked) -> on[which] = checked)
                        .setPositiveButton("保存", (d, w) -> {
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < apps.size(); i++) {
                                if (on[i]) { if (sb.length() > 0) sb.append(','); sb.append(apps.get(i)[1]); }
                            }
                            Prefs.put(Prefs.BLOCKED, sb.toString());
                        })
                        .setNegativeButton("取消", null)
                        .show();
            });
        }).start();
    }
}
