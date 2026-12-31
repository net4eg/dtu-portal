package com.ziad.dtuportal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

/**
 * The notification one download shows: the file's own name, how much of it has arrived, where it
 * is being kept, and, once it is there, a way to open it.
 *
 * <p>Its own channel, quiet on purpose: a download must not buzz or take over the screen every
 * time a byte arrives, but it must be visible in the shade and on the lock screen.
 */
final class DownloadNotifier {

    static final String CHANNEL_ID = "dtu_downloads_v2";
    /** One notification carries a whole batch of files, so eight files are not eight notices. */
    static final int BATCH_ID = 7711;
    /** The course batch's own line: the two batches can never cover each other's notice. */
    static final int COURSE_BATCH_ID = 7715;
    /** One notice for "the file arrived and can be opened", posted from the background. */
    private static final int DOWNLOADED_ID = 7790;
    /** The last context a notice was drawn from, so a batch can clear its own notice. */
    private static Context lastContext;
    /** The channel 1.5.2 made as a silent one; Android never raises an existing channel. */
    static final String OLD_CHANNEL_ID = "dtu_downloads";

    private static volatile boolean channelReady;

    private DownloadNotifier() {
    }

    /** The batch's own channel: low, silent, and never a heads-up for each file. */
    static final String CHANNEL_BATCH = "dtu_downloads_batch_v1";
    private static volatile boolean batchChannelReady;

    /**
     * A second channel for the whole-folder download, so the two can be tuned apart: the single
     * file keeps the loud one it always had, and «نزّل كل الملفات» gets a low, silent line that
     * updates itself in place instead of sounding for every file.
     */
    static void ensureBatchChannel(Context context) {
        context = localized(context);
        if (context == null || Build.VERSION.SDK_INT < 26 || batchChannelReady) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_BATCH,
                context.getString(R.string.download_channel_batch),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(context.getString(R.string.download_channel_batch_desc));
        channel.setShowBadge(false);
        channel.enableVibration(false);
        channel.setSound(null, null);
        manager.createNotificationChannel(channel);
        batchChannelReady = true;
    }

