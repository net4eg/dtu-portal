package com.ziad.dtuportal;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * App lock state and device capability checks. The lock protects the app itself;
 * it never touches the site session. Anything uncertain resolves to "locked".
 */
public final class AppLock {

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_LOCK = "app_lock_enabled";
    private static final String KEY_LOCK_MODE = "app_lock_mode";
    private static final long MINUTE_MS = 60000L;

    /** Lock the moment the app leaves the screen. The default, and what the app did before. */
    public static final int MODE_IMMEDIATE = 0;
    /** Lock when the phone screen turns off, and not on a quick trip to another app. */
    public static final int MODE_SCREEN_OFF = 1;
    public static final int MODE_1_MIN = 2;
    public static final int MODE_5_MIN = 3;
    public static final int MODE_1_HOUR = 4;

    private static long unlockedAt = 0L;
    /** When the app last went behind something else; 0 while it is on screen. */
    private static long backgroundedAt = 0L;
    /** Set just before the app sends him to a picker, the installer or a share sheet. */
    private static long externalTripAt = 0L;
    /**
     * How long an armed trip stays valid. A trip that never actually left the app would otherwise
     * sit there and swallow the next real exit, so it lapses on its own.
     */
    private static final long EXTERNAL_TRIP_MS = 90000L;

    private AppLock() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_LOCK, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_LOCK, enabled).apply();
        if (enabled) {
            markUnlocked();
        } else {
            unlockedAt = 0L;
        }
    }

    public static void markUnlocked() {
        unlockedAt = SystemClock.elapsedRealtime();
        backgroundedAt = 0L;
    }

    /**
     * The next trip out of the app is one he is coming back from (a file picker, the install
     * permission screen, a share sheet). Coming back must not land on the lock screen.
     */
    public static void beginExternalTrip() {
        externalTripAt = SystemClock.elapsedRealtime();
    }

    /** The trip did not happen after all: the next real exit must still lock. */
    public static void cancelExternalTrip() {
        externalTripAt = 0L;
    }

    /** True once, when a trip he was sent on is still fresh. */
    private static boolean takeExternalTrip() {
        long at = externalTripAt;
        if (at == 0L) {
            return false;
        }
        externalTripAt = 0L;
        return SystemClock.elapsedRealtime() - at <= EXTERNAL_TRIP_MS;
    }

    /** Which of the five moments he chose for the lock to come back. */
    public static int getMode(Context context) {
        int mode = prefs(context).getInt(KEY_LOCK_MODE, MODE_IMMEDIATE);
        return mode >= MODE_IMMEDIATE && mode <= MODE_1_HOUR ? mode : MODE_IMMEDIATE;
    }

    public static void setMode(Context context, int mode) {
        if (mode < MODE_IMMEDIATE || mode > MODE_1_HOUR) {
            mode = MODE_IMMEDIATE;
        }
        prefs(context).edit().putInt(KEY_LOCK_MODE, mode).apply();
        // Choosing a moment must not lock the app he is looking at right now.
        markUnlocked();
    }

    /** How long the app may stay unlocked, or 0 when its own event decides. */
    private static long windowMs(int mode) {
        switch (mode) {
            case MODE_1_MIN:
                return MINUTE_MS;
            case MODE_5_MIN:
                return 5L * MINUTE_MS;
            case MODE_1_HOUR:
                return 60L * MINUTE_MS;
            default:
                return 0L;
        }
    }

    /** True when the app must be unlocked before its content is shown. */
    public static boolean needsUnlock(Context context) {
        if (!isEnabled(context)) {
            return false;
        }
        if (unlockedAt == 0L) {
            return true;
        }
        long window = windowMs(getMode(context));
        if (window == 0L) {
            // Immediate and screen-off lock on their own events, not on the clock.
            return false;
        }
        if (backgroundedAt == 0L) {
            // The app is on screen and in use: a timed mode never locks mid-read.
            return false;
        }
        if ((SystemClock.elapsedRealtime() - backgroundedAt) <= window) {
            // Back inside the grace window. The clock starts again from this visit, here, because
            // the screens that ask first (the splash and the main screen) do not unlock anything.
            backgroundedAt = 0L;
            return false;
        }
        return true;
    }

    /** Locks right now. The next screen that asks will get the lock screen. */
    public static void lockNow(Context context) {
        if (isEnabled(context)) {
            unlockedAt = 0L;
        }
    }

    /** The app went behind another app or the home screen. */
    public static void onAppBackgrounded(Context context) {
        if (takeExternalTrip()) {
            // He will be straight back; that is not leaving the app.
            return;
        }
        backgroundedAt = SystemClock.elapsedRealtime();
        if (getMode(context) == MODE_IMMEDIATE) {
            lockNow(context);
        }
    }

    /** The phone screen turned off: the safest moment, whatever the setting says. */
    public static void onScreenOff(Context context) {
        int mode = getMode(context);
        if (mode == MODE_SCREEN_OFF || mode == MODE_IMMEDIATE) {
            lockNow(context);
        }
    }

    public static boolean isDeviceSecure(Context context) {
        KeyguardManager keyguard = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    /** True when the platform reports an enrolled biometric the system prompt can use. */
    public static boolean hasEnrolledBiometric(Context context) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.hardware.biometrics.BiometricManager manager =
                    context.getSystemService(android.hardware.biometrics.BiometricManager.class);
            return manager != null
                    && manager.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS;
        }
        if (Build.VERSION.SDK_INT == 29) {
            android.hardware.biometrics.BiometricManager manager =
                    context.getSystemService(android.hardware.biometrics.BiometricManager.class);
            return manager != null
                    && manager.canAuthenticate()
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS;
        }
        PackageManager pm = context.getPackageManager();
        boolean hardware = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
                || pm.hasSystemFeature(PackageManager.FEATURE_FACE)
                || pm.hasSystemFeature(PackageManager.FEATURE_IRIS);
        return Build.VERSION.SDK_INT >= 28 && hardware && isDeviceSecure(context);
    }

    /** Which unlock methods this phone actually offers, for the settings line. */
    public static String describeMethods(Context context) {
        PackageManager pm = context.getPackageManager();
        List<String> names = new ArrayList<String>();
        if (pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) {
            names.add(context.getString(R.string.bio_fingerprint));
        }
        if (pm.hasSystemFeature(PackageManager.FEATURE_FACE)) {
            names.add(context.getString(R.string.bio_face));
        }
        if (pm.hasSystemFeature(PackageManager.FEATURE_IRIS)) {
            names.add(context.getString(R.string.bio_iris));
        }
        if (names.isEmpty() || !hasEnrolledBiometric(context)) {
            return context.getString(R.string.lock_methods_none);
        }
        return context.getString(R.string.lock_methods, TextUtils.join(", ", names));
    }
}
