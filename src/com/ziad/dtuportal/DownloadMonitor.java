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

    private static final String PREFS = "dtu_portal_prefs";
    /** The ids this app handed to the downloader, newest last, so a broadcast can be checked. */
    private static final String KEY_OWNED = "download_owned_ids";
    /** Ids already reported as finished, so the loop and the broadcast cannot both count one. */
    private static final String KEY_DONE = "download_reported_ids";
    private static final int OWNED_LIMIT = 100;

    /** What a caller asked to happen when one particular download lands, or gives up. */
    interface Opener {
        void open(Uri file);

        void failed();
    }

    private static final Map<Long, String> names = new LinkedHashMap<Long, String>();
    private static final Map<Long, Opener> openers = new LinkedHashMap<Long, Opener>();
    /** What to run if Android's downloader accepts the request and never starts it. */
    private static final Map<Long, Runnable> fallbacks = new LinkedHashMap<Long, Runnable>();
    private static final Map<Long, Long> queuedAt = new LinkedHashMap<Long, Long>();
    /** Ids Android's downloader gave up on and the app's own downloader took over. */
    private static final java.util.Set<Long> retried = new java.util.HashSet<Long>();
    private static Handler handler;
    private static boolean polling;

    private DownloadMonitor() {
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
        rememberOwned(context, id);
        start(context.getApplicationContext());
    }

    /**
     * Follows one download and runs the opener the moment it lands, or says it failed. Used by a
     * tap on a file row, which downloads the file and then hands it to another app.
     */
    static void openWhenDone(Context context, long id, String name, Opener opener) {
        if (context == null || id < 0L || opener == null) {
            return;
        }
        synchronized (names) {
            names.put(id, name == null ? "" : name);
            openers.put(id, opener);
            queuedAt.put(id, SystemClock.elapsedRealtime());
        }
        rememberOwned(context, id);
        start(context.getApplicationContext());
    }

    private static Opener takeOpener(long id) {
        synchronized (names) {
            return openers.remove(id);
        }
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
                boolean more;
                try {
                    more = poll(context);
                } catch (Throwable t) {
                    // Following a download must never be the reason the app closes: one bad pass
                    // is skipped, the next one tries again.
                    CrashLog.note("monitor pass", t);
                    more = true;
                }
                if (!more) {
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
                if (!firstReport(context, id)) {
                    forget(id);
                    return false;
                }
                Uri file = manager.getUriForDownloadedFile(id);
                Opener opener = takeOpener(id);
                if (opener != null) {
                    try {
                        if (file != null) {
                            opener.open(file);
                        } else {
                            opener.failed();
                        }
                    } catch (Throwable ignored) {
                        // Opening it is what he asked for; the notice below still stands.
                    }
                }
                // What the app itself downloaded this month, counted on the phone only.
                DataUsage.add(context, total > 0L ? total : done, false);
                CourseFiles.note(context, id, true);
                boolean inBatch = CourseFiles.ownsDownload(id);
                if (file != null && !inBatch) {
                    DownloadNotifier.show(context, notificationId(context, id), DownloadNotifier.done(context,
                            label, file, type, context.getString(R.string.download_where_downloads)));
                } else if (file == null) {
                    // No file to hand over: the progress notice must not be left saying it is
                    // still downloading something that has finished.
                    DownloadNotifier.cancel(context, notificationId(context, id));
                }
                forget(id);
                return false;
            }
            if (status == DownloadManager.STATUS_FAILED) {
                if (!firstReport(context, id)) {
                    forget(id);
                    return false;
                }
                CrashLog.note("job " + id + " failed: " + reason + " ("
                        + reasonText(context, reason) + ") type=" + type + " name=" + label, null);
                // Android's downloader gave up halfway - usually a connection that dropped on a
                // server that cannot resume it. The file is handed once to the app's own
                // downloader, which starts from the first byte and keeps running in a foreground
                // service while he is away from the screen, instead of leaving him with a failure.
                Runnable retry;
                boolean first;
                synchronized (names) {
                    retry = fallbacks.get(id);
                }
                synchronized (retried) {
                    first = retried.add(id);
                }
                if (retry != null && first) {
                    DownloadNotifier.cancel(context, notificationId(context, id));
                    forget(id);
                    retry.run();
                    return false;
                }
                Opener opener = takeOpener(id);
                if (opener != null) {
                    try {
                        opener.failed();
                    } catch (Throwable ignored) {
                    }
                }
                CourseFiles.note(context, id, false);
                if (!CourseFiles.ownsDownload(id)) {
                    DownloadNotifier.show(context, notificationId(context, id),
                            DownloadNotifier.failed(context, label, reasonText(context, reason)));
                }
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
                DownloadNotifier.cancel(context, notificationId(context, id));
                forget(id);
                fallback.run();
                return false;
            }
            // Still going, or waiting for a network that comes back: keep the entry up to date.
            if (CourseFiles.ownsDownload(id)) {
                // A course batch keeps one quiet line for the whole run: this file moves it.
                DownloadNotifier.showCourseProgress(context, label, done, total);
                return true;
            }
            DownloadNotifier.show(context, notificationId(context, id), DownloadNotifier.progress(context,
                    label, done, total, context.getString(R.string.download_saving_to)));
            return true;
        } catch (Throwable t) {
            // Whatever went wrong here, a notice that says "downloading" would be a lie.
            DownloadNotifier.cancel(context, notificationId(context, id));
            forget(id);
            return false;
        }
    }

    /** Drops one download this app queued, for a job that turned out to be a duplicate. */
    static void cancel(Context context, long id) {
        if (context == null || id < 0L) {
            return;
        }
        try {
            DownloadManager manager =
                    (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager != null) {
                manager.remove(id);
            }
        } catch (Throwable ignored) {
        }
        try {
            DownloadNotifier.cancel(context, notificationId(context, id));
        } catch (Throwable ignored) {
        }
        forget(id);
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
        try {
            step(context, manager, id, name);
        } catch (Throwable t) {
            CrashLog.note("report", t);
        }
    }

    /** Records a download this app queued, so its completion broadcast can be trusted later. */
    private static void rememberOwned(Context context, long id) {
        if (context == null || id < 0L) {
            return;
        }
        try {
            android.content.SharedPreferences prefs =
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String current = prefs.getString(KEY_OWNED, "");
            String value = current.length() == 0 ? Long.toString(id) : current + "," + id;
            String[] parts = value.split(",");
            if (parts.length > OWNED_LIMIT) {
                StringBuilder kept = new StringBuilder();
                for (int i = parts.length - OWNED_LIMIT; i < parts.length; i++) {
                    if (kept.length() > 0) {
                        kept.append(',');
                    }
                    kept.append(parts[i]);
                }
                value = kept.toString();
            }
            prefs.edit().putString(KEY_OWNED, value).apply();
        } catch (Throwable ignored) {
        }
    }

    /** True only for a download this app queued. A broadcast for anything else is ignored. */
    static boolean owns(Context context, long id) {
        if (context == null || id < 0L) {
            return false;
        }
        try {
            String current = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_OWNED, "");
            if (current.length() == 0) {
                return false;
            }
            String needle = Long.toString(id);
            for (String part : current.split(",")) {
                if (needle.equals(part.trim())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * True the first time this download is reported finished, false after that. The repeating loop
     * and the completion broadcast can both look at the same download; the file must be counted,
     * and the notice posted, once.
     */
    private static boolean firstReport(Context context, long id) {
        if (context == null || id < 0L) {
            return true;
        }
        try {
            android.content.SharedPreferences prefs =
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String current = prefs.getString(KEY_DONE, "");
            String needle = Long.toString(id);
            if (current.length() > 0) {
                for (String part : current.split(",")) {
                    if (needle.equals(part.trim())) {
                        return false;
                    }
                }
            }
            String value = current.length() == 0 ? needle : current + "," + needle;
            String[] parts = value.split(",");
            if (parts.length > OWNED_LIMIT) {
                StringBuilder kept = new StringBuilder();
                for (int i = parts.length - OWNED_LIMIT; i < parts.length; i++) {
                    if (kept.length() > 0) {
                        kept.append(',');
                    }
                    kept.append(parts[i]);
                }
                value = kept.toString();
            }
            prefs.edit().putString(KEY_DONE, value).apply();
        } catch (Throwable ignored) {
        }
        return true;
    }

    private static void forget(long id) {
        synchronized (names) {
            names.remove(id);
            fallbacks.remove(id);
            openers.remove(id);
            queuedAt.remove(id);
        }
    }

    /** Notification ids already handed out, so no two downloads can ever share one. */
    private static final String KEY_NOTICE_IDS = "download_notice_ids";
    private static final Map<Long, Integer> noticeIds = new LinkedHashMap<Long, Integer>();

    /**
     * One notification per download, from ids that are handed out once and remembered: a download
     * id that happens to be 10000 away from another can no longer take its notification over.
     */
    private static synchronized int notificationId(Context context, long id) {
        try {
            return notificationIdFor(context, id);
        } catch (Throwable t) {
            // A notice id must never be worth a crash: the fallback is the old plain one.
            return 20000 + (int) Math.abs(id % 10000L);
        }
    }

    private static synchronized int notificationIdFor(Context context, long id) {
        Integer known = noticeIds.get(id);
        if (known == null) {
            loadNoticeIds(context);
            known = noticeIds.get(id);
        }
        if (known != null) {
            return known;
        }
        int next = 20001;
        while (noticeIds.containsValue(next)) {
            next++;
        }
        noticeIds.put(id, next);
        while (noticeIds.size() > 200) {
            java.util.Iterator<Long> oldest = noticeIds.keySet().iterator();
            if (!oldest.hasNext()) {
                break;
            }
            oldest.next();
            oldest.remove();
        }
        saveNoticeIds(context);
        return next;
    }

    private static void loadNoticeIds(Context context) {
        if (context == null) {
            return;
        }
        try {
            String stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_NOTICE_IDS, "");
            if (stored == null || stored.length() == 0) {
                return;
            }
            String[] pairs = stored.split(",");
            for (String pair : pairs) {
                int colon = pair.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                try {
                    noticeIds.put(Long.parseLong(pair.substring(0, colon)),
                            Integer.parseInt(pair.substring(colon + 1)));
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void saveNoticeIds(Context context) {
        if (context == null) {
            return;
        }
        try {
            StringBuilder out = new StringBuilder();
            for (Map.Entry<Long, Integer> entry : noticeIds.entrySet()) {
                if (out.length() > 0) {
                    out.append(',');
                }
                out.append(entry.getKey()).append(':').append(entry.getValue());
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_NOTICE_IDS, out.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** "HTTP 403" is worth saying: it is the difference between a dead link and a dead session. */
    /** Why the downloader stopped, in words he can act on, with its code for a report. */
    private static String reasonText(Context context, int reason) {
        if (reason >= 400 && reason <= 599) {
            return "HTTP " + reason;
        }
        int string;
        switch (reason) {
            case DownloadManager.ERROR_CANNOT_RESUME:
                string = R.string.download_reason_cannot_resume;
                break;
            case DownloadManager.ERROR_HTTP_DATA_ERROR:
                string = R.string.download_reason_http_data;
                break;
            case DownloadManager.ERROR_INSUFFICIENT_SPACE:
                string = R.string.download_reason_space;
                break;
            case DownloadManager.ERROR_FILE_ERROR:
                string = R.string.download_reason_file;
                break;
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS:
                string = R.string.download_reason_redirects;
                break;
            case DownloadManager.ERROR_DEVICE_NOT_FOUND:
                string = R.string.download_reason_storage;
                break;
            default:
                string = R.string.download_reason_unknown;
                break;
        }
        try {
            return context.getString(string, reason);
        } catch (Throwable t) {
            return "";
        }
    }
}
