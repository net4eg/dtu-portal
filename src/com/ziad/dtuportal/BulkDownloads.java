package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * «نزّل كل الملفات»: every file in the folder he is looking at, queued at once.
 *
 * <p>The phone's own downloader takes them, so the batch keeps going when he leaves the screen or
 * closes the app. One notification carries the whole batch - «نزّل ٣ من ٨» - instead of eight
 * separate ones, and at the end it says plainly how many landed and how many did not, with a retry
 * for the ones that failed. The retry lives only while the app is alive; after a restart the
 * summary still tells the truth, and the file can be tapped on its own.
 */
final class BulkDownloads {

    private static final Map<Long, FilesStore.Item> queued = new LinkedHashMap<Long, FilesStore.Item>();
    private static final List<FilesStore.Item> failed = new ArrayList<FilesStore.Item>();
    private static int total;
    private static int done;
    private static boolean running;

    private BulkDownloads() {
    }

    /** True while this download belongs to a batch, so the batch counts it instead of a notice. */
    static boolean owns(long id) {
        synchronized (queued) {
            return queued.containsKey(id);
        }
    }

    /** Queues every file in the folder, on Wi-Fi only when he asked for that. */
    static void start(Activity activity, List<FilesStore.Item> items, boolean wifiOnly) {
        if (activity == null || items == null || items.isEmpty()) {
            return;
        }
        reset();
        total = items.size();
        for (int i = 0; i < items.size(); i++) {
            FilesStore.Item item = items.get(i);
            long id = WebDownload.enqueueBatch(activity, FilesStore.downloadUrl(item.id),
                    item.mimeType, item.name, wifiOnly);
            if (id >= 0L) {
                synchronized (queued) {
                    queued.put(id, item);
                }
            } else {
                failed.add(item);
            }
        }
        running = !queued.isEmpty();
        DownloadNotifier.showBatch(activity, done, total, failed.size(), running, canRetry());
        if (!running) {
            // Nothing could even be queued: the summary already says so.
            queued.clear();
        }
    }

    /** One batch member finished. success=false keeps it for a retry. */
    static void note(Context context, long id, boolean success) {
        FilesStore.Item item;
        synchronized (queued) {
            item = queued.remove(id);
        }
        if (item == null) {
            return;
        }
        if (success) {
            done++;
        } else {
            failed.add(item);
        }
        running = !queued.isEmpty();
        DownloadNotifier.showBatch(context, done, total, failed.size(), running, canRetry());
    }

    /** Queues the files that failed, once more. */
    static void retry(Context context) {
        if (context == null || failed.isEmpty()) {
            return;
        }
        List<FilesStore.Item> again = new ArrayList<FilesStore.Item>(failed);
        failed.clear();
        for (int i = 0; i < again.size(); i++) {
            FilesStore.Item item = again.get(i);
            long id = WebDownload.enqueueBatch(context, FilesStore.downloadUrl(item.id),
                    item.mimeType, item.name, false);
            if (id >= 0L) {
                synchronized (queued) {
                    queued.put(id, item);
                }
            } else {
                failed.add(item);
            }
        }
        running = !queued.isEmpty();
        DownloadNotifier.showBatch(context, done, total, failed.size(), running, canRetry());
    }

    private static boolean canRetry() {
        return !running && !failed.isEmpty();
    }

    private static void reset() {
        synchronized (queued) {
            queued.clear();
        }
        failed.clear();
        total = 0;
        done = 0;
        running = false;
        DownloadNotifier.cancelBatch();
    }
}
