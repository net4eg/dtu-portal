package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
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
    private android.animation.ObjectAnimator spin;
    /** True from the moment a folder starts loading until its list is on screen. */
    private boolean loadingNow;
    /**
     * Files with a download on its way, keyed by the file itself. The value is when the tap took
     * it: the entry covers the moment between the tap and the downloader accepting the job, and it
     * lapses on its own, so a lost callback can never leave a row untappable.
     */
    private final java.util.Map<String, Long> inFlight = new java.util.HashMap<String, Long>();
    /** How long a tap may hold a file before the downloader is expected to own it. */
    private static final long IN_FLIGHT_MS = 60000L;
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

    /**
     * A refresh never moves the screen: whatever is listed stays exactly where it is, and the
     * one sign that work is happening is the refresh icon turning in the top bar.
     */
    @Override
    protected void onDestroy() {
        // The spinner is an animator on this view: it must not outlive the screen.
        stopSpin();
        super.onDestroy();
    }

    private void showLoading() {
        loadingNow = true;
        startSpin();
        error.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
    }

    private void startSpin() {
        if (spin != null) {
            return;
        }
        View refresh = findViewById(R.id.btn_refresh);
        if (refresh == null) {
            return;
        }
        spin = android.animation.ObjectAnimator.ofFloat(refresh, "rotation", 0f, 360f);
        spin.setDuration(900L);
        spin.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        spin.setInterpolator(new android.view.animation.LinearInterpolator());
        spin.start();
    }

    private void stopSpin() {
        if (spin == null) {
            return;
        }
        spin.cancel();
        spin = null;
        View refresh = findViewById(R.id.btn_refresh);
        if (refresh != null) {
            refresh.setRotation(0f);
        }
    }

    private void showError() {
        loadingNow = false;
        stopSpin();
        list.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        error.setVisibility(View.VISIBLE);
        note.setVisibility(View.GONE);
        errorBody.setText(R.string.files_error_body);
    }

    private void render(FilesStore.Listing listing, boolean fresh) {
        shown = listing;
        loadingNow = false;
        stopSpin();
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
            View body = row.findViewById(R.id.item_body);
            View downloadBlock = row.findViewById(R.id.item_download);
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
            // A folder keeps the chevron and opens on a tap. A file has its own download block
            // beside the name block: the file itself only ever opens from the name block.
            if (item.isFolder()) {
                tail.setVisibility(View.VISIBLE);
                downloadBlock.setVisibility(View.GONE);
                tail.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!claimTap(row, item)) {
                            return;
                        }
                        open(item);
                    }
                });
            } else {
                tail.setVisibility(View.GONE);
                downloadBlock.setVisibility(View.VISIBLE);
                downloadBlock.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!claimTap(row, item)) {
                            return;
                        }
                        downloadToPhone(item);
                    }
                });
            }
            body.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!claimTap(row, item)) {
                        return;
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
                            if (!claimTap(row, item)) {
                                return;
                            }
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
     * Every tap on a row starts here, whether it lands on the name, the chevron, the download block
     * or the share button: one tap at a time while a folder loads, and the row's «جديد» badge is
     * cleared by whatever he did with it.
     */
    private boolean claimTap(View row, FilesStore.Item item) {
        if (loadingNow) {
            return false;
        }
        NewFiles.markOpened(this, currentFolder(), item.id);
        synchronized (arrivedIds) {
            arrivedIds.remove(item.id);
        }
        if (row != null) {
            View badge = row.findViewById(R.id.item_badge);
            if (badge != null) {
                badge.setVisibility(View.GONE);
            }
        }
        return true;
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
            AppLock.beginExternalTrip();
            startActivity(intent);
        } catch (Throwable t) {
            try {
                AppLock.beginExternalTrip();
                startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
                // Neither screen opened, so nothing left the app.
                AppLock.cancelExternalTrip();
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
     * A folder goes a level deeper. A file is downloaded once and then handed to another app: the
     * row opens it, and the small download block beside the name only ever downloads.
     */
    private void open(final FilesStore.Item item) {
        if (item.isFolder()) {
            folderIds.add(item.id);
            folderNames.add(item.name);
            load();
            return;
        }
        // The file in the folder is the answer: if it is there, open it and download nothing.
        Uri have = DownloadsFolder.existing(this, item);
        if (have != null) {
            // Already on the phone: say so, then hand it over. The tap never stays silent.
            sayState(R.string.files_state_have);
            openExternally(have, item);
            return;
        }
        if (busy(item)) {
            // This file is already downloading: no second job, but never a tap with no answer.
            sayState(R.string.files_state_downloading);
            return;
        }
        java.io.File cached = FileCache.local(this, item);
        if (cached != null) {
            // A copy kept from an earlier share: the same file, so no second download.
            openExternally(FileCache.uriFor(this, cached), item);
            return;
        }
        startDownloadThenOpen(item);
    }

    /** Hands one file to whatever app on the phone shows it, through the phone's own chooser. */
    private void openExternally(Uri uri, final FilesStore.Item item) {
        if (isFinishing()) {
            return;
        }
        if (!onScreen) {
            // Android does not let the app open a file from the background: say it is here instead.
            DownloadNotifier.showDownloaded(this, item.name, uri, mimeOf(item, item.name));
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mimeOf(item, item.name));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            // A chooser always resolves, even with nothing behind it: ask the phone first, so the
            // "no app opens this file" answer is a real answer and not a dead chooser.
            if (getPackageManager() == null
                    || getPackageManager().queryIntentActivities(intent, 0).isEmpty()) {
                showOpenFailed(item);
                return;
            }
            Intent chooser = Intent.createChooser(intent, getString(R.string.files_open_with));
            // The grant has to ride on the chooser too, or the app he picks cannot read the file.
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            AppLock.beginExternalTrip();
            startActivity(chooser);
        } catch (Throwable t) {
            // Nothing left the app, so the next real exit must still lock.
            AppLock.cancelExternalTrip();
            // No app on this phone takes the file: say it, and offer the page it came from.
            showOpenFailed(item);
        }
    }

    /**
     * A file that is not on the phone yet: the same download the small block makes, and it opens
     * itself once it lands. A second tap while it is on its way starts nothing new.
     */
    private void startDownloadThenOpen(final FilesStore.Item item) {
        final String key = keyOf(item);
        if (!beginBusy(key)) {
            sayState(R.string.files_state_downloading);
            return;
        }
        Toast.makeText(this, R.string.files_fetching_once, Toast.LENGTH_SHORT).show();
        WebDownload.start(this, FilesStore.downloadUrl(item.id), null, null, item.mimeType, null,
                new DownloadSaver.NameHint(item.name, item.name, item.name),
                new WebDownload.Listener() {
                    @Override
                    public void onFailed() {
                        clearBusy(key);
                        showOpenFailed(item);
                    }

                    @Override
                    public void onSessionNeeded(boolean hadSession) {
                        clearBusy(key);
                        showOpenFailed(item);
                    }
                },
                WebDownload.BATCH_FOLDER, false, new WebDownload.Starter() {
                    @Override
                    public void queued(long id, String name, String type) {
                        if (!DownloadsIndex.claim(FilesActivity.this, item, id)) {
                            // A second job for the same file slipped through: drop this one.
                            DownloadMonitor.cancel(FilesActivity.this, id);
                            clearBusy(key);
                            return;
                        }
                        DownloadMonitor.openWhenDone(FilesActivity.this, id, name,
                                new DownloadMonitor.Opener() {
                                    @Override
                                    public void open(final Uri file) {
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                clearBusy(key);
                                                sayState(R.string.files_state_done);
                                                openExternally(file, item);
                                            }
                                        });
                                    }

                                    @Override
                                    public void failed() {
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                clearBusy(key);
                                                showOpenFailed(item);
                                            }
                                        });
                                    }
                                });
                    }
                });
    }

    /** The file's own identity: two rows for the same file must share one guard. */
    private static String keyOf(FilesStore.Item item) {
        return item.id + "_" + item.modified;
    }

    /** Takes the guard for one file. False means another tap already has it. */
    /** True while this screen is the one in front: Android opens files only from the foreground. */
    private boolean onScreen;

    /** One short word on the screen for what just happened to one file. */
    private void sayState(int messageRes) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show();
    }

    private boolean beginBusy(String key) {
        synchronized (inFlight) {
            Long at = inFlight.get(key);
            if (at != null && SystemClock.elapsedRealtime() - at <= IN_FLIGHT_MS) {
                return false;
            }
            inFlight.put(key, SystemClock.elapsedRealtime());
            return true;
        }
    }

    private void clearBusy(String key) {
        synchronized (inFlight) {
            inFlight.remove(key);
        }
    }

    /** True while this file is downloading, whether this screen started it or another one did. */
    private boolean busy(FilesStore.Item item) {
        String key = keyOf(item);
        synchronized (inFlight) {
            Long at = inFlight.get(key);
            if (at != null) {
                if (SystemClock.elapsedRealtime() - at <= IN_FLIGHT_MS) {
                    return true;
                }
                // Older than any download needs to be accepted: the callback is gone, so is the hold.
                inFlight.remove(key);
            }
        }
        return DownloadsIndex.onItsWay(this, item);
    }

    /** A file that cannot be opened here: say why, and offer the page it came from. */
    private void showOpenFailed(final FilesStore.Item item) {
        if (isFinishing()) {
            return;
        }
        AppDialog.show(this,
                getString(R.string.files_open_failed_title),
                getString(R.string.files_open_failed),
                getString(R.string.files_open_page),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        openPage(item);
                    }
                },
                getString(R.string.update_later), null);
    }

    /** The file's own page in the browser, so a file that will not open is never a dead end. */
    private void openPage(FilesStore.Item item) {
        String link = item.webLink == null || item.webLink.length() == 0
                ? FilesStore.downloadUrl(item.id) : item.webLink;
        try {
            AppLock.beginExternalTrip();
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
        } catch (Throwable t) {
            AppLock.cancelExternalTrip();
            Toast.makeText(this, R.string.download_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Sharing a file from the list. The phone's own copy goes straight out; without one it is
     * fetched once first, so he never has to go looking for it in the Downloads folder.
     */
    private void shareItem(final FilesStore.Item item) {
        java.io.File have = FileCache.local(this, item);
        if (have != null) {
            share(have, item);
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
                            share(ready, item);
                        } else {
                            Toast.makeText(FilesActivity.this, R.string.files_share_missing,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /** The share sheet is a trip out of the app, and the file goes with it. */
    private void share(java.io.File file, FilesStore.Item item) {
        AppLock.beginExternalTrip();
        try {
            ShareFile.share(this, file, mimeOf(item, file.getName()));
        } catch (Throwable t) {
            AppLock.cancelExternalTrip();
            Toast.makeText(this, R.string.files_share_missing, Toast.LENGTH_SHORT).show();
        }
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

    /** The download block on a file row: downloads, and opens nothing. */
    private void downloadToPhone(final FilesStore.Item item) {
        if (DownloadsFolder.has(this, item)) {
            // Already in the folder: nothing to download, and the block says so instead of
            // leaving the tap unanswered.
            sayState(R.string.files_state_have);
            return;
        }
        final String key = keyOf(item);
        if (!beginBusy(key)) {
            // Already downloading: no second job, and the tap still gets its answer.
            sayState(R.string.files_state_downloading);
            return;
        }
        WebDownload.start(this, FilesStore.downloadUrl(item.id), null, null, item.mimeType, null,
                new DownloadSaver.NameHint(item.name, item.name, item.name),
                new WebDownload.Listener() {
                    @Override
                    public void onFailed() {
                        clearBusy(key);
                        Toast.makeText(FilesActivity.this, R.string.download_failed,
                                Toast.LENGTH_LONG).show();
                    }

                    @Override
                    public void onSessionNeeded(boolean hadSession) {
                        clearBusy(key);
                        Toast.makeText(FilesActivity.this, R.string.download_failed,
                                Toast.LENGTH_LONG).show();
                    }
                },
                WebDownload.BATCH_FOLDER, false, new WebDownload.Starter() {
                    @Override
                    public void queued(long id, String name, String type) {
                        if (!DownloadsIndex.claim(FilesActivity.this, item, id)) {
                            DownloadMonitor.cancel(FilesActivity.this, id);
                            clearBusy(key);
                            return;
                        }
                        // Remembered, so a later tap on the row opens this copy instead of
                        // downloading the same file a second time. The block itself never opens.
                        DownloadMonitor.openWhenDone(FilesActivity.this, id, name,
                                new DownloadMonitor.Opener() {
                                    @Override
                                    public void open(Uri file) {
                                        clearBusy(key);
                                        sayState(R.string.files_state_done);
                                    }

                                    @Override
                                    public void failed() {
                                        clearBusy(key);
                                    }
                                });
                    }
                });
    }

    private String mimeOf(FilesStore.Item item, String name) {
        if (item.mimeType != null && item.mimeType.length() > 0) {
            return item.mimeType;
        }
        if (name == null) {
            return "application/octet-stream";
        }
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

    @Override
    protected void onPause() {
        super.onPause();
        onScreen = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        onScreen = true;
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
