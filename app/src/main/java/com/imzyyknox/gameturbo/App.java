package com.imzyyknox.gameturbo;

import android.app.Application;

/** Memasang pencatat crash sedini mungkin supaya penyebab floating mati selalu terekam. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        CrashGuard.install(this);
    }
}
