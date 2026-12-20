package com.local.island;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;

/** 本地设置存储(SharedPreferences),所有数据只保存在本机。 */
final class Prefs {
    static final String Y = "y", X = "x", IDLE_W = "idleW", IDLE_H = "idleH", EXP_W = "expW",
            RADIUS = "radius", BG = "bg", FG = "fg", ACCENT = "accent", DURATION = "duration",
            HIDE_IDLE = "hideIdle", IDLE_MENU = "idleMenu", MENU_TIMEOUT = "menuTimeout",
            HIDE_LAND = "hideLand", SHOW_NOTIF = "showNotif", SHOW_MEDIA = "showMedia",
            SHOW_CHARGE = "showCharge", HAPTIC = "haptic", PRIVACY = "privacy",
            MEDIA_KEEP = "mediaKeep", MENU_ITEMS = "menuItems", BLOCKED = "blocked",
            SHOW_RINGER = "showRinger", SHOW_AUDIO = "showAudio", SHOW_PROGRESS = "showProgress",
            MEDIA_W = "mediaW", MEDIA_H = "mediaH", MEDIA_VOLUME = "mediaVolume", SHOW_BT = "showBt",
            BT_OFF_TIP = "btOffTip", SHOW_ANY_AUDIO = "anyAudio",
            SPLIT = "split", WAVE = "wave", TINT = "tint", SWIPE_CLEAR = "swipeClear";

    private static SharedPreferences sp;
    private static final HashMap<String, Object> DEF = new HashMap<>();

    static {
        DEF.put(Y, 10);            // dp,距屏幕顶部
        DEF.put(X, 0);             // dp,水平偏移(0=居中)
        DEF.put(IDLE_W, 110);      // dp,待机宽
        DEF.put(IDLE_H, 32);       // dp,待机高
        DEF.put(EXP_W, 350);       // dp,展开宽
        DEF.put(MEDIA_W, 194);     // dp,媒体缩小态宽(默认 = 待机宽 + 84)
        DEF.put(MEDIA_H, 32);      // dp,媒体缩小态高
        DEF.put(MEDIA_VOLUME, true);  // 媒体控制器显示音量条 + 输出设备
        DEF.put(SHOW_BT, true);       // 蓝牙设备连接弹窗
        DEF.put(BT_OFF_TIP, true);    // 蓝牙设备断开提示
        DEF.put(SHOW_ANY_AUDIO, true); // 适配所有播放来源(视频/浏览器等没有媒体控件的应用)
        DEF.put(RADIUS, 28);       // dp,展开圆角
        DEF.put(BG, 0xFF000000);
        DEF.put(FG, 0xFFFFFFFF);
        DEF.put(ACCENT, 0xFF0A84FF);
        DEF.put(DURATION, 5);      // 秒,通知显示时长
        DEF.put(HIDE_IDLE, false); // 待机时隐藏
        DEF.put(IDLE_MENU, true);  // 待机时点击展开快捷菜单
        DEF.put(MENU_TIMEOUT, 8);  // 秒,手动展开后自动收起
        DEF.put(HIDE_LAND, true);  // 横屏隐藏
        DEF.put(SHOW_NOTIF, true);
        DEF.put(SHOW_MEDIA, true);
        DEF.put(SHOW_CHARGE, true);
        DEF.put(HAPTIC, true);
        DEF.put(PRIVACY, false);
        DEF.put(MEDIA_KEEP, 15);   // 秒,暂停后保留
        DEF.put(MENU_ITEMS, "back,home,recents,notif,qs,lock,flash,sound");
        DEF.put(BLOCKED, "");
        DEF.put(SHOW_RINGER, true);   // 静音/响铃/勿扰切换提示
        DEF.put(SHOW_AUDIO, true);    // 耳机/蓝牙音频连接提示
        DEF.put(SHOW_PROGRESS, true); // 下载等进度类实时活动
        DEF.put(SPLIT, true);         // 两个活动同时存在时分离出小圆岛
        DEF.put(WAVE, true);          // 播放时波形动起来
        DEF.put(TINT, true);          // 波形使用封面主色
        DEF.put(SWIPE_CLEAR, false);  // 滑动消去时同时清除系统通知
    }

    static void init(Context c) {
        if (sp == null) sp = c.getApplicationContext().getSharedPreferences("island", Context.MODE_PRIVATE);
    }

    static int i(String k) { return sp.getInt(k, (Integer) DEF.get(k)); }
    static boolean b(String k) { return sp.getBoolean(k, (Boolean) DEF.get(k)); }
    static String s(String k) { return sp.getString(k, (String) DEF.get(k)); }

    static void put(String k, int v) { sp.edit().putInt(k, v).apply(); }
    static void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    static void put(String k, String v) { sp.edit().putString(k, v).apply(); }

    static void reset() { sp.edit().clear().apply(); }

    static boolean blocked(String pkg) { return ("," + s(BLOCKED) + ",").contains("," + pkg + ","); }
}
