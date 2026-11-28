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
            MEDIA_KEEP = "mediaKeep", MENU_ITEMS = "menuItems", BLOCKED = "blocked";

    private static SharedPreferences sp;
    private static final HashMap<String, Object> DEF = new HashMap<>();

    static {
        DEF.put(Y, 10);            // dp,距屏幕顶部
        DEF.put(X, 0);             // dp,水平偏移(0=居中)
        DEF.put(IDLE_W, 110);      // dp,待机宽
        DEF.put(IDLE_H, 32);       // dp,待机高
        DEF.put(EXP_W, 350);       // dp,展开宽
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
