package com.ziad.dtuportal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

/** Posts the "a new version is out" notification that opens the update prompt. */
final class UpdateNotifier {

    private static final String CHANNEL_ID = "updates_v2";
    /** The default channel 1.5.3 made; Android never raises an existing channel's importance. */
    private static final String OLD_CHANNEL_ID = "updates";
    private static final int NOTIFICATION_ID = 4102;
    /** The mandatory-update warning, separate so it never overwrites the normal notice. */
    private static final int MANDATORY_ID = 4103;

    private UpdateNotifier() {
    }

    /** The change summary from the release notes, or the plain fallback line. */
    private static String text(Context context) {
        String summary = UpdateChecker.pendingSummary(context);
        return summary.length() > 0 ? summary : context.getString(R.string.notif_body);
    }

    /** Removes the leftover notice once this build is the newest one. */
    static void clear(Context context) {
        try {
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.cancel(NOTIFICATION_ID);
            }
        } catch (Throwable ignored) {
            // A notification that cannot be cancelled must never break anything.
        }
    }

    /** One notification when a mandatory update starts its 24 hours. */
    static void mandatory(Context context, String version) {
        try {
            context = LocaleManager.wrap(context);
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) {
                return;
            }
            String title = context.getString(R.string.force_notif_title);
            String body = context.getString(R.string.force_notif_body);
            NoticeLog.add(context, NoticeLog.KIND_UPDATE, title, body, 0L,
                    "mandatory-" + (version == null ? "" : version));
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        context.getString(R.string.notif_channel),
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription(context.getString(R.string.notif_channel_desc));
                channel.enableVibration(true);
                channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                manager.createNotificationChannel(channel);
            }
            Intent open = new Intent(context, MainActivity.class);
            open.putExtra(MainActivity.EXTRA_UPDATE, true);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, 1, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            builder.setSmallIcon(R.drawable.ic_notif_update)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setContentIntent(pending)
                    .setAutoCancel(true);
            manager.notify(MANDATORY_ID, builder.build());
        } catch (Throwable ignored) {
            // A warning that cannot be posted must never break the app.
        }
    }

    static void notifyAvailable(Context context, String version) {
        try {
            // The app's own language, not the phone's, so the notice matches the screen.
            context = LocaleManager.wrap(context);
            if (UpdateChecker.alreadyNotified(context, version)) {
                return;
            }
            NoticeLog.add(context, NoticeLog.KIND_UPDATE,
                    context.getString(R.string.notif_title, UpdateChecker.prettyVersion(version)),
                    text(context), 0L, version);
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                // High on purpose: an update he cannot see is an update he does not install.
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        context.getString(R.string.notif_channel),
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription(context.getString(R.string.notif_channel_desc));
                channel.enableVibration(true);
                channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                manager.createNotificationChannel(channel);
                try {
                    manager.deleteNotificationChannel(OLD_CHANNEL_ID);
                } catch (Throwable ignored) {
                }
            }
            Intent open = new Intent(context, MainActivity.class);
            open.putExtra(MainActivity.EXTRA_UPDATE, true);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            builder.setSmallIcon(R.drawable.ic_notif_update)
                    .setContentTitle(context.getString(R.string.notif_title, UpdateChecker.prettyVersion(version)))
                    .setContentText(text(context))
                    .setStyle(new Notification.BigTextStyle().bigText(text(context)))
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setContentIntent(pending)
                    .setAutoCancel(true);
            manager.notify(NOTIFICATION_ID, builder.build());
            UpdateChecker.markNotified(context, version);
        } catch (Throwable ignored) {
            // A missing notification must never crash the app.
        }
    }
}
