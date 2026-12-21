package com.ziad.dtuportal;

import android.content.Context;

import com.google.firebase.FirebaseApp;
import com.google.firebase.crashlytics.FirebaseCrashlytics;

/**
 * What a crash report says about where it happened.
 *
 * <p>Crashlytics reports an unexpected close on its own once Firebase is configured; the one thing
 * it cannot know is which screen he was on, so every screen that already reports a count stamps its
 * name here as well. Best effort like the rest of the counting: a build without a Firebase config,
 * an older phone, or any failure leaves the app exactly as it was without it.
 */
final class Crash {

    private Crash() {
    }

    /** The screen on show, so a report says where it happened. */
    static void screen(Context context, String name) {
        if (context == null || name == null || name.length() == 0) {
            return;
        }
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                return;
            }
            FirebaseCrashlytics crashlytics = FirebaseCrashlytics.getInstance();
            if (crashlytics != null) {
                crashlytics.setCustomKey("screen", name);
            }
        } catch (Throwable ignored) {
            // Reporting a crash must never be the reason something fails.
        }
    }
}
