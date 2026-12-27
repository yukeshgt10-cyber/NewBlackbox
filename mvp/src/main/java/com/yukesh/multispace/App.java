package com.yukesh.multispace;

import android.app.Application;
import android.content.Context;
import android.os.Build;

import java.io.File;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;

/** Starts the virtual engine. It runs in every process, including the cloned apps. */
public class App extends Application {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        // Read the folder before the engine starts redirecting paths.
        File dir = base.getFilesDir();
        BlackBoxCore.get().closeCodeInit();
        BlackBoxCore.get().onBeforeMainApplicationAttach(this, base);
        BlackBoxCore.get().doAttachBaseContext(base, new ClientConfiguration() {
            @Override
            public String getHostPackageName() {
                return base.getPackageName();
            }
        });
        BlackBoxCore.get().onAfterMainApplicationAttach(this, base);
        Watchdog.start(dir, Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? getProcessName() : "a Multi Space process");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        BlackBoxCore.get().doCreate();
    }
}
