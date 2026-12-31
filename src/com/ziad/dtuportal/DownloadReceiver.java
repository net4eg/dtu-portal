package com.ziad.dtuportal;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;

/**
 * Android's downloader finished a file the app started.
 *
 * <p>The app keeps its own notification for the whole download (DownloadMonitor), because
 * Android's channel cannot be made to sound or to carry an «افتح الملف» action. This receiver is
 * what makes the last word arrive when the app is not on screen at all: Android's downloader
 * starts the app, the download is looked at once, and the notice is posted with its name, where it
 * went, a sound and a button that opens it.
 */
public class DownloadReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null
                || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
            return;
        }
        try {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
            if (id < 0L) {
                return;
            }
            // The broadcast comes from the downloads provider, so the receiver has to be exported to
            // hear it at all. That also means any app can send it: only an id this app queued counts.
            if (!DownloadMonitor.owns(context, id)) {
                return;
            }
            DownloadManager manager =
                    (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
            announce(context, manager, id);
        } catch (Throwable t) {
            // A receiver that throws closes the app, and this one runs while a batch is downloading.
            CrashLog.note("download broadcast", t);
        }
    }

    /** One look at a finished download, through the same reporter the app uses while it runs. */
    static void announce(Context context, DownloadManager manager, long id) {
        if (context == null || manager == null || id < 0L) {
            return;
        }
        DownloadMonitor.report(context, id);
    }
}
