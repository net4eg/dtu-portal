package com.ziad.dtuportal;

import android.content.Context;
import android.os.Bundle;

import com.google.firebase.analytics.FirebaseAnalytics;

/**
 * The only thing this app sends to Google about how it is used: counts.
 *
 * <p>Three facts, and nothing else: that the app was opened, which screen was opened, and which
 * portal was opened. No name, no email, no student number, no page title, no URL, no search text,
 * and no advertising ID (the manifest turns that collection off). Firebase attaches a random
 * app-instance identifier to the counts, which is why the About screen says what it says and never
 * calls this anonymous.
 *
 * <p>Every call is best effort: no network, no Play services or an older phone leaves the app
 * working exactly as it does without it.
 */
final class Analytics {

    private Analytics() {
    }

    /** A screen was opened: "home", "dates", "settings", "about", "files", "notices". */
    static void screen(Context context, String name) {
        send(context, "screen", "name", name);
        // The same screen name rides along on a crash report, so it says where it happened.
        Crash.screen(context, name);
    }

    /** A portal was opened: "site1" or "site2". */
    static void portal(Context context, String key) {
        send(context, "portal_open", "portal", key);
    }

    private static void send(Context context, String event, String key, String value) {
        if (context == null || value == null || value.length() == 0) {
            return;
        }
        try {
            FirebaseAnalytics analytics = FirebaseAnalytics.getInstance(context);
            if (analytics == null) {
                return;
            }
            Bundle params = new Bundle();
            params.putString(key, value);
            analytics.logEvent(event, params);
        } catch (Throwable ignored) {
            // Counting is never allowed to be the reason a screen fails.
        }
    }
}
