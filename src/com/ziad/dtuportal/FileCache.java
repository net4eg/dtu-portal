package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * One copy of a file from the folder, kept on the phone.
 *
 * The point is that a file is fetched once: the second tap on the same row opens the copy that
 * is already here, and nothing is downloaded again until he changes the file in Drive. The copy
 * is named after the file's own id and the version Drive reports, so a re-upload with a new date
 * is a different name and the old copy is simply replaced on the next open.
 *
 * Files live in the app's own folder, the same one downloads already use, so the same provider
 * can hand them to whatever app shows PDFs and images.
 */
final class FileCache {

    private static final String PREFS = "dtu_file_cache";
    /** Old copies are dropped beyond this many files, or beyond this much space. */
    private static final int KEEP = 12;
    private static final long MAX_BYTES = 40L * 1024L * 1024L;

    private FileCache() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * The cache has a folder of its own, inside the app's private files. It never shares a folder
     * with the downloads, so dropping an old copy here can never delete a file he kept.
     */
    static File folder(Context context) {
        return CacheFileProvider.folder(context);
    }

    static android.net.Uri uriFor(Context context, File file) {
        return CacheFileProvider.uriFor(context, file);
    }

    /** How much space the copies take, for the line in Settings. */
    static long bytes(Context context) {
        long total = 0L;
        File[] files = folder(context).listFiles();
        if (files != null) {
            for (File file : files) {
                total += file.length();
            }
        }
        return total;
    }

    /** Throws every copy away. The next tap on a file simply fetches it again. */
    static void clear(Context context) {
        File[] files = folder(context).listFiles();
        if (files != null) {
            for (File file : files) {
                file.delete();
            }
        }
        prefs(context).edit().clear().apply();
    }

    private static String key(FilesStore.Item item) {
        return "f_" + item.id + "_" + item.modified;
    }

    /** The copy on this phone for exactly this version of the file, or null when there is none. */
    static File local(Context context, FilesStore.Item item) {
        if (item == null) {
            return null;
        }
        String name = prefs(context).getString(key(item), null);
        if (name == null) {
            return null;
        }
        File file = new File(folder(context), name);
        return file.exists() && file.length() > 0 ? file : null;
    }

    /**
     * The copy on this phone, downloaded first if it is not here yet. Blocking: call it off the
     * main thread. Throws when the bytes cannot be fetched, so the caller can fall back to the
     * browser instead of pretending it has a file.
     */
    static File ensure(Context context, FilesStore.Item item) throws IOException {
        File have = local(context, item);
        if (have != null) {
            return have;
        }
        File dir = folder(context);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("no cache folder");
        }
        String name = key(item) + "." + extension(item.name, item.mimeType);
        File target = new File(dir, name);
        File temp = new File(dir, name + ".part");
        HttpURLConnection connection = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            URL url = new URL(FilesStore.downloadUrl(item.id));
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            // The same two headers every Drive call carries, and only to the Drive host.
            if (FilesStore.isDriveApiUrl(url.toString())) {
                FilesStore.applyKeyHeaders(connection);
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status);
            }
            in = connection.getInputStream();
            out = new FileOutputStream(temp);
            byte[] buffer = new byte[16384];
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
            out.flush();
            out.close();
            out = null;
            if (!temp.renameTo(target)) {
                throw new IOException("could not keep the file");
            }
            prefs(context).edit().putString(key(item), name).apply();
            prune(context);
            return target;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
            if (connection != null) {
                connection.disconnect();
            }
            if (temp.exists() && !target.exists()) {
                temp.delete();
            }
        }
    }

    /** Keeps the newest copies and drops the rest; a stale copy is only a download away. */
    private static void prune(Context context) {
        File dir = folder(context);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return;
        }
        java.util.Arrays.sort(files, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.lastModified() < b.lastModified() ? 1
                        : (a.lastModified() == b.lastModified() ? 0 : -1);
            }
        });
        long total = 0L;
        for (int i = 0; i < files.length; i++) {
            total += files[i].length();
            // Newest first: keep the count and the size, drop everything after that.
            if (i >= KEEP || total > MAX_BYTES) {
                files[i].delete();
            }
        }
    }

    /** The extension the phone needs to know what app opens the file. */
    static String extension(String name, String mimeType) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1).toLowerCase(Locale.US);
                if (ext.matches("[a-z0-9]{1,5}")) {
                    return ext;
                }
            }
        }
        if (mimeType != null) {
            if ("application/pdf".equals(mimeType)) {
                return "pdf";
            }
            if (mimeType.startsWith("image/")) {
                return mimeType.substring("image/".length()).replace("jpeg", "jpg");
            }
        }
        return "bin";
    }
}
