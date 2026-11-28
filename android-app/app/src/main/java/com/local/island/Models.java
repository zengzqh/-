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

/** 通知 / 实时活动(来电、计时) / 充电提示 */
final class Alert {
    static final int NOTIF = 0, CHARGE = 1, LOW = 2;
    int kind = NOTIF;
    String key, pkg, app, title, text;
    Drawable icon;
    PendingIntent content;
    final ArrayList<Act> acts = new ArrayList<>();
    boolean call, chrono, countDown;
    long when;
    int level;

    String chronoText() {
        long now = System.currentTimeMillis();
        long d = countDown ? when - now : now - when;
        return Ui.time(Math.abs(d));
    }
}
