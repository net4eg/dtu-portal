package com.ziad.dtuportal;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Keeps a download running while he uses the rest of the app, and keeps one notification per
 * download: the file's name, the size and the moving percentage while it arrives, then where it was
 * saved and a way to open it.
 *
 * <p>A foreground service on purpose. A download that only lived in a thread would die the moment
 * Android took the screen back, and a lecture would arrive half written.
 */
public class DownloadService extends Service {

    static final String ACTION_START = "com.ziad.dtuportal.action.DOWNLOAD_START";
    static final String ACTION_BATCH = "com.ziad.dtuportal.action.DOWNLOAD_BATCH";
    private static final String EXTRA_URLS = "batch_urls";
    private static final String EXTRA_NAMES = "batch_names";
    private static final String EXTRA_MIMES = "batch_mimes";
    private static final String EXTRA_KEYS = "batch_keys";

    private static final String EXTRA_URL = "url";
    private static final String EXTRA_USER_AGENT = "user_agent";
    private static final String EXTRA_DISPOSITION = "disposition";
    private static final String EXTRA_MIME = "mime";
    private static final String EXTRA_REFERER = "referer";
    private static final String EXTRA_LINK = "hint_link";
    private static final String EXTRA_CARD = "hint_card";
    private static final String EXTRA_BLOCK = "hint_block";
    private static final String EXTRA_PAGE = "hint_page";
    private static final String EXTRA_FOLDER = "batch_folder";
    /** True when that batch must not spend mobile data. */
    private static final String EXTRA_WIFI_ONLY = "batch_wifi_only";

    private static final AtomicInteger NEXT_ID = new AtomicInteger(7300);


