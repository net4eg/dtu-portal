package com.ziad.dtuportal;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

/**
 * Hands a file the site offers to Android's DownloadManager.
 *
 * <p>The app used to stream the file itself, so a connection that dropped halfway ended the
 * download with nothing to show for it. DownloadManager is the phone's own downloader: it keeps
 * running after he leaves the screen, retries on its own when the network fails, and continues
 * from the byte it reached when the server allows it. The request carries the session cookie so a
 * file behind the portal login still downloads, the file keeps the name the platform shows for it,
 * and the finished file lands in the phone's Downloads folder with a notification that opens it.
 */
final class WebDownload {

    /** Why nothing was started, when nothing was. */
    interface Listener {
        /** Nothing could be started at all: no network, no downloader, a refused request. */
        void onFailed();

        /**
         * The server answered with a page instead of the file. hadSession says whether a session
         * cookie was sent: false means this phone never signed in, true means the session ended.
         */
        void onSessionNeeded(boolean hadSession);
    }

    /** Told the downloader's id the moment a download is queued, on the worker thread. */
    interface Starter {
        void queued(long id, String name, String type);
    }

    private WebDownload() {
    }

    /**
     * Starts one download. The server is asked what it is about to send before the system
     * downloader is given the URL: that one look is what tells a real file apart from a sign-in
     * page, and what gives the file its real name and type. Nothing is queued when the answer is a
     * page, so a download that cannot succeed never shows a progress notification.
     */
    static void start(final Context context, final String url, final String userAgent,
                      final String contentDisposition, final String mimeType, final String referer,
                      final DownloadSaver.NameHint hint, final Listener listener) {
        // Every download the app makes lands in the same folder, not in the Downloads root.
        start(context, url, userAgent, contentDisposition, mimeType, referer, hint, listener,
                BATCH_FOLDER, false);
    }

    /** The same, for a file a course batch asked for: its folder, and its Wi-Fi rule. */
    static void start(final Context context, final String url, final String userAgent,
                      final String contentDisposition, final String mimeType, final String referer,
                      final DownloadSaver.NameHint hint, final Listener listener,
                      final String folder, final boolean wifiOnly) {
        start(context, url, userAgent, contentDisposition, mimeType, referer, hint, listener,
                folder, wifiOnly, null);
    }

    /**
     * The same, and told the id the downloader gave the file, so a caller can follow that one
     * download to the end instead of guessing where the file went.
     */
    static void start(final Context context, final String url, final String userAgent,
                      final String contentDisposition, final String mimeType, final String referer,
                      final DownloadSaver.NameHint hint, final Listener listener,
                      final String folder, final boolean wifiOnly, final Starter starter) {
        if (context == null || url == null
                || !(url.startsWith("http://") || url.startsWith("https://"))) {
            fail(listener);
            return;
        }
        final Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        final String guess = DownloadSaver.resolveName(contentDisposition, mimeType, url, url, hint);
        new Thread(new Runnable() {
            @Override
            public void run() {
                DownloadSaver.Probe probe =
                        DownloadSaver.probe(url, userAgent, contentDisposition, mimeType, referer,
                                hint);
                if (probe != null && probe.reason != DownloadSaver.Probe.OK) {
                    if (probe.reason == DownloadSaver.Probe.NO_SESSION
                            || probe.reason == DownloadSaver.Probe.SESSION_ENDED) {
                        refuse(listener, probe.reason == DownloadSaver.Probe.SESSION_ENDED);
                    } else {
                        fail(listener);
                    }
                    return;
                }
                // A server that could not be reached is not a refusal: the downloader retries on
                // its own, so the file is still worth queueing.
                String name = probe != null ? probe.name : guess;
                String type = probe != null ? probe.mime : mimeType;
                long id = enqueue(app, url, userAgent, referer, name, type, wifiOnly, folder);
                if (id < 0L) {
                    fail(listener);
                    return;
                }
                // The fallback only makes sense when the server was reachable a moment ago: with
                // no network at all, waiting for the downloader to start is the right answer.
                Runnable fallback = probe == null ? null : new Runnable() {
                    @Override
                    public void run() {
                        // Android's downloader never started: stream the file the app's own way
                        // rather than leave him with a tap and no file.
                        boolean started = DownloadService.start(app, url, userAgent,
                                contentDisposition, mimeType, referer, hint, folder, wifiOnly);
                        if (!started) {
                            // The app's own downloader refused to start: say it, do not go quiet.
                            say(app, app.getString(R.string.download_could_not_start));
                            fail(listener);
                        }
                    }
                };
                CourseFiles.downloadStarted(id);
                if (starter != null) {
                    try {
                        starter.queued(id, name, type);
                    } catch (Throwable ignored) {
                        // Following one download is a convenience; it must never lose the file.
                    }
                }
                DownloadMonitor.watch(app, id, name, fallback);
                // With notifications off, Android's progress entry and the app's own notice are
                // both invisible, so say plainly that the file is going to Downloads unseen.
                boolean seen = Permissions.notificationsAllowed(app);
                say(app, context.getString(
                        seen ? R.string.download_started : R.string.download_started_silent, name));
                if (failedAtOnce(app, id)) {
                    // The downloader took the request and refused it: say so here and now, because
                    // the notification that would have said it may be the one that is switched off.
                    fail(listener);
                }
            }
        }, "dtu-download").start();
    }

