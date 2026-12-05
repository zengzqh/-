package com.local.island;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** 读取通知,并获得访问媒体会话(MediaSession)的资格,用于媒体控制器。 */
public class IslandNotificationListener extends NotificationListenerService {
    static boolean connected;
    private static IslandNotificationListener inst;

    /** 滑动消去时同时从系统通知栏清除(可在设置中开启) */
    static void cancel(String key) {
        try { if (inst != null && key != null) inst.cancelNotification(key); } catch (Throwable ignored) { }
    }

    @Override public void onListenerConnected() {
        connected = true;
        inst = this;
        IslandController c = IslandController.get();
        c.startMedia(this);
        try {
            StatusBarNotification[] arr = getActiveNotifications();
            if (arr != null) for (StatusBarNotification s : arr) c.onNotification(this, s, 3, true);
        } catch (Throwable ignored) { }
    }

    @Override public void onListenerDisconnected() {
        connected = false;
        inst = null;
        IslandController.get().stopMedia();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn, RankingMap rankingMap) {
        int imp = 3;
        try {
            Ranking r = new Ranking();
            if (rankingMap != null && rankingMap.getRanking(sbn.getKey(), r)) imp = r.getImportance();
        } catch (Throwable ignored) { }
        IslandController.get().onNotification(this, sbn, imp, false);
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        IslandController.get().onNotifRemoved(sbn.getKey());
    }
}
