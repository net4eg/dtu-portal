package com.ziad.dtuportal;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;

/**
 * Asks the phone whether a file is already in the app's download folder, and hands back the copy
 * that is there.
 *
 * <p>The file on disk is the answer, not a note the app kept: a copy he deleted is gone, and a copy
 * an older build left behind is found even when its name picked up a " (1)" on the way. Nothing is
 * ever deleted here and nothing is downloaded again when a copy already exists.
 */
final class DownloadsFolder {

    private DownloadsFolder() {
    }

    /** The copy of this file that is already in the phone's Downloads, or null when there is none. */
    static Uri existing(Context context, FilesStore.Item item) {
        return item == null ? null : find(context, WebDownload.BATCH_FOLDER, item.name);
    }

    /** True when the copy is already there, so nothing needs downloading. */
    static boolean has(Context context, FilesStore.Item item) {
        return existing(context, item) != null;
    }

    /** The same question for a batch, which knows the file's name but not the row it came from. */
    static boolean hasName(Context context, String name) {
        return find(context, WebDownload.BATCH_FOLDER, name) != null;
    }

    /**
     * The same question for a course batch, whose files live in their own subject folder inside
     * Downloads rather than in the app's shared one.
     */
    static boolean hasNameIn(Context context, String folder, String name) {
        return find(context, folder, name) != null;
    }

    private static Uri find(Context context, String folder, String wanted) {
        if (context == null || wanted == null || wanted.length() == 0) {
            return null;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return fromPhone(context, folder, wanted);
            }
            return fromAppFolder(context, folder, wanted);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The Downloads collection, filtered to the app's own folder. Android 10 and later: the app
     * cannot list that folder as a directory, but it can read the rows for the files it put there.
     */
    private static Uri fromPhone(Context context, String folder, String wanted) {
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String path = Environment.DIRECTORY_DOWNLOADS + "/" + folder + "/";
        String[] projection = new String[]{
                MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME};
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(collection, projection,
                    MediaStore.Downloads.RELATIVE_PATH + "=?", new String[]{path}, null);
            Uri found = pick(cursor, collection, wanted);
            if (found != null) {
                return found;
            }
        } catch (Throwable ignored) {
        } finally {
            close(cursor);
        }
        // A phone that will not answer for that folder: ask for the name alone, which is still
        // better than downloading a file that is already sitting there.
        try {
            cursor = context.getContentResolver().query(collection, projection,
                    MediaStore.Downloads.DISPLAY_NAME + " IS NOT NULL", null, null);
            return pick(cursor, collection, wanted);
        } catch (Throwable ignored) {
            return null;
        } finally {
            close(cursor);
        }
    }

    private static Uri pick(Cursor cursor, Uri collection, String wanted) {
        if (cursor == null) {
            return null;
        }
        int idColumn = cursor.getColumnIndex(MediaStore.Downloads._ID);
        int nameColumn = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME);
        while (cursor.moveToNext()) {
            String name = nameColumn < 0 ? null : cursor.getString(nameColumn);
            if (!sameFile(name, wanted)) {
                continue;
            }
            long id = idColumn < 0 ? -1L : cursor.getLong(idColumn);
            if (id >= 0L) {
                return ContentUris.withAppendedId(collection, id);
            }
        }
        return null;
    }

    /**
     * Older phones keep the app's downloads in its own folder, which it can simply list. The files
     * are written into the folder's own subdirectory, so that one is listed first: on Android 9 and
     * below the root alone would never see them and every tap would download the file again.
     */
    private static Uri fromAppFolder(Context context, String folder, String wanted) {
        File root = DownloadFileProvider.folder(context);
        File inner = folder == null || folder.length() == 0 ? null : new File(root, folder);
        if (inner != null) {
            Uri found = listFor(context, inner, wanted);
            if (found != null) {
                return found;
            }
        }
        return listFor(context, root, wanted);
    }

    private static Uri listFor(Context context, File dir, String wanted) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) {
            return null;
        }
        for (File file : files) {
            if (file.isFile() && sameFile(file.getName(), wanted)) {
                return DownloadFileProvider.uriFor(context, file);
            }
        }
        return null;
    }

    /**
     * Every name already in one folder, in one question. A whole batch costs the phone one query
     * instead of one per file; null means the phone would not answer, and the caller asks one by one.
     */
    static java.util.Set<String> namesIn(Context context, String folder) {
        if (context == null) {
            return null;
        }
        java.util.Set<String> names = new java.util.HashSet<String>();
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor cursor = null;
            try {
                String path = Environment.DIRECTORY_DOWNLOADS + "/" + folder + "/";
                cursor = context.getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Downloads.DISPLAY_NAME},
                        MediaStore.Downloads.RELATIVE_PATH + "=?", new String[]{path}, null);
                if (cursor == null) {
                    return null;
                }
                int column = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME);
                while (cursor.moveToNext()) {
                    String name = column < 0 ? null : cursor.getString(column);
                    if (name != null && name.length() > 0) {
                        names.add(name);
                    }
                }
            } catch (Throwable t) {
                return null;
            } finally {
                close(cursor);
            }
            return names;
        }
        File root = DownloadFileProvider.folder(context);
        File inner = folder == null || folder.length() == 0 ? null : new File(root, folder);
        collect(inner, names);
        collect(root, names);
        return names;
    }

    private static void collect(File dir, java.util.Set<String> names) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile()) {
                names.add(file.getName());
            }
        }
    }

    /** True when one of these names is the same file, with the same tolerance as {@link #sameFile}. */
    static boolean inSet(java.util.Set<String> names, String wanted) {
        if (names == null || wanted == null) {
            return false;
        }
        for (String name : names) {
            if (sameFile(name, wanted)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The same file by name, tolerating the " (1)", " (2)" copies older builds left behind: the
     * suffix is taken out of both sides before they are compared, and an extension the row's title
     * does not carry is not held against the copy on disk.
     */
    private static boolean sameFile(String candidate, String wanted) {
        if (candidate == null || wanted == null) {
            return false;
        }
        String a = squash(candidate);
        String b = squash(wanted);
        if (a.length() == 0 || b.length() == 0) {
            return false;
        }
        if (a.equalsIgnoreCase(b)) {
            return true;
        }
        // The whole name counts: a lecture that exists as .pdf and as .docx is two different files.
        // The one case allowed to differ is a copy that carries the extension the row's title does
        // not, because the name came from the file's type rather than from the page.
        boolean aTyped = hasExtension(a);
        boolean bTyped = hasExtension(b);
        if (aTyped && bTyped) {
            return false;
        }
        return (aTyped ? base(a) : a).equalsIgnoreCase(bTyped ? base(b) : b);
    }

    private static boolean hasExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && name.length() - dot <= 6;
    }

    private static String squash(String name) {
        return name.replaceAll(" ?\\(\\d+\\)", "").replaceAll("\\s+", " ").trim();
    }

    private static String base(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && name.length() - dot <= 6) {
            return name.substring(0, dot).trim();
        }
        return name;
    }

    private static void close(Cursor cursor) {
        if (cursor != null) {
            try {
                cursor.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