    static void ensureChannel(Context context) {
        context = localized(context);
        if (context == null || Build.VERSION.SDK_INT < 26 || channelReady) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        // High importance on purpose: Android only floats a banner over the screen for a HIGH
        // channel, and he wants to see the download at the top while it runs and again when it
        // lands. It sounds once at the start (setOnlyAlertOnce on the progress notification) and
        // once at the end, not on every progress tick.
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.download_channel), NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.download_channel_desc));
        channel.setShowBadge(false);
        channel.enableVibration(true);
        channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        manager.createNotificationChannel(channel);
        // The silent channel from 1.5.2 is removed, so it leaves his Android settings.
        try {
            manager.deleteNotificationChannel(OLD_CHANNEL_ID);
        } catch (Throwable ignored) {
        }
        channelReady = true;
    }

    /** Building the progress notification: name on top, size and percentage underneath. */
    static Notification progress(Context context, String name, long done, long total, String where) {
        context = localized(context);
        ensureChannel(context);
        Notification.Builder builder = builder(context);
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(name)
                .setContentText(progressText(context, done, total))
                .setSubText(where)
                .setPriority(Notification.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setShowWhen(false);
        if (total > 0L) {
            int percent = (int) Math.min(100L, Math.max(0L, done * 100L / total));
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    /** The batch's own progress line: the same words, on the quiet channel. */
    static Notification progressBatch(Context context, String name, long done, long total,
                                      String where) {
        context = localized(context);
        ensureBatchChannel(context);
        Notification.Builder builder = batchBuilder(context);
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(name)
                .setContentText(progressText(context, done, total))
                .setSubText(where)
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setShowWhen(false);
        if (total > 0L) {
            int percent = (int) Math.min(100L, Math.max(0L, done * 100L / total));
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    /** The finished download: the file name, where it went, and an action that opens it. */
    static Notification done(Context context, String name, Uri uri, String mime, String where) {
        context = localized(context);
        ensureChannel(context);
        Notification.Builder builder = builder(context);
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(name)
                .setContentText(where)
                .setStyle(new Notification.BigTextStyle().bigText(where))
                .setPriority(Notification.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setShowWhen(true);
        PendingIntent open = openIntent(context, uri, mime);
        // Nothing on the phone can open this file: the notice still leads somewhere, so a tap
        // opens the app instead of doing nothing at all.
        builder.setContentIntent(open != null ? open : appIntent(context));
        if (open != null) {
            builder.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_download),
                    context.getString(R.string.download_open), open).build());
        }
        // The same file, handed straight to WhatsApp or Telegram, without hunting for it.
        builder.addAction(new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_upload),
                context.getString(R.string.share_file),
                ShareActivity.intentFor(context, uri, mime, name)).build());
        return builder.build();
    }

    /** A download that never arrived: say so, with the name it was going to have. */
    static Notification failed(Context context, String name) {
        return failed(context, name, "");
    }

    /** The same, with the reason the downloader gave, when it gave one worth reading. */
    static Notification failed(Context context, String name, String reason) {
        context = localized(context);
        ensureChannel(context);
        Notification.Builder builder = builder(context);
        String body = name == null || name.length() == 0
                ? context.getString(R.string.download_failed_body_generic)
                : context.getString(R.string.download_failed_body, name);
        if (reason != null && reason.length() > 0) {
            body = body + "\n" + reason;
        }
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(context.getString(R.string.download_failed))
                .setContentText(body)
                // A notice that answers a tap with nothing reads as a broken app.
                .setContentIntent(appIntent(context))
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        return builder.build();
    }

    /** The whole batch in one notice: how far it got, and what to do about the ones that failed. */
    /**
     * The same notification, for a batch that has been waiting longer than any honest download
     * needs: it says the rest is still on its way, and offers no retry because nothing failed.
     */
    static void showBatchStalled(Context context, int done, int total, int failed) {
        if (context == null) {
            return;
        }
        context = localized(context);
        lastContext = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        ensureBatchChannel(context);
        Notification.Builder builder = batchBuilder(context);
        String title = context.getString(R.string.batch_title, done, total);
        String body = context.getString(R.string.batch_still, done, total);
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_DEFAULT)
                .setOnlyAlertOnce(true)
                .setOngoing(false)
                .setAutoCancel(true);
        Intent files = new Intent(context, FilesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        builder.setContentIntent(PendingIntent.getActivity(context, 7712, files,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        show(context, BATCH_ID, builder.build());
    }

    static void showBatch(Context context, int done, int total, int failed, boolean running,
                          boolean canRetry) {
        showBatch(context, done, total, failed, running, canRetry, "");
    }

    static void showBatch(Context context, int done, int total, int failed, boolean running,
                          boolean canRetry, String reason) {
        if (context == null) {
            return;
        }
        context = localized(context);
        lastContext = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        ensureBatchChannel(context);
        Notification.Builder builder = batchBuilder(context);
        String title = context.getString(R.string.batch_title, done, total);
        String body = running ? context.getString(R.string.batch_running)
                : (failed > 0 ? context.getString(R.string.batch_failed, failed)
                        : context.getString(R.string.batch_done));
        if (!running && failed > 0 && reason != null && reason.length() > 0) {
            // Why it did not arrive, so a refusal is not mistaken for a bad connection.
            body = body + "\n" + reason;
        }
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(running)
                .setAutoCancel(!running);
        Intent files = new Intent(context, FilesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        builder.setContentIntent(PendingIntent.getActivity(context, 7712, files,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        if (canRetry) {
            Intent retry = new Intent(context, BulkReceiver.class)
                    .setAction(BulkReceiver.ACTION_RETRY);
            PendingIntent again = PendingIntent.getBroadcast(context, 7713, retry,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_reload),
                    context.getString(R.string.batch_retry), again).build());
        }
        show(context, BATCH_ID, builder.build());
    }

    /**
     * The course batch as one quiet line on the background channel: the same notice the folder
     * batch uses, so «نزّل ملفات المادة» behaves the same way — one line that moves, no sound.
     */
    static void showCourseBatch(Context context, int done, int total, int failed, boolean running,
                                boolean paused) {
        if (context == null) {
            return;
        }
        context = localized(context);
        lastContext = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        ensureBatchChannel(context);
        Notification.Builder builder = batchBuilder(context);
        String title = context.getString(R.string.batch_title, done, total);
        String body;
        if (running) {
            body = context.getString(R.string.batch_running);
        } else if (paused) {
            body = context.getString(R.string.bulk_stopped, done, total);
        } else if (failed > 0) {
            body = context.getString(R.string.batch_failed, failed);
        } else {
            body = context.getString(R.string.batch_done);
        }
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(running)
                .setAutoCancel(!running);
        Intent files = new Intent(context, FilesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        builder.setContentIntent(PendingIntent.getActivity(context, 7712, files,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        show(context, COURSE_BATCH_ID, builder.build());
    }

    /** One file of the course batch arriving: the batch's own line moves, nothing else appears. */
    static void showCourseProgress(Context context, String name, long done, long total) {
        if (context == null) {
            return;
        }
        context = localized(context);
        lastContext = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        ensureBatchChannel(context);
        Notification.Builder builder = batchBuilder(context);
        String title = name == null || name.length() == 0
                ? context.getString(R.string.batch_running) : name;
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(progressText(context, done, total))
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setShowWhen(false);
        if (total > 0L) {
            int percent = (int) Math.min(100L, Math.max(0L, done * 100L / total));
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        show(context, COURSE_BATCH_ID, builder.build());
    }

    /**
     * The batch that was held back because he asked for Wi-Fi only: nothing failed, so it says the
     * rest is waiting rather than counting it against him.
     */
    static void showBatchWaiting(Context context, int done, int total, int waiting,
                                 boolean canRetry) {
        if (context == null) {
            return;
        }
        context = localized(context);
        lastContext = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        ensureBatchChannel(context);
        Notification.Builder builder = batchBuilder(context);
        String title = context.getString(R.string.batch_title, done, total);
        String body = context.getString(R.string.batch_waiting, done, total);
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(false)
                .setAutoCancel(true);
        Intent files = new Intent(context, FilesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        builder.setContentIntent(PendingIntent.getActivity(context, 7712, files,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        if (canRetry) {
            Intent retry = new Intent(context, BulkReceiver.class)
                    .setAction(BulkReceiver.ACTION_RETRY);
            PendingIntent again = PendingIntent.getBroadcast(context, 7713, retry,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_reload),
                    context.getString(R.string.batch_retry), again).build());
        }
        show(context, BATCH_ID, builder.build());
    }

    /**
     * A file that arrived while he was somewhere else: Android will not let the app open it from
     * the background, so the notice says it is here and offers to open it.
     */
    static void showDownloaded(Context context, String name, Uri uri, String mime) {
        if (context == null || uri == null) {
            return;
        }
        context = localized(context);
        ensureChannel(context);
        Notification.Builder builder = builder(context);
        String title = context.getString(R.string.downloaded_open);
        String body = name == null || name.length() == 0
                ? context.getString(R.string.download_where_downloads) : name;
        builder.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true);
        PendingIntent open = openIntent(context, uri, mime);
        if (open != null) {
            builder.setContentIntent(open);
        } else {
            builder.setContentIntent(appIntent(context));
        }
        show(context, DOWNLOADED_ID, builder.build());
    }

    /** Takes the batch notice away when a new batch starts. */
    static void cancelBatch() {
        Context context = lastContext;
        if (context != null) {
            cancel(context, BATCH_ID);
        }
    }

    static void show(Context context, int id, Notification notification) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.notify(id, notification);
        } catch (Throwable ignored) {
            // A notification that cannot be posted must never stop the download.
        }
    }

    static void cancel(Context context, int id) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            try {
                manager.cancel(id);
            } catch (Throwable ignored) {
            }
        }
    }

    /** "1.4 MB من 3.2 MB · 43%" in Arabic, "1.4 MB of 3.2 MB · 43%" in English. */
    static String progressText(Context context, long done, long total) {
        if (total > 0L) {
            int percent = (int) Math.min(100L, Math.max(0L, done * 100L / total));
            return context.getString(R.string.download_progress, size(done), size(total), percent);
        }
        return context.getString(R.string.download_progress_unknown, size(done));
    }

    /**
     * Bytes as the phone shows them: 980 B, 12.4 KB, 3.2 MB, 1.1 GB. The left-to-right mark keeps
     * "3.2 MB" together inside an Arabic sentence, where the unit would otherwise jump the number.
     */
    static String size(long bytes) {
        if (bytes < 1024L) {
            return "\u200E" + bytes + " B";
        }
        double value = bytes / 1024.0;
        if (value < 1024.0) {
            return "\u200E" + String.format(java.util.Locale.US, "%.0f KB", value);
        }
        value /= 1024.0;
        if (value < 1024.0) {
            return "\u200E" + String.format(java.util.Locale.US, "%.1f MB", value);
        }
        value /= 1024.0;
        return "\u200E" + String.format(java.util.Locale.US, "%.2f GB", value);
    }

    /** The app's own language, not the phone's: an Arabic app must not speak English in the shade. */
    private static Context localized(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return LocaleManager.wrap(context);
        } catch (Throwable t) {
            return context;
        }
    }

    /** Opens the app itself, for a notice whose own file has no app to open it. */
    private static PendingIntent appIntent(Context context) {
        try {
            Intent app = new Intent(context, WebActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return PendingIntent.getActivity(context, 7701, app,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Notification.Builder builder(Context context) {
        return Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
    }

    /** The same, on the quiet batch channel. */
    private static Notification.Builder batchBuilder(Context context) {
        return Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_BATCH)
                : new Notification.Builder(context);
    }

    /** Opens the saved file in whatever app handles its type; null when nothing can. */
    private static PendingIntent openIntent(Context context, Uri uri, String mime) {
        if (uri == null) {
            return null;
        }
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime == null || mime.length() == 0
                    ? "application/octet-stream" : mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            // Built without asking who can open it: with no <queries> in the manifest, Android 11
            // and later cannot see other apps, and the question answers "nobody" even when the
            // phone has a viewer. A type nothing handles simply does nothing when tapped.
            return PendingIntent.getActivity(context, uri.hashCode(), view,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            return null;
        }
    }
}
