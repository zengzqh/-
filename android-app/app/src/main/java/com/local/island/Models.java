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
    static final int NOTIF = 0, CHARGE = 1, LOW = 2, RINGER = 3, DND = 4, AUDIO = 5;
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