    /**
     * Starts a whole folder as one job: the same streaming routine a single file uses, one file
     * after another, with one notice for the lot. Each file reports its verdict to the batch under
     * its own key, so the batch can count what arrived and what did not.
     */
    static boolean startBatch(Context context, java.util.List<FilesStore.Item> items,
                              boolean wifiOnly) {
        if (context == null || items == null || items.isEmpty()) {
            return false;
        }
        String[] urls = new String[items.size()];
        String[] names = new String[items.size()];
        String[] mimes = new String[items.size()];
        String[] keys = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            FilesStore.Item item = items.get(i);
            urls[i] = FilesStore.downloadUrl(item.id);
            names[i] = item.name;
            mimes[i] = item.mimeType;
            keys[i] = item.id;
        }
        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_BATCH);
        intent.putExtra(EXTRA_URLS, urls);
        intent.putExtra(EXTRA_NAMES, names);
        intent.putExtra(EXTRA_MIMES, mimes);
        intent.putExtra(EXTRA_KEYS, keys);
        intent.putExtra(EXTRA_FOLDER, WebDownload.BATCH_FOLDER);
        intent.putExtra(EXTRA_WIFI_ONLY, wifiOnly);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Every download still running, in the order it started, so one can take over the foreground. */
    private final Map<Integer, Notification> running = new LinkedHashMap<Integer, Notification>();
    private int foregroundId = -1;

    /** Starts one download. The notification appears at once, before a single byte arrives. */
    static boolean start(Context context, String url, String userAgent, String contentDisposition,
                      String mimeType, String referer, DownloadSaver.NameHint hint) {
        return start(context, url, userAgent, contentDisposition, mimeType, referer, hint, null, false);
    }

    /** The same, for a file a course batch asked for: its folder, and its Wi-Fi rule. */
    static boolean start(Context context, String url, String userAgent, String contentDisposition,
                      String mimeType, String referer, DownloadSaver.NameHint hint,
                      String folder, boolean wifiOnly) {
        if (context == null || url == null || url.length() == 0) {
            return false;
        }
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            return false;
        }
        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_URL, url);
        intent.putExtra(EXTRA_USER_AGENT, userAgent);
        intent.putExtra(EXTRA_DISPOSITION, contentDisposition);
        intent.putExtra(EXTRA_MIME, mimeType);
        intent.putExtra(EXTRA_REFERER, referer);
        intent.putExtra(EXTRA_LINK, hint == null ? "" : hint.link);
        intent.putExtra(EXTRA_CARD, hint == null ? "" : hint.card);
        intent.putExtra(EXTRA_BLOCK, hint == null ? "" : hint.block);
        intent.putExtra(EXTRA_PAGE, hint == null ? "" : hint.page);
        intent.putExtra(EXTRA_FOLDER, folder == null ? "" : folder);
        intent.putExtra(EXTRA_WIFI_ONLY, wifiOnly);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            return true;
        } catch (Throwable t) {
            // The system refused the service. Say so instead of leaving a tap with no answer.
            return false;
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        // The app's own language, so a notice it posts while he is elsewhere is not in English.
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_BATCH.equals(intent.getAction())) {
            return runBatch(intent, startId);
        }
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            sayAndStop(startId, R.string.download_could_not_start);
            return START_NOT_STICKY;
        }
        final String url = intent.getStringExtra(EXTRA_URL);
        if (url == null || url.length() == 0) {
            sayAndStop(startId, R.string.download_could_not_start);
            return START_NOT_STICKY;
        }
        final String userAgent = intent.getStringExtra(EXTRA_USER_AGENT);
        final String disposition = intent.getStringExtra(EXTRA_DISPOSITION);
        final String mime = intent.getStringExtra(EXTRA_MIME);
        final String referer = intent.getStringExtra(EXTRA_REFERER);
        final DownloadSaver.NameHint hint = new DownloadSaver.NameHint(
                intent.getStringExtra(EXTRA_LINK), intent.getStringExtra(EXTRA_CARD),
                intent.getStringExtra(EXTRA_BLOCK), intent.getStringExtra(EXTRA_PAGE));

        final String folder = intent.getStringExtra(EXTRA_FOLDER);
        final boolean wifiOnly = intent.getBooleanExtra(EXTRA_WIFI_ONLY, false);
        if (wifiOnly && NetProbe.metered(this)) {
            // He asked for Wi-Fi only: the service does not spend his data behind his back, and
            // it says so instead of returning with no word.
            sayAndStop(startId, R.string.download_wifi_only_waiting);
            return START_NOT_STICKY;
        }
        final int id = NEXT_ID.incrementAndGet();
        String guess = DownloadSaver.resolveName(disposition, mime, url, url, hint);
        if (guess.endsWith(".bin")) {
            guess = guess.substring(0, guess.length() - 4);
        }
        Notification first = DownloadNotifier.progress(this, guess, 0L, -1L,
                getString(R.string.download_saving_to));
        synchronized (running) {
            running.put(id, first);
            if (foregroundId < 0) {
                foregroundId = id;
                try {
                    startForeground(id, first);
                } catch (Throwable t) {
                    // Android refused the foreground slot: the download cannot run safely, so it
                    // stops here and says so instead of streaming invisibly and being killed.
                    running.remove(id);
                    foregroundId = -1;
                    DownloadNotifier.show(this, id,
                            DownloadNotifier.failed(this, guess,
                                    getString(R.string.download_could_not_start)));
                    stopSelf();
                    return START_NOT_STICKY;
                }
            } else {
                DownloadNotifier.show(this, id, first);
            }
        }

        final Context context = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                DownloadSaver.run(context, url, userAgent, disposition, mime, referer, hint,
                        new DownloadSaver.Listener() {
                            @Override
                            public void onProgress(String name, long done, long total, String where) {
                                Notification n = DownloadNotifier.progress(
                                        DownloadService.this, name, done, total, where);
                                synchronized (running) {
                                    if (running.containsKey(id)) {
                                        running.put(id, n);
                                    }
                                }
                                DownloadNotifier.show(DownloadService.this, id, n);
                            }

                            @Override
                            public void onDone(String name, Uri uri, String type, String where) {
                                finish(id, DownloadNotifier.done(
                                        DownloadService.this, name, uri, type, where));
                            }

                            @Override
                            public void onFailed(String name) {
                                finish(id, DownloadNotifier.failed(DownloadService.this, name));
                            }
                        }, folder);
            }
        }, "dtu-download-" + id).start();
        return START_NOT_STICKY;
    }

    /** One file after another, on the same streaming routine a single download uses. */
    private int runBatch(Intent intent, int startId) {
        final String[] urls = intent.getStringArrayExtra(EXTRA_URLS);
        final String[] names = intent.getStringArrayExtra(EXTRA_NAMES);
        final String[] mimes = intent.getStringArrayExtra(EXTRA_MIMES);
        final String[] keys = intent.getStringArrayExtra(EXTRA_KEYS);
        final String folder = intent.getStringExtra(EXTRA_FOLDER);
        final boolean wifiOnly = intent.getBooleanExtra(EXTRA_WIFI_ONLY, false);
        if (urls == null || urls.length == 0) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (wifiOnly && NetProbe.metered(this)) {
            // He asked for Wi-Fi only: nothing was tried and nothing failed. The batch is told the
            // files are waiting, so the summary says «مستنيين واي فاي» instead of «ما نزلوش».
            for (int i = 0; i < urls.length; i++) {
                tellBatchWaiting(keys != null && i < keys.length ? keys[i] : "");
            }
            sayAndStop(startId, R.string.download_wifi_only_waiting);
            return START_NOT_STICKY;
        }
        final int id = NEXT_ID.incrementAndGet();
        final int total = urls.length;
        Notification first = DownloadNotifier.progressBatch(this, "", 0L, total,
                getString(R.string.download_saving_to));
        synchronized (running) {
            running.put(id, first);
            foregroundId = id;
        }
        try {
            startForeground(id, first);
        } catch (Throwable t) {
            for (int i = 0; i < urls.length; i++) {
                tellBatch(keys != null && i < keys.length ? keys[i] : "", false);
            }
            synchronized (running) {
                running.remove(id);
                foregroundId = -1;
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        final Context context = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                for (int i = 0; i < total; i++) {
                    final String name = names != null && i < names.length && names[i] != null
                            ? names[i] : "";
                    Notification progress = DownloadNotifier.progressBatch(DownloadService.this, name,
                            i, total, getString(R.string.download_saving_to));
                    synchronized (running) {
                        running.put(id, progress);
                    }
                    DownloadNotifier.show(DownloadService.this, id, progress);
                    final boolean[] ok = {false};
                    final String[] why = {""};
                    try {
                        DownloadSaver.run(context, urls[i], null, null,
                                mimes != null && i < mimes.length ? mimes[i] : null, null,
                                new DownloadSaver.NameHint(name, name, name),
                                new DownloadSaver.Listener() {
                                    @Override
                                    public void onProgress(String n, long done, long size, String where) {
                                    }

                                    @Override
                                    public void onDone(String n, Uri uri, String type, String where) {
                                        ok[0] = true;
                                    }

                                    @Override
                                    public void onFailed(String n) {
                                        ok[0] = false;
                                    }

                                    @Override
                                    public void onFailed(String n, String reason) {
                                        ok[0] = false;
                                        why[0] = reason == null ? "" : reason;
                                    }
                                }, folder);
                    } catch (Throwable t) {
                        ok[0] = false;
                        why[0] = "exception";
                    }
                    String fileKey = keys != null && i < keys.length ? keys[i] : "";
                    try {
                        if (ok[0]) {
                            tellBatch(fileKey, true);
                        } else {
                            tellBatchFailed(fileKey, why[0]);
                        }
                    } catch (Throwable ignored) {
                        // A verdict that cannot be delivered must not take the whole app with it.
                    }
                }
                } catch (Throwable t) {
                    CrashLog.note("batch thread", t);
                }
                quietFinish(id);
            }
        }, "dtu-batch").start();
        return START_NOT_STICKY;
    }

    /** The same, for a file that was not tried at all because the batch waits for Wi-Fi. */
    private void tellBatchWaiting(String key) {
        if (key == null || key.length() == 0) {
            return;
        }
        try {
            BulkDownloads.noteWaiting(key);
        } catch (Throwable t) {
            CrashLog.note("batch waiting", t);
        }
    }

    /** The same, for a file that did not arrive, with the reason the server gave. */
    private void tellBatchFailed(String key, String why) {
        if (key == null || key.length() == 0) {
            return;
        }
        try {
            BulkDownloads.noteKey(key, false, why);
        } catch (Throwable ignored) {
        }
    }

    /** The file's verdict, back to the batch that asked for it. */
    private void tellBatch(String key, boolean success) {
        if (key == null || key.length() == 0) {
            return;
        }
        try {
            BulkDownloads.noteKey(key, success);
        } catch (Throwable ignored) {
        }
    }

    /** The same as finish(), without posting a notice of its own: the batch carries the word. */
    private void quietFinish(int id) {
        synchronized (running) {
            running.remove(id);
            if (running.isEmpty()) {
                foregroundId = -1;
                // The batch's own line is the last word: the progress entry must not stay behind
                // it in the shade, so this one is removed rather than left detached.
                if (Build.VERSION.SDK_INT >= 24) {
                    stopForeground(Service.STOP_FOREGROUND_REMOVE);
                } else {
                    stopForeground(true);
                }
                DownloadNotifier.cancel(this, id);
                stopSelf();
                return;
            }
            if (foregroundId == id) {
                Integer next = running.keySet().iterator().next();
                foregroundId = next;
                try {
                    startForeground(next, running.get(next));
                } catch (Throwable ignored) {
                    foregroundId = -1;
                }
            }
        }
    }

    /** Leaves the finished notification in the shade and lets go of the service when nothing runs. */
    private void finish(int id, Notification notification) {
        DownloadNotifier.show(this, id, notification);
        synchronized (running) {
            running.remove(id);
            if (running.isEmpty()) {
                foregroundId = -1;
                if (Build.VERSION.SDK_INT >= 24) {
                    stopForeground(Service.STOP_FOREGROUND_DETACH);
                } else {
                    stopForeground(false);
                }
                stopSelf();
                return;
            }
            if (foregroundId == id) {
                Integer next = running.keySet().iterator().next();
                foregroundId = next;
                try {
                    startForeground(next, running.get(next));
                } catch (Throwable ignored) {
                    foregroundId = -1;
                }
            }
        }
    }

    /**
     * Android started this service in the foreground, so it must be told before the service goes
     * away, on every path. The notice stays in the shade: the download did not happen, and he is
     * told why rather than left with a tap and nothing.
     */
    private void sayAndStop(int startId, int messageRes) {
        Notification notice = DownloadNotifier.failed(this, getString(R.string.app_name),
                getString(messageRes));
        try {
            startForeground(startId, notice);
        } catch (Throwable ignored) {
        }
        try {
            stopForeground(false);
        } catch (Throwable ignored) {
        }
        stopSelf(startId);
    }

    private void stopIfIdle(int startId) {
        synchronized (running) {
            if (running.isEmpty()) {
                stopSelf(startId);
            }
        }
    }
}
