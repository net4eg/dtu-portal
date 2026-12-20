package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The per-widget settings, kept by widget id so two widgets on the same home screen can show
 * different things. Nothing here touches the reminder list itself: it only decides what a given
 * widget draws from it.
 */
final class WidgetStore {

    static final String MODE_ALL = "all";
    static final String MODE_EXAMS = "exams";
    static final String MODE_NEAREST = "nearest";

    private static final String PREFS = "dtu_widget_prefs";
    private static final long REFRESH_MS = 2500L;

    private WidgetStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String mode(Context context, int id) {
        return prefs(context).getString("mode_" + id, MODE_ALL);
    }

    static void setMode(Context context, int id, String mode) {
        prefs(context).edit().putString("mode_" + id, mode).apply();
    }

    /** The moment a manual refresh started, so the widget can say it is working. */
    static void markRefresh(Context context, int id) {
        prefs(context).edit().putLong("refreshed_" + id, System.currentTimeMillis()).apply();
    }

    static long refreshedAt(Context context, int id) {
        return prefs(context).getLong("refreshed_" + id, 0L);
    }

    static boolean refreshing(Context context, int id) {
        long at = refreshedAt(context, id);
        return at > 0L && System.currentTimeMillis() - at < REFRESH_MS;
    }

    /** Clears the "refreshing" line once the repaint that follows the tap has happened. */
    static void clearRefresh(Context context, int id) {
        prefs(context).edit().remove("refreshed_" + id).apply();
    }

    /** Drops everything kept for a widget the launcher has removed. */
    static void forget(Context context, int id) {
        prefs(context).edit()
                .remove("mode_" + id)
                .remove("refreshed_" + id)
                .apply();
    }
}
