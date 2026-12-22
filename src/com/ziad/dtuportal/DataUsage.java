package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * How much the app itself has downloaded this calendar month, kept on the phone and nowhere else.
 *
 * <p>Two numbers: files he downloaded, and update packages the app fetched. Nothing else is
 * counted - not what the rest of the phone downloaded, and nothing is ever sent anywhere. The
 * month rolls over on its own: the first download of a new month starts the count again.
 */
final class DataUsage {

    private static final String PREFS = "dtu_data_usage";
    private static final String KEY_MONTH = "month";
    private static final String KEY_FILES = "files";
    private static final String KEY_UPDATES = "updates";

    private DataUsage() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String monthNow() {
        return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date());
    }

    /** Adds a finished download. update=true counts it as an update package. */
    static synchronized void add(Context context, long bytes, boolean update) {
        if (context == null || bytes <= 0L) {
            return;
        }
        SharedPreferences prefs = prefs(context);
        String month = monthNow();
        if (!month.equals(prefs.getString(KEY_MONTH, ""))) {
            // A new month starts from zero, so last month's total never leaks into this one.
            prefs.edit().clear().putString(KEY_MONTH, month).apply();
        }
        String key = update ? KEY_UPDATES : KEY_FILES;
        prefs.edit().putLong(key, prefs.getLong(key, 0L) + bytes).apply();
    }

    static long files(Context context) {
        return current(context) ? prefs(context).getLong(KEY_FILES, 0L) : 0L;
    }

    static long updates(Context context) {
        return current(context) ? prefs(context).getLong(KEY_UPDATES, 0L) : 0L;
    }

    static long total(Context context) {
        return files(context) + updates(context);
    }

    static void reset(Context context) {
        prefs(context).edit().clear().putString(KEY_MONTH, monthNow()).apply();
    }

    /** False when the stored total belongs to an earlier month and has not been cleared yet. */
    private static boolean current(Context context) {
        return monthNow().equals(prefs(context).getString(KEY_MONTH, ""));
    }
}
