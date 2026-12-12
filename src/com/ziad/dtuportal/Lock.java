package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Intent;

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
        if (!AppLock.needsUnlock(activity)) {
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
}
