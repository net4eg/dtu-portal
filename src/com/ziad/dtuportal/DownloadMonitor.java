package com.ziad.dtuportal;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Watches the downloads the app handed to Android and keeps one notification per file: the name,
 * the moving percentage, and, when it lands, a sound and a button that opens it.
 *
 * <p>Android's own downloader posts an entry too, but that notification belongs to the system and
 * cannot be made to sound or to carry an action, so the app says its own word as well. The watch
 * asks the downloader once a second while the app is alive, stops the moment every file has landed
 * or failed, and never runs when nothing is downloading. The same reporting is used when the app is
 * opened by the downloader's own completion broadcast, so the last word is the same either way.
 */
final class DownloadMonitor {

    /** How long a queued download may sit at zero bytes before the app takes it over. */
    private static final long START_GRACE_MS = 6000L;

    private static final Map<Long, String> names = new LinkedHashMap<Long, String>();
    /** What to run if Android's downloader accepts the request and never starts it. */
    private static final Map<Long, Runnable> fallbacks = new LinkedHashMap<Long, Runnable>();
    private static final Map<Long, Long> queuedAt = new LinkedHashMap<Long, Long>();
    private static Handler handler;
    private static boolean polling;

    private DownloadMonitor() {
    }

    /** Follows one file of a batch: no per-file notice and no takeover fallback. */
    static void watchBatch(Context context, long id, String name) {
        if (context == null || id < 0L) {
            return;
        }
        synchronized (names) {
            names.put(id, name == null ? "" : name);
            queuedAt.put(id, SystemClock.elapsedRealtime());
        }
        poll(context);
    }

    /** Starts following one download the app just queued. */
    static void watch(Context context, long id, String name) {
        watch(context, id, name, null);
    }

    /**
     * The same, with the work to do if Android's downloader takes the request and then never
     * starts it: a phone whose download service is disabled would otherwise sit at nothing for
     * ever, which is exactly the shape of "I tapped and nothing happened".
     */
    static void watch(Context context, long id, String name, Runnable fallback) {
        if (context == null || id < 0L) {
            return;
        }
        synchronized (names) {
            names.put(id, name == null ? "" : name);
            if (fallback != null) {
                fallbacks.put(id, fallback);
            }
            queuedAt.put(id, SystemClock.elapsedRealtime());
        }
        start(context.getApplicationContext());
    }

    private static void start(final Context context) {
        if (context == null || polling) {
            return;
        }
        polling = true;
        handler = new Handler(Looper.getMainLooper());
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (!poll(context)) {
                    polling = false;
                    return;
                }
                handler.postDelayed(this, 1000L);
            }
        });
    }

    /** One pass over everything still running. False means nothing is left to watch. */
    private static boolean poll(Context context) {
        List<Long> ids;
        synchronized (names) {
            ids = new ArrayList<Long>(names.keySet());
        }
        if (ids.isEmpty()) {
            return false;
        }
        DownloadManager manager =
                (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            synchronized (names) {
                names.clear();
            }
            return false;
        }
        boolean active = false;
        for (Long id : ids) {
            String name;
            synchronized (names) {
                name = names.get(id);
            }
            if (!step(context, manager, id, name)) {
                continue;
            }
            active = true;
        }
        return active;
    }

    /** Reports one download's current state. True while it is still going. */
    private static boolean step(Context context, DownloadManager manager, long id, String name) {
        try {
            Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null) {
                forget(id);
                return false;
            }
            String title = name;
            String type = "";
            int status = -1;
            long done = 0L;
            long total = -1L;
            int reason = 0;
            try {
                if (!cursor.moveToFirst()) {
                    forget(id);
                    return false;
                }
                int column = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE);
                if (column >= 0 && title != null && title.length() == 0) {
                    title = cursor.getString(column);
                }
                column = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE);
                if (column >= 0) {
                    type = cursor.getString(column);
                }
                column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                if (column >= 0) {
                    status = cursor.getInt(column);
                }
                column = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                if (column >= 0) {
                    done = cursor.getLong(column);
                }
                column = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                if (column >= 0) {
                    total = cursor.getLong(column);
                }
                column = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
                if (column >= 0) {
                    reason = cursor.getInt(column);
                }
            } finally {
                cursor.close();
            }
            String label = title == null || title.length() == 0 ? "" : title;
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                Uri file = manager.getUriForDownloadedFile(id);
                // What the app itself downloaded this month, counted on the phone only.
                DataUsage.add(context, total > 0L ? total : done, false);
                CourseFiles.note(context, id, true);
                if (BulkDownloads.owns(id)) {
                    BulkDownloads.note(context, id, true);
                    forget(id);
                    return false;
                }
                if (file != null) {
                    DownloadNotifier.show(context, notificationId(id), DownloadNotifier.done(context,
                            label, file, type, context.getString(R.string.download_where_downloads)));
                }
                forget(id);
                return false;
            }
            if (status == DownloadManager.STATUS_FAILED) {
                CourseFiles.note(context, id, false);
                if (BulkDownloads.owns(id)) {
                    BulkDownloads.note(context, id, false);
                    forget(id);
                    return false;
                }
                DownloadNotifier.show(context, notificationId(id),
                        DownloadNotifier.failed(context, label, reasonText(reason)));
                forget(id);
                return false;
            }
            Runnable fallback;
            long waited;
            synchronized (names) {
                fallback = fallbacks.get(id);
                Long at = queuedAt.get(id);
                waited = at == null ? 0L : SystemClock.elapsedRealtime() - at;
            }
            // A download waiting for Wi-Fi is waiting on purpose, not stalled: never take it over.
            boolean waitingForNetwork = reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI
                    || reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK
                    || reason == DownloadManager.PAUSED_WAITING_TO_RETRY;
            if (fallback != null && status == DownloadManager.STATUS_PENDING && done <= 0L
                    && waited >= START_GRACE_MS && !waitingForNetwork) {
                // Accepted and never started. Drop it and let the app's own downloader take over,
                // so the file arrives instead of the app waiting on a downloader that is not there.
                try {
                    manager.remove(id);
                } catch (Throwable ignored) {
                }
                DownloadNotifier.cancel(context, notificationId(id));
                forget(id);
                fallback.run();
                return false;
            }
            // Still going, or waiting for a network that comes back: keep the entry up to date.
            DownloadNotifier.show(context, notificationId(id), DownloadNotifier.progress(context,
                    label, done, total, context.getString(R.string.download_saving_to)));
            return true;
        } catch (Throwable t) {
            forget(id);
            return false;
        }
    }

    /** One look at a download, used when the system says it has finished. */
    static void report(Context context, long id) {
        if (context == null || id < 0L) {
            return;
        }
        DownloadManager manager =
                (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            return;
        }
        String name = "";
        synchronized (names) {
            String known = names.get(id);
            if (known != null) {
                name = known;
            }
        }
        step(context, manager, id, name);
    }

    private static void forget(long id) {
        synchronized (names) {
            names.remove(id);
            fallbacks.remove(id);
            queuedAt.remove(id);
        }
    }

    /** One notification per download, so two files finishing together both stay in the shade. */
    private static int notificationId(long id) {
        return 20000 + (int) (id % 10000L);
    }

    /** "HTTP 403" is worth saying: it is the difference between a dead link and a dead session. */
    private static String reasonText(int reason) {
        if (reason >= 400 && reason <= 599) {
            return "HTTP " + reason;
        }
        return "";
    }
}
