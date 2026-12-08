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
    private static final long RELOCK_AFTER_MS = 60000L;

    private static long unlockedAt = 0L;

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
    }

    /** True when the app must be unlocked before its content is shown. */
    public static boolean needsUnlock(Context context) {
        if (!isEnabled(context)) {
            return false;
        }
        if (unlockedAt == 0L) {
            return true;
        }
        return (SystemClock.elapsedRealtime() - unlockedAt) > RELOCK_AFTER_MS;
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
