package com.local.island;

import android.app.Application;

public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Ui.init(this);
        Prefs.init(this);
        IslandController.get().init(this);
    }
}
