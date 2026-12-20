package com.local.island;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.accessibility.AccessibilityEvent;

/** 承载灵动岛悬浮窗(TYPE_ACCESSIBILITY_OVERLAY)并执行快捷菜单的全局操作。不读取屏幕内容。 */
public class IslandAccessibilityService extends AccessibilityService {
    static boolean running;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        IslandController.get().attach(this);
    }

    /** 只取前台应用包名(用于判断"是谁在播放"),不读取任何屏幕内容 */
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.getPackageName() != null) {
            IslandController.get().onForeground(event.getPackageName().toString());
        }
    }

    @Override public void onInterrupt() { }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        IslandController.get().onConfig(newConfig);
    }

    @Override public boolean onUnbind(Intent intent) {
        running = false;
        IslandController.get().detach();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        running = false;
        IslandController.get().detach();
        super.onDestroy();
    }
}
