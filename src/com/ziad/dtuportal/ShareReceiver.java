package com.ziad.dtuportal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/**
 * The «مشاركة» action on a finished download's notification.
 *
 * <p>A notification action can only be a pending intent, so the tap arrives here and this hands the
 * finished file to the phone's own share sheet, with a read-only grant for whichever app he picks.
 * Nothing else becomes readable: the grant covers that one file.
 */
public class ShareReceiver extends BroadcastReceiver {

    static final String ACTION_SHARE = "com.ziad.dtuportal.SHARE_DOWNLOAD";
    static final String EXTRA_URI = "share_uri";
    static final String EXTRA_TYPE = "share_type";
    static final String EXTRA_NAME = "share_name";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION_SHARE.equals(intent.getAction())) {
            return;
        }
        String raw = intent.getStringExtra(EXTRA_URI);
        if (raw == null || raw.length() == 0) {
            return;
        }
        try {
            Uri uri = Uri.parse(raw);
            String type = intent.getStringExtra(EXTRA_TYPE);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(type == null || type.length() == 0 ? "*/*" : type);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send,
                    context.getString(R.string.share_file_chooser));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(chooser);
        } catch (Throwable ignored) {
            // A share that cannot open says nothing rather than crashing the app.
        }
    }

    /** The pending intent that notification action carries. */
    static android.app.PendingIntent intentFor(Context context, Uri uri, String type, String name) {
        Intent share = new Intent(context, ShareReceiver.class)
                .setAction(ACTION_SHARE)
                .putExtra(EXTRA_URI, uri == null ? "" : uri.toString())
                .putExtra(EXTRA_TYPE, type == null ? "" : type)
                .putExtra(EXTRA_NAME, name == null ? "" : name);
        return android.app.PendingIntent.getBroadcast(context, 4300, share,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        | android.app.PendingIntent.FLAG_IMMUTABLE);
    }
}
