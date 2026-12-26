package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * The files section: everything in the shared Drive folder, newest first, folders first.
 *
 * The folder is his, so he drops a file into it from the phone and every copy of the app shows
 * it on the next open without a new version. The list is read with a key that can only call the
 * Drive API, and the last good list stays on the phone so the screen still says something when
 * the phone has no internet.
 */
public class FilesActivity extends Activity {

    /** The listing on screen, so «نزّل كل الملفات» acts on exactly what he is looking at. */
    private FilesStore.Listing shown;
    /** Big enough to be worth asking about before spending his data. */
    private static final long LARGE_BYTES = 20L * 1024L * 1024L;

    private final ArrayList<String> folderIds = new ArrayList<String>();
    private final ArrayList<String> folderNames = new ArrayList<String>();

    private LinearLayout list;
    private View loading;
    private View error;
    private TextView empty;
    private TextView note;
    private TextView path;
    private TextView errorBody;
    /** Read on the fetch thread to drop a list that arrived after he left the folder. */
    private volatile int request;
    /** The ids this fetch found as new, so the badge never depends on a second lookup. */
    private final java.util.Set<String> arrivedIds = new java.util.HashSet<String>();
    /** The notifications dialog is worth one showing per launch, not one per visit. */
    private static boolean notifPromptShown;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_files);
        Glass.apply(this);
        Motion.apply(this);

        list = (LinearLayout) findViewById(R.id.files_list);
        loading = findViewById(R.id.files_loading);
        error = findViewById(R.id.files_error);
        empty = (TextView) findViewById(R.id.files_empty);
        note = (TextView) findViewById(R.id.files_note);
        path = (TextView) findViewById(R.id.files_path);
        errorBody = (TextView) findViewById(R.id.files_error_body);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                back();
            }
        });
        findViewById(R.id.btn_download_all).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                downloadAll();
            }
        });
        findViewById(R.id.btn_refresh).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        });
        findViewById(R.id.files_retry).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        });

        folderIds.add(FilesConfig.FOLDER_ID);
        folderNames.add(getString(R.string.files_root));
        load();
    }

    @Override
    public void onBackPressed() {
        back();
    }

    /** One level up while the screen is inside a subfolder, out of the screen at the top. */
    private void back() {
        if (folderIds.size() > 1) {
            folderIds.remove(folderIds.size() - 1);
            folderNames.remove(folderNames.size() - 1);
            load();
            return;
        }
        finish();
    }

    private String currentFolder() {
        return folderIds.get(folderIds.size() - 1);
    }

    /**
     * Shows the phone's copy straight away when there is one, then asks Drive and replaces it.
     * A failed call with a copy on the phone leaves the copy on screen with a plain note.
     */
    private void load() {
        final int mine = ++request;
        final String folderId = currentFolder();
        synchronized (arrivedIds) {
            arrivedIds.clear();
        }
        final Context app = getApplicationContext();
        FilesStore.Listing cached = FilesStore.cached(app, folderId);
        if (cached != null) {
            render(cached, false);
        } else {
            showLoading();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                FilesStore.Listing live = null;
                try {
                    live = FilesStore.fetch(app, folderId);
                } catch (Throwable t) {
                    live = null;
                }
                // The new-file look runs here, on the worker, and only for a list that came
                // back from Drive and is still the one he is looking at.
                if (live != null && mine == request) {
                    java.util.List<FilesStore.Item> arrived =
                            NewFiles.observe(app, live, folderId);
                    synchronized (arrivedIds) {
                        arrivedIds.clear();
                        for (FilesStore.Item item : arrived) {
                            arrivedIds.add(item.id);
                        }
                    }
                    if (!arrived.isEmpty()) {
                        FilesNotifier.notifyNew(app, arrived);
                    }
                }
                final FilesStore.Listing result = live;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (mine != request) {
                            return;
                        }
                        if (result != null) {
                            render(result, true);
                        } else if (cached != null) {
                            render(cached, false);
                        } else {
                            showError();
                        }
                    }
                });
            }
        }).start();
    }

    private void showLoading() {
        loading.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        error.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        note.setVisibility(View.GONE);
    }

    private void showError() {
        loading.setVisibility(View.GONE);
        list.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        error.setVisibility(View.VISIBLE);
        note.setVisibility(View.GONE);
        errorBody.setText(R.string.files_error_body);
    }

    private void render(FilesStore.Listing listing, boolean fresh) {
        shown = listing;
        loading.setVisibility(View.GONE);
        error.setVisibility(View.GONE);
        list.setVisibility(View.VISIBLE);
        path.setText(pathText());

        list.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < listing.items.size(); i++) {
            final FilesStore.Item item = listing.items.get(i);
            View row = inflater.inflate(R.layout.item_file, list, false);
            TextView name = (TextView) row.findViewById(R.id.item_name);
            TextView meta = (TextView) row.findViewById(R.id.item_meta);
            ImageView icon = (ImageView) row.findViewById(R.id.item_icon);
            ImageView tail = (ImageView) row.findViewById(R.id.item_tail);
            name.setText(item.name);
            TextView badge = (TextView) row.findViewById(R.id.item_badge);
            if (badge != null) {
                boolean isNew;
                synchronized (arrivedIds) {
                    isNew = arrivedIds.contains(item.id);
                }
                if (!isNew) {
                    isNew = NewFiles.isNew(this, currentFolder(), item.id);
                }
                badge.setVisibility(isNew ? View.VISIBLE : View.GONE);
            }
            meta.setText(metaText(item));
            icon.setImageResource(item.isFolder() ? R.drawable.ic_folder : R.drawable.ic_file);
            tail.setImageResource(item.isFolder() ? R.drawable.ic_chevron : R.drawable.ic_download);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // Opening it is what clears its badge, and nothing else does.
                    NewFiles.markOpened(FilesActivity.this, currentFolder(), item.id);
                    synchronized (arrivedIds) {
                        arrivedIds.remove(item.id);
                    }
                    View badge = v.findViewById(R.id.item_badge);
                    if (badge != null) {
                        badge.setVisibility(View.GONE);
                    }
                    open(item);
                }
            });
            final View shareButton = row.findViewById(R.id.item_share);
            if (shareButton != null) {
                if (item.isFolder()) {
                    shareButton.setVisibility(View.GONE);
                } else {
                    shareButton.setVisibility(View.VISIBLE);
                    shareButton.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            shareItem(item);
                        }
                    });
                }
            }
            list.addView(row);
        }

        empty.setVisibility(listing.items.isEmpty() ? View.VISIBLE : View.GONE);
        String noteText = fresh ? "" : getString(R.string.files_offline_note) + "\n"
                + getString(R.string.files_offline_since, when(listing.fetchedAt));
        if (listing.capped) {
            String more = getString(R.string.files_more_available);
            noteText = noteText.length() == 0 ? more : noteText + "\n" + more;
        }
        // A notice he cannot see must never be a secret, but a line on every visit is noise:
        // the dialog below says it once per launch instead.
        note.setVisibility(noteText.length() == 0 ? View.GONE : View.VISIBLE);
        note.setText(noteText);
    }

    /**
     * Said once per launch, the first time this screen opens with the app's notifications off.
     * He is told why the shade stays quiet, and can open the switch or leave it for later.
     */
    private void promptNotificationsIfOff() {
        if (notifPromptShown || Permissions.notificationsAllowed(this)) {
            return;
        }
        notifPromptShown = true;
        AppDialog.show(this,
                getString(R.string.files_notif_off_title),
                getString(R.string.files_notif_off_body),
                getString(R.string.files_notif_open),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        openNotificationSettings();
                    }
                },
                getString(R.string.files_notif_later), null);
    }

    /** The phone's own switch for this app's notifications. */
    private void openNotificationSettings() {
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
            }
        }
    }

    /** "الملفات / محاضرات" once he is inside a folder, just "الملفات" at the top. */
    private String pathText() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < folderNames.size(); i++) {
            if (i > 0) {
                builder.append(" / ");
            }
            builder.append(folderNames.get(i));
        }
        return builder.toString();
    }

    private String metaText(FilesStore.Item item) {
        if (item.isFolder()) {
            String date = when(item.modified);
            return date.length() == 0 ? getString(R.string.files_folder_label)
                    : getString(R.string.files_folder_label) + " \u00b7 " + date;
        }
        String size = sizeText(item.size);
        String date = when(item.modified);
        if (size.length() == 0) {
            return date;
        }
        return date.length() == 0 ? size : size + " \u00b7 " + date;
    }

    private String sizeText(long bytes) {
        if (bytes < 0) {
            return "";
        }
        if (bytes < 1024) {
            return getString(R.string.files_size_bytes, bytes);
        }
        double kilobytes = bytes / 1024.0;
        if (kilobytes < 1024) {
            return String.format(Locale.US, "%.0f", kilobytes) + " " + getString(R.string.files_size_kb);
        }
        return String.format(Locale.US, "%.1f", kilobytes / 1024.0) + " "
                + getString(R.string.files_size_mb);
    }

    private String when(long at) {
        if (at <= 0) {
            return "";
        }
        return DateFormat.getMediumDateFormat(this).format(new Date(at));
    }

    /**
     * A folder goes a level deeper. A PDF or an image opens in whatever the phone shows those
     * with; anything else is saved the way the app already saves downloads, keeping the name.
     */
    private void open(final FilesStore.Item item) {
        if (item.isFolder()) {
            folderIds.add(item.id);
            folderNames.add(item.name);
            load();
            return;
        }
        if (item.isPdf() || item.isImage()) {
            // Already on the phone: open it straight away, with nothing fetched again.
            java.io.File have = FileCache.local(this, item);
            if (have != null) {
                view(have, item);
                return;
            }
            Toast.makeText(this, R.string.files_fetching_once, Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    java.io.File file = null;
                    try {
                        file = FileCache.ensure(getApplicationContext(), item);
                    } catch (Throwable ignored) {
                    }
                    final java.io.File ready = file;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (ready != null) {
                                view(ready, item);
                            } else {
                                fallback(item);
                            }
                        }
                    });
                }
            }).start();
            return;
        }
        fallback(item);
    }

    /**
     * Sharing a file from the list. The phone's own copy goes straight out; without one it is
     * fetched once first, so he never has to go looking for it in the Downloads folder.
     */
    private void shareItem(final FilesStore.Item item) {
        java.io.File have = FileCache.local(this, item);
        if (have != null) {
            ShareFile.share(this, have, mimeOf(item, have));
            return;
        }
        Toast.makeText(this, R.string.files_fetching_once, Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.io.File file = null;
                try {
                    file = FileCache.ensure(getApplicationContext(), item);
                } catch (Throwable ignored) {
                }
                final java.io.File ready = file;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (ready != null) {
                            ShareFile.share(FilesActivity.this, ready, mimeOf(item, ready));
                        } else {
                            Toast.makeText(FilesActivity.this, R.string.files_share_missing,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /** «نزّل كل الملفات»: everything in this folder, queued at once. */
    private void downloadAll() {
        if (shown == null) {
            return;
        }
        final ArrayList<FilesStore.Item> files = new ArrayList<FilesStore.Item>();
        long total = 0L;
        for (int i = 0; i < shown.items.size(); i++) {
            FilesStore.Item item = shown.items.get(i);
            if (item.isFolder()) {
                continue;
            }
            files.add(item);
            if (item.size > 0L) {
                total += item.size;
            }
        }
        if (files.isEmpty()) {
            Toast.makeText(this, R.string.files_no_files, Toast.LENGTH_SHORT).show();
            return;
        }
        final long bytes = total;
        // Room on the phone comes first: better to say so than to stop halfway through.
        if (bytes > 0L && !hasRoomFor(bytes)) {
            Toast.makeText(this, R.string.space_not_enough, Toast.LENGTH_LONG).show();
            return;
        }
        if (NetProbe.metered(this) && bytes >= LARGE_BYTES) {
            String size = android.text.format.Formatter.formatShortFileSize(this, bytes);
            new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.download_large_title)
                    .setMessage(getString(R.string.batch_question, files.size(), size))
                    .setPositiveButton(R.string.download_now, new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface dialog, int which) {
                            BulkDownloads.start(FilesActivity.this, files, false);
                        }
                    })
                    .setNeutralButton(R.string.download_wifi_only, new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface dialog, int which) {
                            BulkDownloads.start(FilesActivity.this, files, true);
                        }
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        BulkDownloads.start(this, files, false);
    }

    /** True when the phone can hold the whole batch with room to spare. */
    private boolean hasRoomFor(long bytes) {
        try {
            android.os.StatFs stat = new android.os.StatFs(
                    android.os.Environment.getExternalStorageDirectory().getAbsolutePath());
            return stat.getAvailableBytes() > bytes + (20L * 1024L * 1024L);
        } catch (Throwable t) {
            return true;
        }
    }

    /** A PDF or an image the phone already holds, handed to whatever app shows it. */
    private void view(java.io.File file, FilesStore.Item item) {
        Uri uri = FileCache.uriFor(this, file);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, mimeOf(item, file));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            fallback(item);
        }
    }

    private String mimeOf(FilesStore.Item item, java.io.File file) {
        if (item.mimeType != null && item.mimeType.length() > 0) {
            return item.mimeType;
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    name.substring(dot + 1).toLowerCase(Locale.US));
            if (type != null) {
                return type;
            }
        }
        return "application/octet-stream";
    }

    /** When the copy cannot be made: the browser for a viewable file, the downloader otherwise. */
    private void fallback(FilesStore.Item item) {
        if (item.webLink.length() > 0) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(item.webLink)));
                return;
            } catch (ActivityNotFoundException e) {
                // No browser on this phone: keep the file instead of failing.
            }
        }
        // Drive sends the bytes with no filename, so the name on the row is the name to keep.
        // The system downloader takes it from here, so a dropped connection resumes.
        WebDownload.start(this, FilesStore.downloadUrl(item.id), null, null, item.mimeType, null,
                new DownloadSaver.NameHint(item.name, item.name, item.name), downloadRefused);
    }

    /** A file from the folder that could not be started: say so, and say nothing else. */
    private final WebDownload.Listener downloadRefused = new WebDownload.Listener() {
        @Override
        public void onFailed() {
            Toast.makeText(FilesActivity.this, R.string.download_failed, Toast.LENGTH_LONG).show();
        }

        @Override
        public void onSessionNeeded(boolean hadSession) {
            Toast.makeText(FilesActivity.this, R.string.download_failed, Toast.LENGTH_LONG).show();
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        if (Lock.require(this)) {
            return;
        }
        UpdateGate.enforce(this);
        // The notice has done its job the moment he is on the screen it points at. The badges
        // stay: each one belongs to a file he has not opened yet.
        FilesNotifier.cancel(this);
        promptNotificationsIfOff();
    }
}
