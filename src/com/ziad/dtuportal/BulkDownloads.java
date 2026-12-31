package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * «نزّل كل الملفات»: every file in the folder he is looking at, one after another.
 *
 * <p>The app streams them itself, with the same routine a single download uses, so a batch never
 * depends on anything the phone's downloader may or may not start. One notification carries the
 * whole batch — «نزّل ٣ من ٨» — and at the end it says plainly how many arrived and how many did
 * not, with the reason when there is one, and a retry for the files that failed. A file that is
 * already in the folder counts as arrived and is never fetched twice.
 */
final class BulkDownloads {

    /** Files the app is streaming, by the file's own id, until each one reports back. */
    private static final Map<String, FilesStore.Item> streaming =
            new LinkedHashMap<String, FilesStore.Item>();
    private static final List<FilesStore.Item> failed = new ArrayList<FilesStore.Item>();
    /** Files that were never tried because the batch waits for Wi-Fi: waiting, not failed. */
    private static final List<FilesStore.Item> waiting = new ArrayList<FilesStore.Item>();
    private static int total;
    private static int done;
    private static boolean running;
    /** How often the batch re-checks its own cap while files are still on their way. */
    private static final long WATCH_MS = 15000L;
    /** After this long, the notification says plainly that the rest is still downloading. */
    private static final long SETTLE_LIMIT_MS = 10L * 60L * 1000L;
    private static Handler handler;
    private static long startedAt;
    /** Kept so a verdict that arrives from the service can still update the notification. */
    private static Context appContext;
    /** The first reason a file did not arrive, so the summary can say what happened. */
    private static String lastReason = "";

    private BulkDownloads() {
    }

