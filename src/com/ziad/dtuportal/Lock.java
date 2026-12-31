package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.view.WindowManager;

/**
 * One rule for every screen: when the app lock is on and the app has been away long enough, the
 * lock screen comes in front before anything else is shown. The splash and the home screen check
 * this themselves; every other screen asks here, so leaving the app on a portal page cannot skip
 * the lock.
 */
final class Lock {

    private Lock() {
    }

    /** True when the lock screen is now in front, and the caller must stop drawing its content. */
    static boolean require(Activity activity) {
        if (activity == null || activity instanceof LockActivity) {
            return false;
        }
        hideFromTaskSwitcher(activity);
        if (!AppLock.needsUnlock(activity)) {
            // On screen and in use: the timed modes count from the last time he left.
            AppLock.markUnlocked();
            return false;
        }
        try {
            activity.startActivity(new Intent(activity, LockActivity.class));
        } catch (Throwable ignored) {
            // A phone that cannot show the lock screen must not be left with the app open either.
        }
        activity.finish();
        return true;
    }

    /**
     * The task switcher keeps a picture of whatever was on screen, and with the lock on that
     * picture is the portal. Newer phones can leave screenshots alone and only drop the
     * thumbnail; older ones have one switch for both, so they lose screenshots as well.
     */
    private static void hideFromTaskSwitcher(Activity activity) {
        if (!AppLock.isEnabled(activity)) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                activity.setRecentsScreenshotEnabled(false);
            } else {
                activity.getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE);
            }
        } catch (Throwable ignored) {
            // An unusual phone keeps its thumbnail; nothing else about the lock changes.
        }
    }
}
