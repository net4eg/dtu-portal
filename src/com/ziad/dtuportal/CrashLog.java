package com.ziad.dtuportal;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Keeps the last unexpected close where it can be read.
 *
 * <p>Crashlytics only reports for a build with a Firebase config, and the test package has none, so
 * a crash on a test build otherwise leaves nothing behind. This writes the stack trace to a small
 * file in the app's own folder and to logcat, and then lets Android handle the crash as it always
 * did: the app must behave exactly the same, only louder.
 */
final class CrashLog {

    static final String FILE_NAME = "last-crash.txt";

    private CrashLog() {
    }

    static void install(final Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                try {
                    write(app, thread, error);
                    publish(app);
                } catch (Throwable ignored) {
                    // Recording a crash must never replace it with another one.
                }
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                }
            }
        });
    }

    /**
     * A line for logcat while a test copy is being looked at. The release build writes nothing:
     * these lines exist to explain a crash he can reproduce, not to run on his phone.
     */
    static void note(String what, Throwable error) {
        if (!BuildConfig.TEST_BUILD) {
            return;
        }
        try {
            android.util.Log.e("DtuCrash", what + ": " + error);
        } catch (Throwable ignored) {
        }
    }

    /** The file the last crash was written to, or null when there is nowhere to put it. */
    private static File fileFor(Context context) {
        if (context == null) {
            return null;
        }
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        return dir == null ? null : new File(dir, FILE_NAME);
    }

    /** True when a crash is waiting to be handed over. */
    static boolean hasLast(Context context) {
        try {
            File file = fileFor(context);
            return file != null && file.exists() && file.length() > 0L;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The recorded crash, or an empty string when there is none. */
    static String lastText(Context context) {
        try {
            File file = fileFor(context);
            if (file == null || !file.exists() || file.length() == 0L) {
                return "";
            }
            java.io.FileInputStream in = new java.io.FileInputStream(file);
            try {
                byte[] all = new byte[(int) Math.min(file.length(), 20000L)];
                int read = 0;
                while (read < all.length) {
                    int step = in.read(all, read, all.length - read);
                    if (step <= 0) {
                        break;
                    }
                    read += step;
                }
                return new String(all, 0, read, "UTF-8");
            } finally {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Puts a copy of the trace where a normal file manager can see it: the same folder the app
     * already saves the course files into, under Downloads. No computer and no cable needed.
     */
    static void publish(Context context) {
        if (context == null) {
            return;
        }
        try {
            String text = lastText(context);
            if (text.length() == 0) {
                return;
            }
            byte[] bytes = text.getBytes("UTF-8");
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, FILE_NAME);
                values.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                values.put(android.provider.MediaStore.Downloads.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/"
                                + WebDownload.BATCH_FOLDER);
                android.net.Uri item = context.getContentResolver().insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (item == null) {
                    return;
                }
                java.io.OutputStream out = context.getContentResolver().openOutputStream(item);
                if (out == null) {
                    return;
                }
                try {
                    out.write(bytes);
                    out.flush();
                } finally {
                    try {
                        out.close();
                    } catch (Throwable ignored) {
                    }
                }
                return;
            }
            File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), WebDownload.BATCH_FOLDER);
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            FileOutputStream out = new FileOutputStream(new File(dir, FILE_NAME));
            try {
                out.write(bytes);
                out.flush();
            } finally {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
            // A copy he cannot find must never be the reason the trace is lost: the first one stays.
        }
    }

    private static void write(Context context, Thread thread, Throwable error) {
        StringBuilder text = new StringBuilder();
        text.append("thread: ").append(thread == null ? "?" : thread.getName()).append('\n');
        text.append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
                .append(" / Android ").append(android.os.Build.VERSION.RELEASE).append('\n');
        java.io.StringWriter buffer = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(buffer));
        text.append(buffer.toString());
        if (BuildConfig.TEST_BUILD) {
            android.util.Log.e("DtuCrash", text.toString());
        }
        File target = fileFor(context);
        if (target == null) {
            return;
        }
        File dir = target.getParentFile();
        FileOutputStream out = null;
        try {
            if (dir == null || (!dir.exists() && !dir.mkdirs())) {
                return;
            }
            out = new FileOutputStream(target);
            out.write(text.toString().getBytes("UTF-8"));
            out.flush();
        } catch (Throwable ignored) {
            // Nothing useful can be done if the trace cannot be stored.
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