    /**
     * Starts the batch: everything in this folder, skipping what is already on the phone.
     *
     * <p>The folder is read off the screen thread, in one question for the whole batch: a folder of
     * dozens of files must never freeze the tap that started it.
     */
    static void start(Activity activity, final List<FilesStore.Item> items, final boolean wifiOnly) {
        if (activity == null || items == null || items.isEmpty()) {
            return;
        }
        reset();
        appContext = activity.getApplicationContext() == null
                ? activity : activity.getApplicationContext();
        total = items.size();
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        final Context app = appContext;
        final List<FilesStore.Item> all = new ArrayList<FilesStore.Item>(items);
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.util.Set<String> have = null;
                try {
                    have = DownloadsFolder.namesIn(app, WebDownload.BATCH_FOLDER);
                } catch (Throwable t) {
                    CrashLog.note("folder names", t);
                }
                List<FilesStore.Item> wanted = new ArrayList<FilesStore.Item>();
                int arrived = 0;
                for (int i = 0; i < all.size(); i++) {
                    FilesStore.Item item = all.get(i);
                    boolean there = have != null
                            ? DownloadsFolder.inSet(have, item.name)
                            : DownloadsFolder.hasNameIn(app, WebDownload.BATCH_FOLDER, item.name);
                    if (there) {
                        // Already in the folder: it counts as arrived, and no second copy is made.
                        arrived++;
                        continue;
                    }
                    wanted.add(item);
                }
                final List<FilesStore.Item> list = wanted;
                final int arrivedCount = arrived;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        begin(app, list, arrivedCount, wifiOnly);
                    }
                });
            }
        }, "dtu-batch-check").start();
    }

    /** The screen-thread half: the list is known, the service starts, the line goes up. */
    private static void begin(Context context, List<FilesStore.Item> wanted, int arrived,
                              boolean wifiOnly) {
        done += arrived;
        for (int i = 0; i < wanted.size(); i++) {
            FilesStore.Item item = wanted.get(i);
            synchronized (streaming) {
                streaming.put(item.id, item);
            }
        }
        if (!wanted.isEmpty() && !DownloadService.startBatch(context, wanted, wifiOnly)) {
            // The service would not start at all: say which files did not go, honestly.
            for (int i = 0; i < wanted.size(); i++) {
                FilesStore.Item item = wanted.get(i);
                synchronized (streaming) {
                    streaming.remove(item.id);
                }
                synchronized (failed) {
                    failed.add(item);
                }
            }
        }
        running = outstanding();
        int failedCount;
        synchronized (failed) {
            failedCount = failed.size();
        }
        if (!running && failedCount == 0) {
            // Everything he asked for was already in the folder: nothing downloaded, nothing to say
            // in the shade. One short line, and the folder is untouched.
            Toast.makeText(context, R.string.files_all_present, Toast.LENGTH_SHORT).show();
            return;
        }
        startedAt = SystemClock.elapsedRealtime();
        publish(context);
    }

    /** A file the batch never tried because it is waiting for Wi-Fi: not a failure. */
    static void noteWaiting(String key) {
        if (key == null || key.length() == 0) {
            return;
        }
        FilesStore.Item item;
        synchronized (streaming) {
            item = streaming.remove(key);
        }
        if (item == null) {
            return;
        }
        synchronized (waiting) {
            waiting.add(item);
        }
        publish(appContext);
    }

    /** The verdict for one file of the batch, called back by the service that streamed it. */
    static void noteKey(String key, boolean success) {
        noteKey(key, success, "");
    }

    /** The same, with the reason the file did not arrive, so the summary can say it. */
    static void noteKey(String key, boolean success, String why) {
        if (key == null || key.length() == 0) {
            return;
        }
        FilesStore.Item item;
        synchronized (streaming) {
            item = streaming.remove(key);
        }
        if (item == null) {
            return;
        }
        if (success) {
            done++;
        } else {
            synchronized (failed) {
                failed.add(item);
            }
            if (why != null && why.length() > 0 && lastReason.length() == 0) {
                lastReason = why;
            }
        }
        publish(appContext);
    }

    /** The failed files again, through the same service, so there is one way a file arrives. */
    static void retry(Context context) {
        if (context == null) {
            return;
        }
        List<FilesStore.Item> again = new ArrayList<FilesStore.Item>();
        synchronized (failed) {
            again.addAll(failed);
            failed.clear();
        }
        synchronized (waiting) {
            // A file that was waiting for Wi-Fi is retried here too: pressing retry means "now".
            again.addAll(waiting);
            waiting.clear();
        }
        if (again.isEmpty()) {
            return;
        }
        for (int i = 0; i < again.size(); i++) {
            synchronized (streaming) {
                streaming.put(again.get(i).id, again.get(i));
            }
        }
        if (!DownloadService.startBatch(context, again, false)) {
            for (int i = 0; i < again.size(); i++) {
                synchronized (streaming) {
                    streaming.remove(again.get(i).id);
                }
                synchronized (failed) {
                    failed.add(again.get(i));
                }
            }
        }
        // The waiting line starts its clock again, so it cannot say "still on its way" from the start.
        startedAt = SystemClock.elapsedRealtime();
        publish(context);
    }

    /** True while this batch is still waiting on a file. */
    static boolean isRunning() {
        return running;
    }

    /**
     * One place decides what the notification says, so the title and the line under it can never
     * disagree: while any file is still on its way the batch is running and offers no retry, and
     * only once every file has reported does it say how it went.
     */
    private static void publish(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        running = outstanding();
        int failedCount;
        synchronized (failed) {
            failedCount = failed.size();
        }
        if (running) {
            DownloadNotifier.showBatch(app, done, total, failedCount, true, false);
            watch(app);
            return;
        }
        stopWatching();
        int waitingCount;
        synchronized (waiting) {
            waitingCount = waiting.size();
        }
        if (waitingCount > 0 && failedCount == 0) {
            // Nothing was tried and nothing failed: the line says it is waiting, not that it failed.
            DownloadNotifier.showBatchWaiting(app, done, total, waitingCount, true);
            return;
        }
        DownloadNotifier.showBatch(app, done, total, failedCount, false,
                failedCount > 0 || waitingCount > 0, lastReason);
    }

    private static boolean outstanding() {
        synchronized (streaming) {
            return !streaming.isEmpty();
        }
    }

    /** A cap, so a file that never reports cannot leave the line saying "downloading" for ever. */
    private static void watch(final Context context) {
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!outstanding()) {
                    return;
                }
                if (SystemClock.elapsedRealtime() - startedAt <= SETTLE_LIMIT_MS) {
                    watch(context);
                    return;
                }
                stopWatching();
                running = false;
                DownloadNotifier.showBatchStalled(context, done, total, failed.size());
            }
        }, WATCH_MS);
    }

    private static void stopWatching() {
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
    }

    private static void reset() {
        stopWatching();
        lastReason = "";
        startedAt = SystemClock.elapsedRealtime();
        synchronized (streaming) {
            streaming.clear();
        }
        synchronized (failed) {
            failed.clear();
        }
        synchronized (waiting) {
            waiting.clear();
        }
        total = 0;
        done = 0;
        running = false;
        DownloadNotifier.cancelBatch();
    }
}
