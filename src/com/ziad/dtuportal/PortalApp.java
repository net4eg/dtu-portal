package com.ziad.dtuportal;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;

/**
 * Watches the two moments the app lock can care about: the app leaving the screen, and the phone
 * screen turning off. Everything it decides lives in {@link AppLock}; this class only reports.
 */
public final class PortalApp extends Application {

    private int started = 0;
    private BroadcastReceiver screenOff;

    @Override
    public void onCreate() {
        super.onCreate();
        if (BuildConfig.TEST_BUILD) {
            // The test package has no crash reporting of its own: keep the last trace where it can
            // be read. The release build reports through Crashlytics and writes nothing.
            CrashLog.install(this);
        }
        // Both download channels are named in the phone's notification settings from the first
        // start, so the single file and the whole folder can be tuned apart.
        try {
            DownloadNotifier.ensureChannel(this);
            DownloadNotifier.ensureBatchChannel(this);
        } catch (Throwable ignored) {
            // A channel that cannot be made must never stop the app from starting.
        }
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle state) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
                started++;
            }

            @Override
            public void onActivityStopped(Activity activity) {
                started--;
                // A rotation, a dark-mode switch or split screen replaces the activity without
                // the app ever leaving the screen, and must not lock anything.
                if (activity.isChangingConfigurations()) {
                    return;
                }
                if (started > 0) {
                    return;
                }
                started = 0;
                // The lock screen closing after a successful unlock is not the app leaving.
                if (activity instanceof LockActivity) {
                    return;
                }
                AppLock.onAppBackgrounded(PortalApp.this);
            }

            @Override
            public void onActivityResumed(Activity activity) {
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle state) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
        try {
            screenOff = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                        AppLock.onScreenOff(PortalApp.this);
                    }
                }
            };
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                // This receiver only listens to the system: nothing else may talk to it.
                registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenOff, filter);
            }
        } catch (Throwable ignored) {
            // A phone that refuses the receiver keeps the rest of the lock exactly as it is.
        }
    }
}
