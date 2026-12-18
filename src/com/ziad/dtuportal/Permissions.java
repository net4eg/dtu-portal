package com.ziad.dtuportal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Toast;

/**
 * The things Android can block that the app actually depends on: posting the update notice,
 * running the hourly check on time, and firing a reminder at the minute he chose. Both are asked once, with a sentence in
 * front of the system dialog saying what they are for, and both stay reachable from
 * Settings afterwards.
 */
final class Permissions {

    static final int REQUEST_NOTIFICATIONS = 41;

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_ASKED_NOTIFICATIONS = "asked_notification_permission";
    private static final String KEY_ASKED_BATTERY = "asked_battery_exemption";
    private static final String KEY_ASKED_EXACT = "asked_exact_alarm_permission";

    private Permissions() {
    }

    /** Android 13 and up needs the user's yes; older versions grant it at install. */
    static boolean notificationsAllowed(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            if (Build.VERSION.SDK_INT < 24) {
                return true;
            }
            android.app.NotificationManager manager = (android.app.NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            return manager == null || manager.areNotificationsEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    /** True when Android is allowed to run the app's background work without holding it back. */
    static boolean batteryExempt(Context context) {
        try {
            PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return power == null || power.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable t) {
            return true;
        }
    }

    /** Where the user can change the notification answer himself. */
    static Intent notificationSettings(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        }
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.getPackageName()));
    }

    /**
     * Asks the system for the battery exemption when the app does not have it yet, and
     * otherwise opens the list where it can be undone. Every path is guarded: a phone whose
     * settings app does not answer falls back to the app's own details page.
     */
    static void openBatterySettings(Activity activity) {
        if (activity == null) {
            return;
        }
        if (!batteryExempt(activity)) {
            try {
                activity.startActivity(new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + activity.getPackageName())));
                return;
            } catch (Throwable ignored) {
                // Fall through to the list, then to the app's page.
            }
        }
        try {
            activity.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        } catch (Throwable ignored) {
            // Fall through to the app's page.
        }
        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + activity.getPackageName())));
        } catch (Throwable t) {
            Toast.makeText(activity, R.string.perm_battery_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Runs once per permission, on the first open of this version. Each step explains itself
     * first, a "not now" answer is respected, and neither is ever asked a second time from
     * here: after that the Settings rows are the way back.
     */
    static void firstRun(final Activity activity) {
        if (activity == null) {
            return;
        }
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        boolean askedNotifications = prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false);
        boolean askedBattery = prefs.getBoolean(KEY_ASKED_BATTERY, false);
        boolean askedExact = prefs.getBoolean(KEY_ASKED_EXACT, false);
        if (!askedNotifications && Build.VERSION.SDK_INT >= 33 && !notificationsAllowed(activity)) {
            explainNotifications(activity);
            return;
        }
        if (!askedBattery && !batteryExempt(activity)) {
            explainBattery(activity);
            return;
        }
        // From Android 14 the app is refused exact alarms until he says yes, and without them a
        // reminder can land up to an hour late. Asked once, like the two above.
        if (!askedExact && !Dates.exactAllowed(activity)) {
            explainExactAlarms(activity);
        }
    }

    /** Reminders to the minute need their own yes on Android 12 and later. */
    private static void explainExactAlarms(final Activity activity) {
        if (activity == null) {
            return;
        }
        mark(activity, KEY_ASKED_EXACT);
        AppDialog.show(activity,
                activity.getString(R.string.perm_exact_ask_title),
                activity.getString(R.string.perm_exact_ask_body),
                activity.getString(R.string.perm_allow),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        try {
                            Intent intent = Dates.exactSettingsIntent(activity);
                            if (intent != null) {
                                activity.startActivity(intent);
                            }
                        } catch (Throwable ignored) {
                            // A phone without that screen still keeps the reminder, just not to the minute.
                        }
                    }
                },
                activity.getString(R.string.perm_later), null);
    }

    private static void explainNotifications(final Activity activity) {
        AppDialog.show(activity,
                activity.getString(R.string.perm_notif_ask_title),
                activity.getString(R.string.perm_notif_ask_body),
                activity.getString(R.string.perm_allow),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        mark(activity, KEY_ASKED_NOTIFICATIONS);
                        if (Build.VERSION.SDK_INT >= 33) {
                            try {
                                activity.requestPermissions(
                                        new String[]{"android.permission.POST_NOTIFICATIONS"},
                                        REQUEST_NOTIFICATIONS);
                                return;
                            } catch (Throwable ignored) {
                                // No system dialog on this build: the Settings row still works.
                            }
                        }
                        explainBattery(activity);
                    }
                },
                activity.getString(R.string.perm_later),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        mark(activity, KEY_ASKED_NOTIFICATIONS);
                        explainBattery(activity);
                    }
                });
    }

    /** Called when the system notification dialog has been answered, whatever the answer. */
    static void afterNotificationRequest(Activity activity) {
        explainBattery(activity);
    }

    private static void explainBattery(final Activity activity) {
        if (activity == null) {
            return;
        }
        mark(activity, KEY_ASKED_BATTERY);
        AppDialog.show(activity,
                activity.getString(R.string.perm_battery_ask_title),
                activity.getString(R.string.perm_battery_ask_body),
                activity.getString(R.string.perm_battery_allow),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        openBatterySettings(activity);
                    }
                },
                activity.getString(R.string.perm_later), null);
    }

    private static void mark(Context context, String key) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(key, true).apply();
    }
}