    private static long enqueue(Context context, String url, String userAgent, String referer,
                                String name, String mimeType) {
        return enqueue(context, url, userAgent, referer, name, mimeType, false, null);
    }

    /**
     * Builds the request and gives it to the system downloader. False means nothing started.
     * The folder and the Wi-Fi rule are passed in, so only the batch that asked for them gets
     * them: an ordinary download or a Files-screen file is unaffected while a batch runs.
     */
    private static long enqueue(Context context, String url, String userAgent, String referer,
                                String name, String mimeType, boolean wifiOnly, String folder) {
        try {
            DownloadManager manager =
                    (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) {
                return -1L;
            }
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));

            // The portal serves the file to the session that asked for it, so the request carries
            // the same cookie the page had. The page's own cookie is only lent to a university
            // host; a download link that points anywhere else gets no session at all.
            String cookie = CookieManager.getInstance().getCookie(url);
            if ((cookie == null || cookie.length() == 0) && DownloadSaver.isUniversityUrl(url)) {
                cookie = CookieManager.getInstance().getCookie(referer);
            }
            if (cookie != null && cookie.length() > 0) {
                request.addRequestHeader("Cookie", cookie);
            }
            // A site may answer a downloader differently from a browser, so it sees the browser
            // the page was loaded with.
            if (userAgent != null && userAgent.length() > 0) {
                request.addRequestHeader("User-Agent", userAgent);
            }
            if (referer != null && referer.length() > 0) {
                request.addRequestHeader("Referer", referer);
            }
            // The Files screen downloads through the Drive API, which asks for the app's identity.
            if (FilesStore.isDriveApiUrl(url)) {
                request.addRequestHeader("X-Android-Package", FilesConfig.ANDROID_PACKAGE);
                request.addRequestHeader("X-Android-Cert", FilesConfig.CERT_SHA1);
            }

            String type = usableType(mimeType, name);
            if (type.length() > 0) {
                request.setMimeType(type);
            }
            request.setTitle(name);
            request.setDescription(context.getString(R.string.download_saving_to));
            // The app keeps its own notification for the whole download (DownloadMonitor), because
            // Android's channel cannot be made to sound or to carry an «افتح الملف» action. The
            // system's entry shows the same progress while it runs and is gone once it is done.
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            if (wifiOnly) {
                // The phone's own downloader waits for Wi-Fi by itself, even with the app closed.
                request.setAllowedOverMetered(false);
                request.setAllowedOverRoaming(false);
            }

            if (Build.VERSION.SDK_INT >= 29) {
                // The phone's own Downloads folder, which needs no permission from Android 10 on.
                // A second copy of the same lecture gets " (1)" instead of failing.
                String unique = DownloadSaver.uniqueMediaName(context.getContentResolver(), name);
                // A course batch keeps its files together in one folder named after the subject.
                if (folder != null && folder.length() > 0) {
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                            folder + "/" + unique);
                } else {
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, unique);
                }
            } else {
                // Older phones want a storage permission for the public folder; the app's own
                // Download folder needs none, and the finished notification still opens the file.
                request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS,
                        name);
            }
            long id = manager.enqueue(request);
            return id < 0L ? -1L : id;
        } catch (Throwable t) {
            return -1L;
        }
    }

    /**
     * One file of a batch: queued with the phone's downloader, counted by the batch instead of
     * getting a notification of its own. No takeover fallback here - a file waiting its turn
     * behind others, or waiting for Wi-Fi, is not a downloader that failed to start.
     */
    /** Every file «نزّل كل الملفات» fetches lands together in this folder inside Downloads. */
    static final String BATCH_FOLDER = "Student Portal Files";

    private static boolean failedAtOnce(Context context, long id) {
        try {
            Thread.sleep(1200L);
            DownloadManager manager =
                    (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) {
                return false;
            }
            Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null) {
                return false;
            }
            try {
                if (!cursor.moveToFirst()) {
                    return false;
                }
                int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                return column >= 0 && cursor.getInt(column) == DownloadManager.STATUS_FAILED;
            } finally {
                cursor.close();
            }
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The type the notification uses to open the file. The portal labels many of its files
     * application/octet-stream, which no app answers, so a name with a real extension decides.
     */
    private static String usableType(String mimeType, String name) {
        String type = mimeType == null ? "" : mimeType.trim().toLowerCase(java.util.Locale.US);
        if (type.length() > 0 && !type.equals("application/octet-stream")
                && !type.equals("binary/octet-stream")) {
            return type;
        }
        int dot = name == null ? -1 : name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    name.substring(dot + 1).toLowerCase(java.util.Locale.US));
            if (guessed != null && guessed.length() > 0) {
                return guessed;
            }
        }
        return "";
    }

    private static void refuse(final Listener listener, final boolean hadSession) {
        if (listener == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                listener.onSessionNeeded(hadSession);
            }
        });
    }

    private static void fail(final Listener listener) {
        if (listener == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                listener.onFailed();
            }
        });
    }

    private static void say(final Context context, final String message) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
