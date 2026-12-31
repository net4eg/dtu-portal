package com.ziad.dtuportal;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;

/**
 * Which downloads the app started and has not finished, so a second tap on a file cannot queue a
 * second job for it.
 *
 * <p>This is not how the app decides a file is already here: that question is answered by the file
 * itself, in {@link DownloadsFolder}. The id kept here only answers "is a job still running".
 */
final class DownloadsIndex {

    private static final String PREFS = "dtu_downloaded_files";
    /** Beyond this many remembered files the oldest entry goes; the files themselves stay. */
    private static final int KEEP = 60;

    private DownloadsIndex() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String key(FilesStore.Item item) {
        return "d_" + item.id + "_" + item.modified;
    }

    /** Guards the claim below, so two taps cannot both think they are the only one. */
    private static final Object LOCK = new Object();

    /**
     * Records this download as the file's own, unless another one for the same file is already on
     * its way. Called at the moment the downloader accepts the job, which is the only place a race
     * between two taps can still be caught. False means this job is a duplicate and must be dropped.
     */
    static boolean claim(Context context, FilesStore.Item item, long id) {
        if (context == null || item == null || id < 0L) {
            return false;
        }
        synchronized (LOCK) {
            long existing = idOf(context, item);
            if (existing >= 0L && existing != id) {
                int status = statusOf(context, existing);
                if (status == DownloadManager.STATUS_RUNNING
                        || status == DownloadManager.STATUS_PENDING
                        || status == DownloadManager.STATUS_PAUSED) {
                    return false;
                }
            }
            remember(context, item, id);
            return true;
        }
    }

    /** Remembers a download this app queued for a file in the folder. */
    static void remember(Context context, FilesStore.Item item, long id) {
        if (context == null || item == null || id < 0L) {
            return;
        }
        try {
            SharedPreferences prefs = prefs(context);
            SharedPreferences.Editor editor = prefs.edit();
            if (prefs.getAll().size() >= KEEP) {
                // The ids are only a shortcut to a file; dropping one costs a second download.
                for (String old : prefs.getAll().keySet()) {
                    editor.remove(old);
                    break;
                }
            }
            editor.putLong(key(item), id);
            editor.apply();
        } catch (Throwable ignored) {
        }
    }

    /** The downloader's id for exactly this version of the file, or -1. */
    private static long idOf(Context context, FilesStore.Item item) {
        try {
            return prefs(context).getLong(key(item), -1L);
        } catch (Throwable t) {
            return -1L;
        }
    }

    private static int statusOf(Context context, long id) {
        DownloadManager manager =
                (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            return -1;
        }
        Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id));
        if (cursor == null) {
            return -1;
        }
        try {
            if (!cursor.moveToFirst()) {
                return -1;
            }
            int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            return column < 0 ? -1 : cursor.getInt(column);
        } finally {
            cursor.close();
        }
    }

    /** True while this file's download is still on its way: never start a second one. */
    static boolean onItsWay(Context context, FilesStore.Item item) {
        if (context == null || item == null) {
            return false;
        }
        try {
            long id = idOf(context, item);
            if (id < 0L) {
                return false;
            }
            int status = statusOf(context, id);
            return status == DownloadManager.STATUS_RUNNING
                    || status == DownloadManager.STATUS_PENDING
                    || status == DownloadManager.STATUS_PAUSED;
        } catch (Throwable t) {
            return false;
        }
    }
}
