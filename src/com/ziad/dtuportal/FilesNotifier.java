package com.ziad.dtuportal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.List;

/**
 * The «فيه ملف جديد» notice: one entry for the whole batch, in the app's own channel.
 *
 * <p>Its own channel at normal importance, so it shows in the shade without taking the screen like
 * a download does. Posted under a tag of its own: the ids the app already uses for reminders and
 * downloads spread over a wide range, and a tag keeps this notice out of that space entirely.
 */
final class FilesNotifier {

    static final String CHANNEL_ID = "dtu_files_v1";
    /** The notice's tag: what keeps its id from ever meeting a reminder's or a download's. */
    private static final String TAG = "files";
    private static final int ID = 4500;
    private static final int REQ_OPEN = 4520;

    private static volatile boolean channelReady;

    private FilesNotifier() {
    }

    private static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26 || channelReady) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.files_new_channel),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.files_new_channel_desc));
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
        channelReady = true;
    }

    /** One notice for the files that just arrived, and a line in the app's own notices list. */
    static void notifyNew(Context context, List<FilesStore.Item> files) {
        if (context == null || files == null || files.isEmpty()) {
            return;
        }
        Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        app = LocaleManager.wrap(app);
        String title = app.getString(R.string.files_new_title);
        String body = files.size() == 1
                ? files.get(0).name
                : app.getResources().getQuantityString(R.plurals.files_new_many,
                        files.size(), files.size());
        NoticeLog.add(app, NoticeLog.KIND_FILES, title, body, 0L, "");
        if (!Permissions.notificationsAllowed(app)) {
            // Notifications are off for the app: the badge still marks the row, and the line in
            // the notices list is still there when he opens it.
            return;
        }
        ensureChannel(app);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(app, CHANNEL_ID)
                : new Notification.Builder(app);
        builder.setSmallIcon(R.drawable.ic_file)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(openIntent(app));
        NotificationManager manager =
                (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.notify(TAG, ID, builder.build());
        } catch (Throwable tagged) {
            // A tag the system refuses must not swallow the notice: post it plainly.
            try {
                manager.notify(ID, builder.build());
            } catch (Throwable ignored) {
                // A notice that cannot be posted must never break the screen that asked for it.
            }
        }
    }

    /** He opened the Files screen: the notice has done its job. */
    static void cancel(Context context) {
        if (context == null) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.cancel(TAG, ID);
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent openIntent(Context context) {
        Intent files = new Intent(context, FilesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, REQ_OPEN, files,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
