package com.local.island;

import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.ArrayList;

/** 当前媒体会话的精简快照 */
final class MediaInfo {
    String key, pkg, title, artist;
    Bitmap art;
    Drawable appIcon;
    long duration, position, updateTime, actions, pausedAt;
    int state;
    float speed = 1f;
    int tint;          // 封面主色(0 = 未取到),用于波形着色
    boolean demo;

    // ── 喜欢 ──
    static final int LIKE_NONE = 0, LIKE_CUSTOM = 1, LIKE_RATING = 2;
    int likeVia = LIKE_NONE;          // 通过应用自定义动作 / 系统评分(Rating) 实现
    boolean liked;
    PlaybackState.CustomAction likeAct;
    int ratingStyle;                  // Rating.RATING_HEART / RATING_THUMB_UP_DOWN

    // ── 播放模式(循环 / 单曲 / 随机 / 顺序) ──
    static final int MODE_ALL = 0, MODE_ONE = 1, MODE_SHUFFLE = 2, MODE_ORDER = 3, MODE_UNKNOWN = -1;
    PlaybackState.CustomAction modeAct;   // 应用自己提供的"播放模式"按钮(优先)
    boolean canRepeat, canShuffle;        // 应用支持标准的 设置循环/随机 命令
    int playMode = MODE_UNKNOWN;

    boolean playing() {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING;
    }

    long pos() {
        long p = position;
        if (state == PlaybackState.STATE_PLAYING) {
            p += (long) ((SystemClock.elapsedRealtime() - updateTime) * speed);
        }
        if (duration > 0) p = Math.min(p, duration);
        return Math.max(0, p);
    }
}

final class Act {
    String title;
    PendingIntent pi;
}

/** 通知 / 实时活动(来电、计时、进度) / 状态提示(充电、静音、勿扰、耳机) */
final class Alert {
    static final int NOTIF = 0, CHARGE = 1, LOW = 2, RINGER = 3, DND = 4, AUDIO = 5, BT = 6, BT_OFF = 7;
    // 蓝牙设备类别(用于图标)
    static final int DEV_GENERIC = 0, DEV_HEADPHONES = 1, DEV_SPEAKER = 2, DEV_WATCH = 3, DEV_CAR = 4,
            DEV_KEYBOARD = 5, DEV_PHONE = 6, DEV_COMPUTER = 7;
    int dev;
    String address;
    int kind = NOTIF;
    String key, pkg, app, title, text;
    Drawable icon;
    PendingIntent content;
    final ArrayList<Act> acts = new ArrayList<>();
    boolean call, chrono, countDown, demo;
    long when, postTime;
    int level;
    int progress = -1;   // 0..100:进度类实时活动(下载/上传/导航等);-1 = 无

    /** iOS 风格的相对时间:现在 / n 分钟前 / HH:mm */
    String ago() {
        if (postTime <= 0) return "";
        long d = System.currentTimeMillis() - postTime;
        if (d < 60_000) return "现在";
        if (d < 3_600_000) return (d / 60_000) + "分钟前";
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(postTime);
        int h = c.get(java.util.Calendar.HOUR_OF_DAY), m = c.get(java.util.Calendar.MINUTE);
        return h + ":" + (m < 10 ? "0" : "") + m;
    }

    String chronoText() {
        long now = System.currentTimeMillis();
        long d = countDown ? when - now : now - when;
        return Ui.time(Math.abs(d));
    }
}
