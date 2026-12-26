package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * The «مشاركة» action on a finished download's notification.
 *
 * <p>An activity, not a receiver: Android 12 and later refuse to open a screen from a broadcast
 * receiver that a notification action started (a notification trampoline), so the share sheet never
 * appeared. This screen has no look of its own, opens the sheet and closes itself.
 *
 * <p>The file is handed over from the app's own provider, with a read grant for whichever app he
 * picks. Android's downloader hands out a URI of its own, which this app cannot grant to anyone
 * else, so the finished file is copied once into the app's cache and shared from there.
 */
public class ShareActivity extends Activity {

    static final String EXTRA_URI = "share_uri";
    static final String EXTRA_TYPE = "share_type";
    static final String EXTRA_NAME = "share_name";

    /** Where the copy he shares waits: inside the cache provider's folder, in its own subfolder. */
    static final String SHARE_FOLDER = "share";

    private boolean busy;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(final Intent intent) {
        if (busy || intent == null) {
            finish();
            return;
        }
        String raw = intent.getStringExtra(EXTRA_URI);
        if (raw == null || raw.length() == 0) {
            finish();
            return;
        }
        busy = true;
        final Uri source = Uri.parse(raw);
        final String givenType = intent.getStringExtra(EXTRA_TYPE);
        final String givenName = intent.getStringExtra(EXTRA_NAME);
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File local = copyForSharing(app, source, givenName);
                final String type = givenType == null || givenType.length() == 0
                        ? typeOf(app, source) : givenType;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        share(source, local, type);
                    }
                });
            }
        }, "dtu-share").start();
    }

    private void share(Uri source, File local, String type) {
        String mime = type == null || type.length() == 0 ? "*/*" : type;
        Uri outgoing = local != null ? CacheFileProvider.shareUriFor(this, local) : source;
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime);
            send.putExtra(Intent.EXTRA_STREAM, outgoing);
            send.setClipData(ClipData.newUri(getContentResolver(), "file", outgoing));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, getString(R.string.share_file_chooser));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.files_share_missing, Toast.LENGTH_SHORT).show();
        } finally {
            finish();
        }
    }

    /** One copy of the finished file, named exactly as it was saved, so the other app sees it. */
    private static File copyForSharing(Context context, Uri source, String givenName) {
        InputStream in = null;
        OutputStream out = null;
        try {
            File folder = CacheFileProvider.shareFolder(context);
            if (!folder.exists() && !folder.mkdirs()) {
                return null;
            }
            String name = plainName(givenName);
            if (name.length() == 0) {
                name = plainName(displayName(context, source));
            }
            if (name.length() == 0) {
                name = "file";
            }
            // One shared copy at a time: the last one is thrown away so the cache cannot grow.
            File[] old = folder.listFiles();
            if (old != null) {
                for (File file : old) {
                    if (!file.getName().equals(name)) {
                        file.delete();
                    }
                }
            }
            File target = new File(folder, name);
            in = context.getContentResolver().openInputStream(source);
            if (in == null) {
                return null;
            }
            out = new FileOutputStream(target);
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            out.flush();
            return target.length() > 0L ? target : null;
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (out != null) {
                    out.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** The name the file was saved under, from the downloader that saved it. */
    private static String displayName(Context context, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    return cursor.getString(column);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return "";
    }

    private static String typeOf(Context context, Uri uri) {
        try {
            String type = context.getContentResolver().getType(uri);
            return type == null ? "" : type;
        } catch (Throwable t) {
            return "";
        }
    }

    /** A plain file name: no folders, no escaping out of the cache. */
    private static String plainName(String name) {
        if (name == null) {
            return "";
        }
        String clean = name.trim().replace('/', '_').replace('\\', '_');
        while (clean.contains("..")) {
            clean = clean.replace("..", ".");
        }
        return clean;
    }

    /** The pending intent the notification action carries: straight to this screen. */
    static android.app.PendingIntent intentFor(Context context, Uri uri, String type, String name) {
        Intent share = new Intent(context, ShareActivity.class)
                .putExtra(EXTRA_URI, uri == null ? "" : uri.toString())
                .putExtra(EXTRA_TYPE, type == null ? "" : type)
                .putExtra(EXTRA_NAME, name == null ? "" : name);
        // One pending intent per file: a shared request code made every notice share the newest.
        int code = uri == null ? 4300 : uri.hashCode();
        return android.app.PendingIntent.getActivity(context, code, share,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        | android.app.PendingIntent.FLAG_IMMUTABLE);
    }
}
