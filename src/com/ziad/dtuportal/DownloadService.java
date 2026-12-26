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

    private static final String EXTRA_URL = "url";
    private static final String EXTRA_USER_AGENT = "user_agent";
    private static final String EXTRA_DISPOSITION = "disposition";
    private static final String EXTRA_MIME = "mime";
    private static final String EXTRA_REFERER = "referer";
    private static final String EXTRA_LINK = "hint_link";
    private static final String EXTRA_CARD = "hint_card";
    private static final String EXTRA_BLOCK = "hint_block";
    private static final String EXTRA_PAGE = "hint_page";
    /** The subject folder a course batch asked for, under Downloads. */
    private static final String EXTRA_FOLDER = "batch_folder";
    /** True when that batch must not spend mobile data. */
    private static final String EXTRA_WIFI_ONLY = "batch_wifi_only";

    private static final AtomicInteger NEXT_ID = new AtomicInteger(7300);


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
