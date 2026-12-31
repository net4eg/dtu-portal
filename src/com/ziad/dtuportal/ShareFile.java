package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/**
 * Hands one file to the phone's share sheet: WhatsApp, Telegram, mail, whatever he picks.
 *
 * <p>The file is served through the app's own cache provider, with a read-only grant for the app
 * he chooses. Nothing else on the phone becomes readable, and no permission is needed: the app is
 * sharing a copy it made itself.
 */
final class ShareFile {

    private ShareFile() {
    }

    static void share(Activity activity, java.io.File file, String mime) {
        if (activity == null || file == null || !file.exists()) {
            return;
        }
        try {
            Uri uri = FileCache.uriFor(activity, file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime == null || mime.length() == 0 ? "*/*" : mime);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            // The invitation travels with the file, so whoever gets it can get the app too.
            // The line is R.string.share_file_invite and the link is R.string.website_url.
            send.putExtra(Intent.EXTRA_TEXT, activity.getString(R.string.share_file_invite,
                    activity.getString(R.string.website_url)));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send,
                    activity.getString(R.string.share_file_chooser));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(chooser);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.files_share_missing, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(activity, R.string.files_share_missing, Toast.LENGTH_SHORT).show();
        }
    }
}
