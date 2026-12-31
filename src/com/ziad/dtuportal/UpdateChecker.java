package com.ziad.dtuportal;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Looks for a newer release in the public GitHub repository and, if there is one, offers
 * it. Every failure path is silent: no network, a slow server or a bad response must never
 * stop the app from opening or from working.
 */
public final class UpdateChecker {

    /** The public repository that publishes builds. Empty means the check is off. */
    private static final String REPO = "net4eg/dtu-portal";

    private static final String LATEST =
            "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_LAST_DAY = "last_update_check_day";
    private static final String KEY_AUTO_CHECK = "auto_check";
    private static final String KEY_LAST_BG = "last_bg_check_ms";
    private static final String KEY_FAILS = "check_fail_count";
    private static final String KEY_RETRY_AT = "check_retry_at_ms";
    private static final String KEY_PENDING_VERSION = "pending_update_version";
    private static final String KEY_PENDING_URL = "pending_update_url";
    private static final String KEY_NOTIFIED = "notified_update_version";
    /** Gate state: what the last successful check saw, and whether that check worked. */
    private static final String KEY_GATE_BUILD = "gate_latest_build";
    private static final String KEY_GATE_VERSION = "gate_latest_version";
    private static final String KEY_GATE_URL = "gate_latest_url";
    private static final String KEY_GATE_SUMMARY_AR = "gate_summary_ar";
    private static final String KEY_GATE_SUMMARY_EN = "gate_summary_en";
    private static final String KEY_GATE_OK = "gate_check_ok";
    /** The published hash of the asset, so the bytes handed to the installer are the ones it named. */
    private static final String KEY_GATE_DIGEST = "gate_digest";
    /** True only when that release asked for a forced update; a newer build alone does not. */
    private static final String KEY_GATE_FORCED = "gate_forced";
    /** When this phone first saw a mandatory release, and which build that was. */
    private static final String KEY_FORCE_BUILD = "force_build";
    private static final String KEY_FORCE_FIRST_SEEN = "force_first_seen_ms";
    /** The mandatory build this phone has already been warned about. */
    private static final String KEY_FORCE_NOTIFIED = "force_notified_build";
    private static final String KEY_INSTALL_FAILS = "install_fail_count";
    /** Why the last automatic install did not finish: digest, file, signature, installer, download. */
    private static final String KEY_INSTALL_REASON = "install_fail_reason";
    /** The published hash of a build, kept by build number so two asset names cannot disagree. */
    private static final String DIGEST_PREFIX = "digest_build_";
    private static final String KEY_PENDING_DIGEST = "pending_update_digest";
    /** One-line change summary read from the release notes, kept for the prompt. */
    private static final String KEY_PENDING_SUMMARY = "pending_update_summary";
    /** An update that is waiting on Android's install permission, and the file it already has. */
    private static final String KEY_WAIT_VERSION = "waiting_install_version";
    private static final String KEY_WAIT_URL = "waiting_install_url";
    private static final String KEY_WAIT_FILE = "waiting_install_file";
    /** The package last handed to the installer, so it can be removed when he comes back. */
    private static final String KEY_LAUNCHED_FILE = "installer_package";
    private static final int SUMMARY_LIMIT = 140;
    /**
     * Plain-text fallback, so a rate-limited or unavailable API cannot hide a release. The copy
     * that ships as an asset of the latest release is read first: it is published in the same
     * step as the build it names, so it can never describe a build that is not the newest one.
     */
    private static final String PLAIN_VERSION_LATEST =
            "https://github.com/net4eg/dtu-portal/releases/latest/download/version.txt";
    private static final String PLAIN_VERSION =
            "https://raw.githubusercontent.com/net4eg/dtu-portal/main/version.txt";
    /** How often the silent check may run: from the job, or when the app comes forward. */
    /** On-open check gate: often enough to feel immediate, rare enough to be polite. */
    private static final long BG_INTERVAL_MS = 20L * 60L * 1000L;
    /** How long a phone keeps working after it first sees a mandatory release. */
    static final long MANDATORY_WINDOW_MS = MandatoryGrace.WINDOW_MS;
    /** No bytes for this long and the transfer is treated as dead, not slow. */
    private static final long STALL_MS = 30L * 1000L;
    /** How often the watchdog looks at the last byte's timestamp. */
    private static final long WATCHDOG_MS = 5L * 1000L;

    /** A failed check is not "no update": try again soon, a bounded number of times. */
    private static final long RETRY_MS = 15L * 60L * 1000L;
    private static final int MAX_RETRIES = 3;
    private static final int TIMEOUT_MS = 8000;
    private static final int NOTES_LIMIT = 400;

    public static final int STATUS_DISABLED = 0;
    public static final int STATUS_UP_TO_DATE = 1;
    public static final int STATUS_AVAILABLE = 2;
    public static final int STATUS_FAILED = 3;

    /** Told the outcome so a settings screen can show it. Always called on the UI thread. */
    public interface Listener {
        void onResult(int status, String latestVersion, String downloadUrl);
    }

    private UpdateChecker() {
    }

    /** Tapping an update notice in the app's list: the dialog, or a plain word if there is none. */
    public static void showUpdateFlow(final Activity activity) {
        if (forcedUpdateRequired(activity)) {
            showForced(activity);
            return;
        }
        if (hasPending(activity)) {
            promptPending(activity);
            return;
        }
        run(activity, true, new Listener() {
            @Override
            public void onResult(int status, String latestVersion, String downloadUrl) {
                if (status == STATUS_AVAILABLE && downloadUrl != null && downloadUrl.length() > 0) {
                    prompt(activity, latestVersion, latestVersion, installedVersion(activity),
                            pendingSummary(activity), downloadUrl);
                } else if (status == STATUS_UP_TO_DATE) {
                    android.widget.Toast.makeText(activity, R.string.notices_update_latest,
                            android.widget.Toast.LENGTH_SHORT).show();
                } else {
                    android.widget.Toast.makeText(activity, R.string.notices_update_failed,
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    /** Opens the existing update prompt for the same release the countdown is showing. */
    static void openMandatoryUpdate(Activity activity) {
        if (forcedUpdateRequired(activity)) {
            showForced(activity);
            return;
        }
        if (!mandatoryWindowActive(activity)) {
            return;
        }
        java.util.Map<String, ?> state = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getAll();
        String version = gateString(state, KEY_GATE_VERSION);
        String url = gateString(state, KEY_GATE_URL);
        if (!Boolean.TRUE.equals(state.get(KEY_GATE_OK))
                || !Boolean.TRUE.equals(state.get(KEY_GATE_FORCED))
                || !pendingIsNewer(activity, version) || version.isEmpty() || url.isEmpty()) {
            return;
        }
        boolean arabic = "ar".equals(LocaleManager.getLanguage(activity));
        String notes = gateString(state, arabic ? KEY_GATE_SUMMARY_AR : KEY_GATE_SUMMARY_EN);
        if (notes.isEmpty()) {
            notes = gateString(state, arabic ? KEY_GATE_SUMMARY_EN : KEY_GATE_SUMMARY_AR);
        }
        prompt(activity, version, version, installedVersion(activity), notes, url);
    }

    /** At most once a day, on the first open of that day. */
    public static void checkOnLaunch(final Activity activity) {
        // Coming back from the install-permission screen is not a new check: it is the same
        // download finishing what it started.
        if (resumeWaiting(activity, null)) {
            return;
        }
        if (!autoCheck(activity)) {
            return;
        }
        run(activity, false, null);
    }

    /** The "check every day" switch: whether opening the app looks for a new version by itself. */
    static boolean autoCheck(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_CHECK, true);
    }

    static void setAutoCheck(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_AUTO_CHECK, on).apply();
    }

    public static void checkNow(final Activity activity, Listener listener) {
        run(activity, true, listener);
    }

    private static void run(final Activity activity, final boolean manual, final Listener listener) {
        if (REPO.length() == 0) {
            report(activity, listener, STATUS_DISABLED, "");
            return;
        }
        if (!manual) {
            // One rule for launches and for the silent check: at most once every 20 minutes.
            if (!backgroundCheckDue(activity)) {
                return;
            }
            activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                    .putLong(KEY_LAST_BG, System.currentTimeMillis()).apply();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject release = fetch(LATEST);
                    noteSuccess(activity);
                    final String latest = cleanVersion(release.optString("tag_name", ""));
                    final String installed = installedVersion(activity);
                    final int build = assetBuild(release);
                    final String key = versionKey(latest, build);
                    final String apkUrlNow = assetUrl(release);
                    noteGate(activity, build, key, apkUrlNow, release.optString("body", ""),
                            digest(release));
                    // A numbered asset wins: that is how a fix lands without a new version name.
                    final boolean newer = build > 0
                            ? build > installedVersionCode(activity)
                            : (latest.length() > 0
                                    && compare(latest, tagShape(installed)) > 0);
                    if (!newer) {
                        // Nothing newer exists: whatever an earlier check saved is spent.
                        clearPending(activity);
                        clearUpdateNotice(activity);
                        report(activity, listener, STATUS_UP_TO_DATE, installed);
                        return;
                    }
                    if (forcedUpdateRequired(activity)) {
                        // The published build is ahead of this one: the blocking screen decides,
                        // so there is no dismissible prompt on this path.
                        report(activity, listener, STATUS_AVAILABLE, key, apkUrlNow);
                        showForced(activity);
                        return;
                    }
                    final String apkUrl = assetUrl(release);
                    if (apkUrl.length() == 0) {
                        report(activity, listener, STATUS_FAILED, "");
                        return;
                    }
                    report(activity, listener, STATUS_AVAILABLE, key, apkUrl);
                    final String rawBody = release.optString("body", "");
                    final String oneLine = summary(rawBody, activity);
                    final String notes = oneLine.length() > 0 ? oneLine : notes(rawBody);
                    if (manual) {
                        // The settings screen shows the result inline and offers the install itself.
                        return;
                    }
                    announce(activity, activity, key, installed, notes, apkUrl);
                } catch (Throwable t) {
                    // The API can answer 403 or time out; the plain version.txt in the repository
                    // says the same thing without it. A check that got an answer there is not a
                    // failed check, so the gate keeps standing instead of closing itself.
                    String[] plain = plainRelease(activity);
                    if (plain != null) {
                        noteSuccess(activity);
                        notePlainGate(activity, plain);
                        report(activity, listener, STATUS_AVAILABLE, plain[0], plain[1]);
                        if (forcedUpdateRequired(activity)) {
                            showForced(activity);
                        } else if (!manual) {
                            announce(activity, activity, plain[0], installedVersion(activity),
                                    plain[2], plain[1]);
                        }
                        return;
                    }
                    noteGateFailure(activity);
                    noteFailure(activity);
                    report(activity, listener, STATUS_FAILED, "");
                }
            }
        }).start();
    }

    /**
     * The single place a found update is announced. In front of him it is the dialog; with the
     * app in the background it is the notification. Every check path goes through here.
     */
    private static void announce(final Context context, final Activity activity, final String key,
                                 String installed, String notes, final String apkUrl) {
        if (activity != null && alive(activity)) {
            final Activity target = activity;
            final String latest = key;
            final String current = installed;
            final String body = notes;
            target.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    prompt(target, latest, latest, current, body, apkUrl);
                }
            });
            return;
        }
        UpdateNotifier.notifyAvailable(context, key);
    }

    private static void prompt(final Activity activity, final String latest, final String key,
                               String installed, String notes, final String apkUrl) {
        String message = activity.getString(R.string.update_body,
                prettyVersion(latest), displayVersion(activity));
        if (notes.length() > 0) {
            message = message + "\n\n" + notes;
        }
        markNotified(activity, key);
        clearPending(activity);
        AppDialog.show(activity,
                activity.getString(R.string.update_title),
                message,
                activity.getString(R.string.update_now),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        download(activity, latest, apkUrl, null);
                    }
                },
                null, null);
    }

    /**
     * How a download reports itself. The screen that started it draws the progress where it
     * belongs: the mandatory screen inside its own card, every other entry point in a dialog.
     * Every callback arrives on the UI thread.
     */
    abstract static class DownloadProgress {
        /** Before the first byte, so the screen can show where the download will appear. */
        void begin() {
        }

        /**
         * One step of the transfer. percent is -1 when the server sent no length, and then only
         * the byte count means anything.
         */
        abstract void update(int percent, long done, long total);

        abstract void done(File apk);

        abstract void failed();

        /** Stopped on purpose: nothing failed and nothing is shown. */
        void cancelled() {
            failed();
        }

        /** The transfer stopped moving: the screen offers another try instead of a download page. */
        void stalled() {
            failed();
        }

        /** The running download, so a cancel action has something to stop. */
        void attach(Job job) {
        }
    }

    /** One download in flight: the only thing the cancel action needs to hold. */
    static final class Job {
        private volatile boolean cancelled;
        private volatile boolean aborted;
        volatile HttpURLConnection connection;
        volatile File part;

        /** Stopped by him: the transfer is dropped and the partial file goes with it. */
        void cancel() {
            cancelled = true;
            disconnect();
            File file = part;
            if (file != null) {
                try {
                    file.delete();
                } catch (Throwable ignored) {
                    // The next attempt cleans the cache anyway.
                }
            }
        }

        /** Stopped by the watchdog: same drop, but it is not a cancel. */
        void abort() {
            aborted = true;
            disconnect();
        }

        boolean isCancelled() {
            return cancelled;
        }

        boolean isAborted() {
            return aborted;
        }

        private void disconnect() {
            HttpURLConnection open = connection;
            if (open == null) {
                return;
            }
            try {
                open.disconnect();
            } catch (Throwable ignored) {
                // Already gone.
            }
        }
    }

    /**
     * The app's own progress card, used by every entry point except the mandatory screen: the
     * same glass card, type and navy action as the rest of the app, the percentage inside it,
     * and a cancel action that is always there while the transfer runs.
     */
    private static final class CardProgress extends DownloadProgress {
        private final Activity activity;
        private final String version;
        private final String apkUrl;
        private Dialog dialog;
        private ProgressBar bar;
        private TextView percentView;
        private TextView bytesView;
        private Job job;

        CardProgress(Activity activity, String version, String apkUrl) {
            this.activity = activity;
            this.version = version;
            this.apkUrl = apkUrl;
        }

        @Override
        void attach(Job running) {
            job = running;
        }

        @Override
        void begin() {
            try {
                dialog = new Dialog(activity);
                dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                View root = LayoutInflater.from(activity)
                        .inflate(R.layout.view_update_progress, null, false);
                bar = (ProgressBar) root.findViewById(R.id.update_progress);
                percentView = (TextView) root.findViewById(R.id.update_percent);
                bytesView = (TextView) root.findViewById(R.id.update_bytes);
                root.findViewById(R.id.update_cancel).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Job running = job;
                        if (running != null) {
                            running.cancel();
                        }
                        dismiss();
                    }
                });
                Glass.paint(root);
                dialog.setContentView(root);
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                            WindowManager.LayoutParams.WRAP_CONTENT);
                }
                Glass.glassDialog(dialog);
                dialog.setCancelable(false);
                dialog.setCanceledOnTouchOutside(false);
                dialog.show();
            } catch (Throwable t) {
                dialog = null;
            }
        }

        @Override
        void update(int percent, long done, long total) {
            if (dialog == null || bar == null) {
                return;
            }
            if (percent < 0) {
                bar.setIndeterminate(true);
                percentView.setText("");
            } else {
                bar.setIndeterminate(false);
                bar.setProgress(percent);
                percentView.setText(activity.getString(R.string.update_percent, percent));
            }
            bytesView.setText(activity.getString(R.string.update_bytes, size(done)));
        }

        @Override
        void done(File apk) {
            dismiss();
        }

        @Override
        void failed() {
            dismiss();
        }

        @Override
        void cancelled() {
            dismiss();
        }

        @Override
        void stalled() {
            dismiss();
            AppDialog.show(activity,
                    activity.getString(R.string.update_stalled),
                    activity.getString(R.string.update_stalled_body),
                    activity.getString(R.string.update_retry),
                    new AppDialog.Action() {
                        @Override
                        public void run() {
                            downloadAndInstall(activity, version, apkUrl);
                        }
                    },
                    activity.getString(R.string.update_later), null);
        }

        private void dismiss() {
            if (dialog == null) {
                return;
            }
            try {
                dialog.dismiss();
            } catch (Throwable ignored) {
            }
            dialog = null;
        }
    }

    /** "1.4 MB": what the card shows under the bar. */
    static String size(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) {
            return (bytes / 1024L) + " KB";
        }
        return bytes + " B";
    }

    /**
     * Fetches the release into the app cache, then hands it to the installer.
     *
     * <p>Three rules keep it honest. The newest published build is resolved one last time before
     * the first byte, so a tap can never fetch a build a newer release has already replaced. The
     * bytes go to a temporary name and only take the real name once the last one is in, so a
     * download cut short is never mistaken for a whole package. And a package that is already on
     * disk is never fetched again, which is what lets an update survive the trip to Android's
     * install-permission screen and go straight to the installer on the way back.
     */
    private static Job download(final Activity activity, final String version, final String apkUrl,
                                DownloadProgress progress) {
        if (activity == null || version == null || apkUrl == null
                || version.length() == 0 || apkUrl.length() == 0) {
            return null;
        }
        final Activity target = activity;
        File already = downloaded(activity, version);
        if (already != null) {
            install(target, already, apkUrl);
            return null;
        }
        final Job job = new Job();
        final DownloadProgress reporter = progress == null
                ? new CardProgress(activity, version, apkUrl) : progress;
        reporter.attach(job);
        reporter.begin();
        new Thread(new Runnable() {
            @Override
            public void run() {
                File part = null;
                final long[] lastByte = {System.currentTimeMillis()};
                final boolean[] finished = {false};
                Handler watchdog = new Handler(Looper.getMainLooper());
                Runnable tick = new Runnable() {
                    @Override
                    public void run() {
                        if (finished[0] || job.isCancelled()) {
                            return;
                        }
                        if (System.currentTimeMillis() - lastByte[0] >= STALL_MS) {
                            // Nothing arrived for 30 seconds: treat it as dead, not slow.
                            job.abort();
                            return;
                        }
                        watchdog.postDelayed(this, WATCHDOG_MS);
                    }
                };
                watchdog.postDelayed(tick, WATCHDOG_MS);
                try {
                    File dir = new File(target.getCacheDir(), "updates");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IOException("no cache directory");
                    }
                    String wanted = version;
                    String from = apkUrl;
                    String[] newest = newest(target);
                    // Only a build at least as new as the one asked for: a slower answer from
                    // the plain note must never pull the download back to an older release.
                    if (newest != null && newest[1].length() > 0
                            && atLeast(newest[0], version)) {
                        wanted = newest[0];
                        from = newest[1];
                    }
                    final File out = new File(dir, apkName(wanted));
                    if (looksComplete(out)) {
                        hand(target, out, from, wanted, reporter);
                        return;
                    }
                    // Nothing from an older build stays behind to be picked up later.
                    cleanCache(dir, out.getName());
                    part = new File(dir, out.getName() + ".part");
                    HttpURLConnection connection = open(from);
                    job.connection = connection;
                    job.part = part;
                    final int total = connection.getContentLength();
                    InputStream in = connection.getInputStream();
                    FileOutputStream fos = new FileOutputStream(part);
                    byte[] buffer = new byte[16384];
                    long done = 0L;
                    long lastReported = 0L;
                    int lastPercent = -1;
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        fos.write(buffer, 0, read);
                        done += read;
                        lastByte[0] = System.currentTimeMillis();
                        if (total > 0) {
                            int percent = (int) (done * 100L / total);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                report(target, reporter, percent, done, total);
                            }
                        } else if (done - lastReported >= 131072L) {
                            // No length from the server: the bar stays indeterminate and the
                            // byte counter is the only thing that moves.
                            lastReported = done;
                            report(target, reporter, -1, done, 0L);
                        }
                    }
                    fos.close();
                    in.close();
                    connection.disconnect();
                    job.part = null;
                    if (job.isCancelled()) {
                        throw new IOException("cancelled");
                    }
                    if (!part.renameTo(out) || !looksComplete(out)) {
                        throw new IOException("the download did not arrive whole");
                    }
                    // The update package counts towards this month's data, like any other download.
                    DataUsage.add(target, out.length(), true);
                    part = null;
                    hand(target, out, from, wanted, reporter);
                } catch (Throwable t) {
                    if (part != null && part.exists()) {
                        part.delete();
                    }
                    job.part = null;
                    final boolean wasCancelled = job.isCancelled();
                    final boolean wasStalled = job.isAborted() && !wasCancelled;
                    if (!wasCancelled) {
                        noteInstallFailure(target);
                    }
                    target.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (wasCancelled) {
                                // He stopped it on purpose: nothing to explain, no error.
                                reporter.cancelled();
                                return;
                            }
                            if (!alive(target)) {
                                return;
                            }
                            if (wasStalled) {
                                reporter.stalled();
                                return;
                            }
                            reporter.failed();
                            offerDownloadPage(target, apkUrl);
                        }
                    });
                } finally {
                    finished[0] = true;
                    watchdog.removeCallbacksAndMessages(null);
                }
            }
        }).start();
        return job;
    }

    /** One progress step, posted to the screen only if it is still there. */
    private static void report(final Activity target, final DownloadProgress reporter,
                               final int percent, final long done, final long total) {
        target.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!alive(target)) {
                    return;
                }
                reporter.update(percent, done, total);
            }
        });
    }

    /** The one place a finished download leaves for the installer. */
    private static void hand(final Activity target, final File out, final String url,
                             final String version, final DownloadProgress reporter) {
        target.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!alive(target)) {
                    // The screen went away while it downloaded: keep the file, install later.
                    rememberWaiting(target, version, url, out);
                    return;
                }
                reporter.done(out);
                if (target.isFinishing()) {
                    // He left before it finished: keep the file for his return.
                    rememberWaiting(target, version, url, out);
                    return;
                }
                install(target, out, url);
            }
        });
    }

    /** True while a screen can still be drawn on. */
    private static boolean alive(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        return Build.VERSION.SDK_INT < 17 || !activity.isDestroyed();
    }

    /** A file that can be trusted to be a whole package: the zip signature and a real size. */
    private static boolean looksComplete(File file) {
        if (file == null || !file.isFile() || file.length() < 20000L) {
            return false;
        }
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            return in.read() == 'P' && in.read() == 'K';
        } catch (Throwable t) {
            return false;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Deletes every download in the cache folder except the one about to be fetched. */
    private static void cleanCache(File dir, String keep) {
        try {
            File[] files = dir.listFiles();
            if (files == null) {
                return;
            }
            for (int i = 0; i < files.length; i++) {
                File file = files[i];
                if (file == null || keep.equals(file.getName())) {
                    continue;
                }
                if (file.getName().startsWith("dtu-portal-")) {
                    file.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** True when one version key is the same build or newer than another. */
    private static boolean atLeast(String candidate, String current) {
        if (candidate == null || candidate.length() == 0) {
            return false;
        }
        if (current == null || current.length() == 0) {
            return true;
        }
        int candidateBuild = keyBuild(candidate);
        int currentBuild = keyBuild(current);
        if (candidateBuild > 0 && currentBuild > 0 && candidateBuild != currentBuild) {
            return candidateBuild > currentBuild;
        }
        return compare(keyName(candidate), keyName(current)) >= 0;
    }

    /** The build number at the end of a version key, e.g. 33 for "1.4.10-33". */
    private static int keyBuild(String key) {
        int dash = key.lastIndexOf('-');
        return dash > 0 ? number(key.substring(dash + 1)) : 0;
    }

    /** The version name in front of the build number, e.g. "1.4.10" for "1.4.10-33". */
    private static String keyName(String key) {
        int dash = key.lastIndexOf('-');
        return dash > 0 ? key.substring(0, dash) : key;
    }

    /**
     * What is published right now, as {versionKey, apkUrl}: the latest release first, then the
     * plain note. Null when neither answers, and then the caller keeps what it already had.
     */
    private static String[] newest(Context context) {
        try {
            JSONObject release = fetch(LATEST);
            String url = assetUrl(release);
            if (url.length() > 0) {
                return new String[]{
                        versionKey(cleanVersion(release.optString("tag_name", "")),
                                assetBuild(release)), url};
            }
        } catch (Throwable ignored) {
        }
        String[] plain = plainRelease(context);
        return plain == null ? null : new String[]{plain[0], plain[1]};
    }

    /** The cache name of one build's download: letters, digits and dots only. */
    private static String apkName(String version) {
        StringBuilder name = new StringBuilder("dtu-portal-");
        for (int i = 0; i < version.length(); i++) {
            char c = version.charAt(i);
            name.append(Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_'
                    ? c : '_');
        }
        return name.append(".apk").toString();
    }

    /** The finished download for this build, when an earlier attempt already fetched it. */
    static File downloaded(Activity activity, String version) {
        if (activity == null || version == null || version.length() == 0) {
            return null;
        }
        File file = new File(new File(activity.getCacheDir(), "updates"), apkName(version));
        return looksComplete(file) ? file : null;
    }

    /** True when Android would let this app hand a package to its installer. */
    static boolean installAllowed(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 26) {
            return true;
        }
        try {
            return activity.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Asks for the install permission before a byte is fetched, and remembers the build so the
     * download starts by itself the moment he comes back from Android's screen.
     */
    static void askInstallPermission(Activity activity, String version, String apkUrl) {
        if (activity == null) {
            return;
        }
        rememberWaiting(activity, version, apkUrl, null);
        Toast.makeText(activity, R.string.update_install_permission, Toast.LENGTH_LONG).show();
        openInstallPermission(activity, apkUrl);
    }

    /**
     * Continues an update that was waiting on the install permission. Called when the screen
     * comes back: with the file already on disk it goes straight to the installer, and with
     * nothing on disk it starts the download it never began. Returns true when it acted.
     */
    static boolean resumeWaiting(Activity activity, DownloadProgress progress) {
        if (activity == null) {
            return false;
        }
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        String url = prefs.getString(KEY_WAIT_URL, "");
        if (url.length() == 0) {
            return false;
        }
        String path = prefs.getString(KEY_WAIT_FILE, "");
        if (path.length() > 0) {
            File apk = new File(path);
            if (!looksComplete(apk)) {
                // The cache was cleared while he was away: nothing left to install.
                clearWaiting(activity);
                return false;
            }
            if (!installAllowed(activity)) {
                return false;
            }
            install(activity, apk, url);
            return true;
        }
        String version = prefs.getString(KEY_WAIT_VERSION, "");
        if (version.length() == 0 || !installAllowed(activity)) {
            return false;
        }
        download(activity, version, url, progress);
        return true;
    }

    private static void rememberWaiting(Context context, String version, String url, File apk) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_WAIT_VERSION, version == null ? "" : version)
                .putString(KEY_WAIT_URL, url == null ? "" : url)
                .putString(KEY_WAIT_FILE, apk == null ? "" : apk.getAbsolutePath())
                .apply();
    }

    private static void clearWaiting(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_WAIT_VERSION)
                .remove(KEY_WAIT_URL)
                .remove(KEY_WAIT_FILE)
                .apply();
    }

    /** Android's own screen where installs from this app are allowed. */
    private static void openInstallPermission(Activity activity, String apkUrl) {
        try {
            AppLock.beginExternalTrip();
            activity.startActivity(new Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
        } catch (Throwable t) {
            // The screen never opened, so the next real exit must still lock.
            AppLock.cancelExternalTrip();
            offerDownloadPage(activity, apkUrl);
        }
    }

    /** Last resort when the app cannot download or hand the file to the installer. */
    private static void offerDownloadPage(final Activity activity, final String apkUrl) {
        offerDownloadPage(activity, apkUrl, R.string.update_failed_body);
    }

    /** The same dialog, saying what actually went wrong instead of one line for every cause. */
    private static void offerDownloadPage(final Activity activity, final String apkUrl,
                                          final int bodyRes) {
        AppDialog.show(activity,
                activity.getString(R.string.update_failed_title),
                activity.getString(bodyRes),
                activity.getString(R.string.update_open_page),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        try {
                            // The site, not the release page: it is where the install steps and
                            // the download button live, and it stays right across versions.
                            Intent browser = new Intent(Intent.ACTION_VIEW,
                                    Uri.parse(activity.getString(R.string.website_url)));
                            activity.startActivity(browser);
                        } catch (Throwable ignored) {
                            toast(activity, R.string.update_failed);
                        }
                    }
                },
                activity.getString(R.string.update_later), null);
    }

    /** Download a release the user chose in the settings screen, then hand it to the installer. */
    public static Job downloadAndInstall(Activity activity, String version, String apkUrl) {
        return download(activity, version, apkUrl, null);
    }

    /** The same download, drawn by the screen that asked for it. */
    static Job downloadAndInstall(Activity activity, String version, String apkUrl,
                                  DownloadProgress progress) {
        return download(activity, version, apkUrl, progress);
    }

    /**
     * Hands the downloaded APK to the system installer. Never installs anything itself.
     *
     * <p>When Android has not been told yet that this app may install packages, the file is kept
     * and remembered and the permission screen opens; coming back continues from the file
     * instead of fetching it again.
     */
    static void install(final Activity activity, final File apk, final String apkUrl) {
        if (activity == null || apk == null || !apk.isFile()) {
            return;
        }
        final String known = expectedDigest(activity, apk, apkUrl);
        if (known.length() > 0) {
            handOff(activity, apk, apkUrl, known);
            return;
        }
        // Nothing on this phone knows the hash: ask the release once, off the screen thread, so a
        // slow answer cannot freeze the app. If the answer never comes, the signature rule below
        // still decides, exactly as Android would.
        new Thread(new Runnable() {
            @Override
            public void run() {
                String published = publishedDigest(activity, apk);
                if (published.length() > 0) {
                    // The build comes from the package itself, never from its name or the record.
                    rememberDigest(activity, archiveVersionCode(activity, apk), published);
                }
                final String answer = published;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!alive(activity)) {
                            rememberWaiting(activity, "", apkUrl, apk);
                            return;
                        }
                        handOff(activity, apk, apkUrl, answer);
                    }
                });
            }
        }, "dtu-digest").start();
    }

    /**
     * The decision itself, on the screen thread. A hash that is known and does not match is the
     * only reason a downloaded package is thrown away; a hash nobody published is not.
     */
    private static void handOff(Activity activity, File apk, String apkUrl, String expected) {
        boolean digestMissed = false;
        if (expected.length() > 0) {
            String actual = sha256(apk);
            if (actual.length() == 0 || !actual.equalsIgnoreCase(expected)) {
                // A hash that does not match is worth remembering, not worth refusing: a package
                // signed with this app's own key is safe to install even when the record is stale.
                digestMissed = true;
                noteInstallFailure(activity, "digest");
            }
        }
        if (!readableApk(activity, apk)) {
            // The bytes never arrived properly: say that, and point him at the site again.
            deleteQuietly(apk);
            clearWaiting(activity);
            noteInstallFailure(activity, "file");
            Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_LONG).show();
            offerDownloadPage(activity, apkUrl, R.string.update_failed_file_body);
            return;
        }
        if (!signedWithAppKey(activity, apk)) {
            // Right signature or nothing: a file signed by another key never reaches the installer.
            deleteQuietly(apk);
            clearWaiting(activity);
            noteInstallFailure(activity, digestMissed ? "digest+signature" : "signature");
            AppDialog.show(activity,
                    activity.getString(R.string.update_signature_bad_title),
                    activity.getString(digestMissed
                            ? R.string.update_failed_digest_body
                            : R.string.update_signature_bad_body),
                    activity.getString(R.string.update_open_page),
                    new AppDialog.Action() {
                        @Override
                        public void run() {
                            try {
                                activity.startActivity(new Intent(Intent.ACTION_VIEW,
                                        Uri.parse(activity.getString(R.string.website_url))));
                            } catch (Throwable ignored) {
                                toast(activity, R.string.update_failed);
                            }
                        }
                    },
                    activity.getString(R.string.update_later), null);
            return;
        }
        if (!installAllowed(activity)) {
            rememberWaiting(activity, "", apkUrl, apk);
            Toast.makeText(activity, R.string.update_install_permission, Toast.LENGTH_LONG).show();
            openInstallPermission(activity, apkUrl);
            return;
        }
        clearWaiting(activity);
        Uri uri = Uri.parse("content://" + UpdateFileProvider.AUTHORITY + "/" + apk.getName());
        // The installer first, and the plain "open this package" intent as the second try: some
        // phones answer one and not the other.
        Intent installer = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        installer.setDataAndType(uri, "application/vnd.android.package-archive");
        installer.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (launch(activity, installer)) {
            markLaunched(activity, apk);
            return;
        }
        Intent viewer = new Intent(Intent.ACTION_VIEW);
        viewer.setDataAndType(uri, "application/vnd.android.package-archive");
        viewer.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (launch(activity, viewer)) {
            markLaunched(activity, apk);
            return;
        }
        // The file stays: a second attempt must not download it again.
        noteInstallFailure(activity, "installer");
        Toast.makeText(activity, R.string.update_install_blocked, Toast.LENGTH_LONG).show();
        offerDownloadPage(activity, apkUrl, R.string.update_failed_installer_body);
    }

    private static boolean launch(Activity activity, Intent intent) {
        try {
            if (activity.getPackageManager() == null
                    || activity.getPackageManager().queryIntentActivities(intent, 0).isEmpty()) {
                return false;
            }
            activity.startActivity(intent);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void markLaunched(Context context, File apk) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAUNCHED_FILE, apk.getAbsolutePath()).apply();
    }

    /**
     * Clears what the installer no longer needs: the package it was handed once he is back from
     * it, and every leftover download from an earlier attempt. Runs on the way back to the
     * screen and at every app start, so no APK stays on the phone.
     */
    static void settleDownloads(Context context) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String launched = prefs.getString(KEY_LAUNCHED_FILE, "");
        if (launched.length() > 0) {
            deleteQuietly(new File(launched));
            prefs.edit().remove(KEY_LAUNCHED_FILE).apply();
        }
        clearDownloads(context);
    }

    /**
     * Deletes every package this app downloaded. The one an update is still waiting to install
     * is kept: that file is live state, not a leftover, and it is removed the moment the
     * installer has it.
     */
    static void clearDownloads(Context context) {
        if (context == null) {
            return;
        }
        try {
            String keep = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_WAIT_FILE, "");
            File[] files = new File(context.getCacheDir(), "updates").listFiles();
            if (files == null) {
                return;
            }
            for (int i = 0; i < files.length; i++) {
                File file = files[i];
                if (file == null || !file.getName().startsWith("dtu-portal-")
                        || file.getAbsolutePath().equals(keep)) {
                    continue;
                }
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists()) {
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Fallback that never touches the GitHub API: a small version.txt in the repository,
     * read over the raw host. Lines: versionCode=, tag=, apk=, SUMMARY_AR:, SUMMARY_EN:.
     * Returns {versionKey, apkUrl, summary} or null when it says nothing newer.
     */
    private static String[] plainRelease(Context app) {
        // The release's own copy is published in the same step as the build it names, so it is
        // read first; the repository copy stays as the second answer for older releases.
        String[] fromRelease = plainRelease(app, PLAIN_VERSION_LATEST);
        return fromRelease != null ? fromRelease : plainRelease(app, PLAIN_VERSION);
    }

    private static String[] plainRelease(Context app, String source) {
        try {
            HttpURLConnection connection = openText(source);
            InputStream in = connection.getInputStream();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) > 0) {
                body.write(buffer, 0, read);
            }
            in.close();
            connection.disconnect();
            String text = new String(body.toByteArray(), "UTF-8").replace("\r", "");
            String tag = "";
            String apk = "";
            String build = "";
            String sha = "";
            String summaryAr = "";
            String summaryEn = "";
            String[] lines = text.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                String lower = line.toLowerCase(java.util.Locale.US);
                if (lower.startsWith("versioncode=")) {
                    build = line.substring(12).trim();
                } else if (lower.startsWith("tag=")) {
                    tag = line.substring(4).trim();
                } else if (lower.startsWith("apk=")) {
                    apk = line.substring(4).trim();
                } else if (lower.startsWith("summary_ar:")) {
                    summaryAr = line.substring(11).trim();
                } else if (lower.startsWith("summary_en:")) {
                    summaryEn = line.substring(11).trim();
                } else if (lower.startsWith("sha256=") || lower.startsWith("sha256:")
                        || lower.startsWith("digest=") || lower.startsWith("digest:")) {
                    int cut = line.indexOf('=') >= 0 ? line.indexOf('=') : line.indexOf(':');
                    sha = line.substring(cut + 1).trim();
                }
            }
            int number = number(build);
            if (number <= 0 || tag.length() == 0 || apk.length() == 0) {
                return null;
            }
            if (number <= installedVersionCode(app)) {
                return null;
            }
            boolean wantsArabic = "ar".equals(LocaleManager.getLanguage(app));
            String summary = wantsArabic ? summaryAr : summaryEn;
            if (summary.length() == 0) {
                summary = wantsArabic ? summaryEn : summaryAr;
            }
            if (summary.length() > SUMMARY_LIMIT) {
                summary = summary.substring(0, SUMMARY_LIMIT).trim();
            }
            String url = "https://github.com/net4eg/dtu-portal/releases/download/"
                    + tag + "/" + apk;
            return new String[]{versionKey(tag, number), url, summary, String.valueOf(number), sha};
        } catch (Throwable t) {
            return null;
        }
    }

    private static JSONObject fetch(String url) throws Exception {
        HttpURLConnection connection = open(url);
        InputStream in = connection.getInputStream();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) > 0) {
            body.write(buffer, 0, read);
        }
        in.close();
        connection.disconnect();
        return new JSONObject(new String(body.toByteArray(), "UTF-8"));
    }

    /** A plain file over the public web: no API accept header, redirects followed. */
    private static HttpURLConnection openText(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "*/*");
        connection.setRequestProperty("User-Agent", "DTU-Portal-Android");
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) {
            connection.disconnect();
            throw new IOException("HTTP " + code);
        }
        return connection;
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "DTU-Portal-Android");
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) {
            connection.disconnect();
            throw new IOException("HTTP " + code);
        }
        return connection;
    }

    /**
     * Build number carried in an asset name, e.g. dtu-portal-1.1-5.apk gives 5. Zero when the
     * name carries none, and then the tag comparison decides, as it always did.
     */
    private static int buildNumber(String assetName) {
        if (assetName == null) {
            return 0;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("-(\\d+)\\.apk$", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(assetName.trim());
        return m.find() ? number(m.group(1)) : 0;
    }

    /** "v1.1.6": the version name, with the build number appended when it is not already there. */
    public static String displayVersion(Context context) {
        String name = installedVersion(context);
        int build = installedVersionCode(context);
        if (name.length() == 0) {
            return "";
        }
        boolean complete = name.split("\\.").length >= 3;
        if (build > 0 && !complete && !name.endsWith("." + build)) {
            return "v" + name + "." + build;
        }
        return "v" + name;
    }

    /** "1.1-6" or "1.1" or "1.1.6" all become "v1.1.6" / "v1.1" for display. */
    static String prettyVersion(String key) {
        if (key == null) {
            return "";
        }
        String value = key.trim();
        if (value.length() == 0) {
            return "";
        }
        if (value.startsWith("v")) {
            return value;
        }
        int dash = value.indexOf('-');
        if (dash > 0) {
            // The part after the dash is the build number, not a fourth version component:
            // "1.5.5-40" is v1.5.5, the same name the About screen shows.
            return "v" + value.substring(0, dash);
        }
        return "v" + value;
    }

    /** The tag-shaped part of a version name, so 1.1.6 compares as 1.1. */
    static String tagShape(String version) {
        if (version == null) {
            return "";
        }
        String[] parts = version.split("\\.");
        if (parts.length <= 2) {
            return version;
        }
        return parts[0] + "." + parts[1];
    }

    private static int installedVersionCode(Context context) {
        try {
            PackageInfo info =
                    context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** The numbered APK asset when there is one, otherwise the plain one. */
    private static JSONObject apkAsset(JSONObject release) {
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) {
            return null;
        }
        JSONObject numbered = null;
        JSONObject named = null;
        JSONObject any = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "");
            String url = asset.optString("browser_download_url", "");
            if (!name.toLowerCase().endsWith(".apk") || url.length() == 0) {
                continue;
            }
            if (numbered == null && buildNumber(name) > 0) {
                numbered = asset;
            }
            if (named == null && name.toLowerCase().startsWith("dtu-portal")) {
                named = asset;
            }
            if (any == null) {
                any = asset;
            }
        }
        return numbered != null ? numbered : (named != null ? named : any);
    }

    private static int assetBuild(JSONObject release) {
        JSONObject asset = apkAsset(release);
        return asset == null ? 0 : buildNumber(asset.optString("name", ""));
    }

    /** What the app remembers about a version: the tag, plus the build number when it has one. */
    private static String versionKey(String tag, int build) {
        return build > 0 ? tag + "-" + build : tag;
    }

    /**
     * The download for the very asset whose name gave the build number, so the file the app
     * fetches is always the one it compared. Both decisions live in apkAsset().
     */
    private static String assetUrl(JSONObject release) {
        JSONObject asset = apkAsset(release);
        return asset == null ? "" : asset.optString("browser_download_url", "");
    }

    /**
     * The one-line change summary carried by the release notes. The release body holds
     * "SUMMARY_AR: ..." and "SUMMARY_EN: ..." lines; the app shows the one matching its
     * language and falls back to the other, then to nothing.
     */
    static String summary(String body, Context context) {
        return summary(body, "ar".equals(LocaleManager.getLanguage(context)), true);
    }

    private static String summary(String body, boolean wantsArabic, boolean useFallback) {
        if (body == null) {
            return "";
        }
        String arabic = "";
        String english = "";
        String[] lines = body.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            String lower = line.toLowerCase(java.util.Locale.US);
            if (lower.startsWith("summary_ar:")) {
                if (arabic.length() == 0) {
                    arabic = line.substring(11).trim();
                }
            } else if (lower.startsWith("summary_en:")) {
                if (english.length() == 0) {
                    english = line.substring(11).trim();
                }
            }
        }
        String picked = wantsArabic ? arabic : english;
        if (useFallback && picked.length() == 0) {
            picked = wantsArabic ? english : arabic;
        }
        if (picked.length() > SUMMARY_LIMIT) {
            picked = picked.substring(0, SUMMARY_LIMIT).trim();
        }
        return picked;
    }

    /** The summary stored by the last background check, or "" when the notes had none. */
    static String pendingSummary(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PENDING_SUMMARY, "");
    }

    private static String notes(String body) {
        if (body == null) {
            return "";
        }
        String text = body.replace("\r", "").trim();
        if (text.length() > NOTES_LIMIT) {
            text = text.substring(0, NOTES_LIMIT).trim() + "...";
        }
        return text;
    }

    private static String cleanVersion(String tag) {
        String value = tag == null ? "" : tag.trim();
        while (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.') {
                out.append(c);
            } else {
                break;
            }
        }
        return out.toString();
    }

    private static int compare(String a, String b) {
        String[] left = a.split("\\.");
        String[] right = (b == null ? "" : b).split("\\.");
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int l = i < left.length ? number(left[i]) : 0;
            int r = i < right.length ? number(right[i]) : 0;
            if (l != r) {
                return l > r ? 1 : -1;
            }
        }
        return 0;
    }

    private static int number(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return 0;
        }
    }

    private static String installedVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private static void report(final Activity activity, final Listener listener,
                               final int status, final String version) {
        report(activity, listener, status, version, "");
    }

    private static void report(final Activity activity, final Listener listener,
                               final int status, final String version, final String url) {
        if (listener == null || activity == null || !alive(activity)) {
            // Nothing to answer, or the screen that asked has gone: never touch its views.
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                listener.onResult(status, version, url);
            }
        });
    }

    /** Local calendar day, so "once a day" follows the phone, not a server. */
    private static String dayStamp() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        return String.format(java.util.Locale.US, "%04d%02d%02d",
                now.get(java.util.Calendar.YEAR),
                now.get(java.util.Calendar.MONTH) + 1,
                now.get(java.util.Calendar.DAY_OF_MONTH));
    }

    private static void toast(final Activity activity, final int messageRes) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(activity, messageRes, Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Result of a silent background check. Both calls arrive on the UI thread. */
    public interface BackgroundResult {
        /** A newer release exists and the user has not said "later" to it. */
        void onUpdate(String version, String apkUrl);

        /** Always called once, whether or not an update was found. */
        void onDone();
    }

    /**
     * Silent check used by the background job and by the foreground nudge. It stores the
     * found version so the prompt can be shown whenever the app is next in front, and it
     * never shows anything by itself. Every failure is swallowed.
     */
    public static void checkInBackground(Context context, final BackgroundResult callback) {
        final Context app = context.getApplicationContext();
        if (REPO.length() == 0) {
            finish(callback);
            return;
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_LAST_BG, System.currentTimeMillis()).apply();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String foundVersion = "";
                String foundUrl = "";
                boolean apiOk = false;
                try {
                    JSONObject release = fetch(LATEST);
                    apiOk = true;
                    String latest = cleanVersion(release.optString("tag_name", ""));
                    String installed = installedVersion(app);
                    int build = assetBuild(release);
                    String key = versionKey(latest, build);
                    noteGate(app, build, key, assetUrl(release), release.optString("body", ""),
                            digest(release));
                    boolean newer = build > 0
                            ? build > installedVersionCode(app)
                            : (latest.length() > 0
                                    && compare(latest, tagShape(installed)) > 0);
                    if (newer) {
                        final String summary = summary(release.optString("body", ""), app);
                        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        String url = assetUrl(release);
                        if (url.length() > 0) {
                            prefs.edit()
                                    .putString(KEY_PENDING_VERSION, key)
                                    .putString(KEY_PENDING_URL, url)
                                    .putString(KEY_PENDING_SUMMARY, summary)
                                    .putString(KEY_PENDING_DIGEST, digest(release))
                                    .apply();
                            foundVersion = key;
                            foundUrl = url;
                        }
                    }
                } catch (Throwable ignored) {
                    noteGateFailure(app);
                    foundVersion = "";
                    foundUrl = "";
                }
                if (foundVersion.length() == 0) {
                    String[] plain = plainRelease(app);
                    if (plain != null) {
                        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        prefs.edit()
                                .putString(KEY_PENDING_VERSION, plain[0])
                                .putString(KEY_PENDING_URL, plain[1])
                                .putString(KEY_PENDING_SUMMARY, plain[2])
                                .apply();
                        foundVersion = plain[0];
                        foundUrl = plain[1];
                    }
                }
                final String version = foundVersion;
                final String url = foundUrl;
                if (version.length() > 0) {
                    noteSuccess(app);
                    announce(app, null, version, installedVersion(app),
                            pendingSummary(app), url);
                } else if (apiOk) {
                    // The check worked and there is simply nothing newer.
                    noteSuccess(app);
                    clearPending(app);
                    clearUpdateNotice(app);
                } else {
                    noteFailure(app);
                }
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (callback == null) {
                            return;
                        }
                        if (version.length() > 0) {
                            callback.onUpdate(version, url);
                        }
                        callback.onDone();
                    }
                });
            }
        }).start();
    }

    /** True when a check is due: the 20-minute gate, or a retry after a failure. */
    public static boolean backgroundCheckDue(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long retryAt = prefs.getLong(KEY_RETRY_AT, 0L);
        if (retryAt > 0L && now >= retryAt) {
            return true;
        }
        return now - prefs.getLong(KEY_LAST_BG, 0L) >= BG_INTERVAL_MS;
    }

    /** A check that failed is retried in fifteen minutes, at most three times. */
    private static void noteFailure(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int fails = prefs.getInt(KEY_FAILS, 0);
        if (fails >= MAX_RETRIES) {
            prefs.edit().remove(KEY_RETRY_AT).apply();
            return;
        }
        prefs.edit()
                .putInt(KEY_FAILS, fails + 1)
                .putLong(KEY_RETRY_AT, System.currentTimeMillis() + RETRY_MS)
                .apply();
    }

    private static void noteSuccess(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_FAILS)
                .remove(KEY_RETRY_AT)
                .apply();
    }

    /** Records what a successful check saw. The forced-update gate reads only this. */
    private static void noteGate(Context context, int build, String version, String url, String body,
                                 String sha) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean forced = forceRequested(body);
        int installed = installedVersionCode(context);
        // The clock belongs to the first mandatory release he was behind on: a newer release
        // appearing while he is still counting must not hand him another day.
        MandatoryGrace.State grace = MandatoryGrace.after(installed, build, forced,
                prefs.getInt(KEY_FORCE_BUILD, 0), prefs.getLong(KEY_FORCE_FIRST_SEEN, 0L),
                System.currentTimeMillis());
        SharedPreferences.Editor edit = prefs.edit()
                .putInt(KEY_GATE_BUILD, build)
                .putString(KEY_GATE_VERSION, version == null ? "" : version)
                .putString(KEY_GATE_URL, url == null ? "" : url)
                .putString(KEY_GATE_DIGEST, sha == null ? "" : sha)
                .putString(KEY_GATE_SUMMARY_AR, summary(body, true, false))
                .putString(KEY_GATE_SUMMARY_EN, summary(body, false, false))
                .putBoolean(KEY_GATE_FORCED, grace.forced)
                .putBoolean(KEY_GATE_OK, true);
        if (grace.build > 0) {
            edit.putInt(KEY_FORCE_BUILD, grace.build).putLong(KEY_FORCE_FIRST_SEEN,
                    grace.firstSeenMs);
        } else {
            edit.remove(KEY_FORCE_BUILD).remove(KEY_FORCE_FIRST_SEEN);
        }
        edit.apply();
        rememberDigest(context, build, sha);
        if (grace.startsNow) {
            warnMandatoryOnce(context, version, body);
        }
    }

    /**
     * The same gate record, written from the plain file. That file names the build and the
     * download but says nothing about whether the release is mandatory, so a release this phone
     * already knows to be mandatory keeps its forced flag and its 24 hours; only a build that is
     * no longer ahead clears them. The hash is dropped whenever the download changes, so the
     * installer is never handed bytes checked against a different file.
     */
    private static void notePlainGate(Context context, String[] plain) {
        if (context == null || plain == null || plain.length < 3) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int build = plain.length > 3 ? number(plain[3]) : 0;
        if (build <= 0) {
            build = buildNumberOfKey(plain[0]);
        }
        String url = plain[1] == null ? "" : plain[1];
        boolean ahead = build > 0 && build > installedVersionCode(context);
        boolean sameDownload = url.equals(prefs.getString(KEY_GATE_URL, ""));
        int pendingBuild = prefs.getInt(KEY_FORCE_BUILD, 0);
        // The plain file says nothing about mandatory, so it must not end a countdown that is
        // still running: only a build he has actually installed does that.
        boolean countdownOver = pendingBuild <= 0
                || installedVersionCode(context) >= pendingBuild;
        SharedPreferences.Editor edit = prefs.edit()
                .putInt(KEY_GATE_BUILD, build)
                .putString(KEY_GATE_VERSION, plain[0])
                .putString(KEY_GATE_URL, url)
                .putString(KEY_GATE_SUMMARY_AR, plain[2] == null ? "" : plain[2])
                .putString(KEY_GATE_SUMMARY_EN, plain[2] == null ? "" : plain[2])
                .putBoolean(KEY_GATE_OK, true);
        // The plain file now carries its own hash. When it does not, the gate keeps what it knew:
        // a different asset name is not a different file, and an empty hash must not lock the
        // installer out of a package that is correct.
        String plainSha = plain.length > 4 && plain[4] != null ? plain[4].trim() : "";
        if (plainSha.length() > 0) {
            edit.putString(KEY_GATE_DIGEST, plainSha);
        } else if (!sameDownload) {
            edit.remove(KEY_GATE_DIGEST);
        }
        if (!ahead) {
            if (countdownOver) {
                edit.putBoolean(KEY_GATE_FORCED, false)
                        .remove(KEY_FORCE_BUILD)
                        .remove(KEY_FORCE_FIRST_SEEN);
            }
        }
        edit.apply();
        rememberDigest(context, build, plainSha);
    }

    /** "1.5.6-41" back to 41. */
    private static int buildNumberOfKey(String key) {
        if (key == null) {
            return 0;
        }
        int dash = key.lastIndexOf('-');
        return dash < 0 || dash == key.length() - 1 ? 0 : number(key.substring(dash + 1).trim());
    }

    /** The moment this phone first saw the mandatory release, or 0 when none is pending. */
    private static long mandatoryFirstSeen(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_FORCE_FIRST_SEEN, 0L);
    }

    /** True while a mandatory release is known and the 24 hours have not run out yet. */
    public static boolean mandatoryWindowActive(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_GATE_OK, false) || !prefs.getBoolean(KEY_GATE_FORCED, false)) {
            return false;
        }
        if (prefs.getInt(KEY_GATE_BUILD, 0) <= installedVersionCode(context)) {
            return false;
        }
        long firstSeen = prefs.getLong(KEY_FORCE_FIRST_SEEN, 0L);
        return MandatoryGrace.active(firstSeen, System.currentTimeMillis());
    }

    /** How long is left of the mandatory window, in milliseconds. */
    public static long mandatoryRemainingMs(Context context) {
        return MandatoryGrace.remaining(mandatoryFirstSeen(context), System.currentTimeMillis());
    }

    /** "23 ساعة" / "45 دقيقة": how long he still has, in his own language. */
    static String remainingText(Context context, long ms) {
        long minutes = Math.max(1L, (ms + 59999L) / 60000L);
        if (minutes >= 60L) {
            return context.getResources().getQuantityString(R.plurals.force_hours,
                    (int) (minutes / 60L), (int) (minutes / 60L));
        }
        return context.getResources().getQuantityString(R.plurals.force_minutes,
                (int) minutes, (int) minutes);
    }

    /** The notice on every app open during the 24 hours. Once per run, not once per screen. */
    private static int warnedBuild;

    public static void warnMandatory(final Activity activity) {
        if (activity == null || !mandatoryWindowActive(activity)) {
            return;
        }
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final int build = prefs.getInt(KEY_GATE_BUILD, 0);
        if (warnedBuild == build) {
            return;
        }
        warnedBuild = build;
        String left = remainingText(activity, mandatoryRemainingMs(activity));
        AppDialog.show(activity,
                activity.getString(R.string.force_window_title),
                activity.getString(R.string.force_window_body, left),
                activity.getString(R.string.force_window_now),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        showUpdateFlow(activity);
                    }
                },
                activity.getString(R.string.force_window_later), null);
    }

    /** One notification and one row in the app's list, the moment the 24 hours begin. */
    private static void warnMandatoryOnce(Context context, String version, String body) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int build = prefs.getInt(KEY_GATE_BUILD, 0);
            if (prefs.getInt(KEY_FORCE_NOTIFIED, 0) == build) {
                return;
            }
            prefs.edit().putInt(KEY_FORCE_NOTIFIED, build).apply();
            UpdateNotifier.mandatory(context, version);
        } catch (Throwable ignored) {
            // A warning that cannot be posted must not break the check that found the release.
        }
    }

    /**
     * True when the release itself asks for a forced update. He writes one line in the release
     * notes ("force=1"), so publishing a normal build never locks anyone out by itself.
     */
    static boolean forceRequested(String body) {
        if (body == null || body.length() == 0) {
            return false;
        }
        String[] lines = body.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim().toLowerCase(java.util.Locale.US);
            if (line.startsWith("force=") || line.startsWith("force:")) {
                String value = line.substring(6).trim();
                return "1".equals(value) || "true".equals(value) || "yes".equals(value);
            }
        }
        return false;
    }

    /** The sha256 GitHub publishes for the release asset, bare, or "" when it is not there. */
    private static String digest(JSONObject release) {
        try {
            JSONObject asset = apkAsset(release);
            if (asset == null) {
                return "";
            }
            String value = asset.optString("digest", "");
            if (value == null) {
                return "";
            }
            value = value.trim().toLowerCase(java.util.Locale.US);
            if (value.startsWith("sha256:")) {
                value = value.substring(7);
            }
            return value.length() == 64 ? value : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** The hash published for this exact download, from whichever check named it. */
    /**
     * The published hash for this package. It is kept by build number, so the two names one APK
     * can carry (dtu-portal-1.7.1.apk and dtu-portal-1.7.1-75.apk) can never disagree, and the
     * gate's own record is still read for a phone that saw the release before this change.
     */
    private static String expectedDigest(Context context, File apk, String url) {
        if (context == null) {
            return "";
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int build = archiveVersionCode(context, apk);
        if (build <= 0) {
            build = buildNumber(url == null ? "" : url);
        }
        if (build <= 0) {
            build = prefs.getInt(KEY_GATE_BUILD, 0);
        }
        if (build > 0) {
            String byBuild = prefs.getString(DIGEST_PREFIX + build, "");
            if (byBuild != null && byBuild.length() > 0) {
                return byBuild;
            }
        }
        // The same release under another asset name is the same file: compare the folder the
        // download lives in, not the whole URL.
        if (sameRelease(url, prefs.getString(KEY_GATE_URL, ""))) {
            String value = prefs.getString(KEY_GATE_DIGEST, "");
            if (value != null && value.length() > 0) {
                return value;
            }
        }
        if (url != null && url.equals(prefs.getString(KEY_PENDING_URL, ""))) {
            return prefs.getString(KEY_PENDING_DIGEST, "");
        }
        return "";
    }

    /** The versionCode inside the downloaded package itself, or 0 when it cannot be read. */
    private static int archiveVersionCode(Context context, File apk) {
        if (context == null || apk == null || !apk.isFile()) {
            return 0;
        }
        try {
            android.content.pm.PackageInfo info = context.getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            return info == null ? 0 : info.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Two download URLs that differ only in the asset name are the same release. */
    private static boolean sameRelease(String a, String b) {
        if (a == null || b == null || a.length() == 0 || b.length() == 0) {
            return false;
        }
        int cutA = a.lastIndexOf('/');
        int cutB = b.lastIndexOf('/');
        if (cutA <= 0 || cutB <= 0) {
            return false;
        }
        return a.substring(0, cutA).equals(b.substring(0, cutB));
    }

    /** Keeps one build's published hash, whichever asset name it arrived under. */
    private static void rememberDigest(Context context, int build, String sha) {
        if (context == null || build <= 0 || sha == null || sha.length() == 0) {
            return;
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(DIGEST_PREFIX + build, sha.trim().toLowerCase(java.util.Locale.US))
                .apply();
    }

    /**
     * The hash the release publishes for this exact package, asked once when the phone does not
     * know it. An unreachable release answers nothing, and nothing is not a reason to refuse.
     */
    private static String publishedDigest(Context context, File apk) {
        if (context == null || apk == null || !apk.isFile()) {
            return "";
        }
        try {
            String mine = sha256(apk);
            if (mine.length() == 0) {
                return "";
            }
            JSONObject release = fetch(LATEST);
            JSONArray assets = release == null ? null : release.optJSONArray("assets");
            if (assets == null) {
                return "";
            }
            String named = "";
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) {
                    continue;
                }
                String name = asset.optString("name", "");
                if (!name.toLowerCase().endsWith(".apk")) {
                    continue;
                }
                String value = asset.optString("digest", "");
                if (value == null || value.length() == 0) {
                    continue;
                }
                if (value.toLowerCase(java.util.Locale.US).startsWith("sha256:")) {
                    value = value.substring(7);
                }
                value = value.trim().toLowerCase(java.util.Locale.US);
                if (name.equalsIgnoreCase(apk.getName())) {
                    named = value;
                }
                if (value.equalsIgnoreCase(mine)) {
                    // The bytes on this phone are one of the published packages: that is the answer.
                    return value;
                }
            }
            return named;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * True when the package is the one that was published. A phone that never saw a hash (an older
     * release, or an offline check) is not blocked: the installer still refuses a different key.
     */
    /**
     * The certificate this app is published under, kept as a last resort for phones that will
     * not report their own signer.
     */
    private static final String APP_CERT_SHA256 =
            "e25e94090edad004d8d379d142ff53483f8dc44b5663d5551657823eccf90fb0";

    /**
     * True when the downloaded file is an APK of this very app, signed with the same certificate
     * the installed app carries. That is the rule Android itself enforces, so a build signed with
     * another key (a test build with its own key, for instance) still updates itself correctly.
     */
    private static boolean signedWithAppKey(Context context, File apk) {
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            android.content.pm.PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    android.content.pm.PackageManager.GET_SIGNATURES
                            | android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            if (archive == null) {
                return false;
            }
            // It has to be this app, not any APK that happens to be signed with the same key.
            if (archive.packageName == null
                    || !archive.packageName.equals(context.getPackageName())) {
                return false;
            }
            java.util.List<String> archiveSigners = signersOf(archive);
            if (archiveSigners.isEmpty()) {
                return false;
            }
            android.content.pm.PackageInfo installed = pm.getPackageInfo(context.getPackageName(),
                    android.content.pm.PackageManager.GET_SIGNATURES
                            | android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            java.util.List<String> installedSigners =
                    installed == null ? new java.util.ArrayList<String>() : signersOf(installed);
            if (!installedSigners.isEmpty()) {
                // Every certificate that signed the download has to be one this app is signed
                // with. That list holds the current certificate, and after a key rotation the
                // ones before it, so a rotation does not block the update.
                for (String signer : archiveSigners) {
                    if (!hasSigner(installedSigners, signer)) {
                        return false;
                    }
                }
                return true;
            }
            // A phone that will not report its own signer: the published certificate is the rule.
            for (String signer : archiveSigners) {
                if (APP_CERT_SHA256.equalsIgnoreCase(signer)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            // Anything unreadable is treated as unsigned, which is the safe answer.
            return false;
        }
    }

    private static boolean hasSigner(java.util.List<String> signers, String wanted) {
        for (String signer : signers) {
            if (signer.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    /** True when the file is a readable APK at all, before any question about its key. */
    private static boolean readableApk(Context context, File apk) {
        try {
            return context.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(),
                    android.content.pm.PackageManager.GET_SIGNATURES
                            | android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Every certificate that signed this package, oldest first after a key rotation. */
    private static java.util.List<String> signersOf(android.content.pm.PackageInfo info) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        try {
            android.content.pm.Signature[] signers = null;
            if (android.os.Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
                // Several signers is one shape, a rotated key is another: ask for the right list.
                signers = info.signingInfo.hasMultipleSigners()
                        ? info.signingInfo.getApkContentsSigners()
                        : info.signingInfo.getSigningCertificateHistory();
            }
            if ((signers == null || signers.length == 0) && info.signatures != null) {
                signers = info.signatures;
            }
            if (signers == null) {
                return out;
            }
            for (android.content.pm.Signature signer : signers) {
                if (signer == null) {
                    continue;
                }
                java.security.MessageDigest digest =
                        java.security.MessageDigest.getInstance("SHA-256");
                byte[] hash = digest.digest(signer.toByteArray());
                StringBuilder hex = new StringBuilder(hash.length * 2);
                for (byte b : hash) {
                    String part = Integer.toHexString(b & 0xff);
                    if (part.length() == 1) {
                        hex.append('0');
                    }
                    hex.append(part);
                }
                out.add(hex.toString());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean matchesPublishedDigest(Context context, File file, String url) {
        String expected = expectedDigest(context, file, url);
        if (expected.length() == 0) {
            // Nothing published to compare against: not verified is not the same as wrong, and the
            // installer still refuses a package signed by another key.
            return true;
        }
        String actual = sha256(file);
        return actual.length() > 0 && actual.equalsIgnoreCase(expected);
    }

    private static String sha256(File file) {
        java.io.FileInputStream in = null;
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
            in = new java.io.FileInputStream(file);
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            byte[] bytes = digest.digest();
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (int i = 0; i < bytes.length; i++) {
                int value = bytes[i] & 0xff;
                if (value < 16) {
                    hex.append('0');
                }
                hex.append(Integer.toHexString(value));
            }
            return hex.toString();
        } catch (Throwable t) {
            return "";
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void noteInstallFailure(Context context) {
        noteInstallFailure(context, "");
    }

    /** Counts the failure and keeps the reason, so the next report names the branch. */
    private static void noteInstallFailure(Context context, String reason) {
        if (context == null) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor edit = prefs.edit()
                .putInt(KEY_INSTALL_FAILS, prefs.getInt(KEY_INSTALL_FAILS, 0) + 1);
        if (reason != null && reason.length() > 0) {
            edit.putString(KEY_INSTALL_REASON, reason);
        }
        edit.apply();
    }

    /**
     * A check that did not finish clears the gate: an offline phone, an unreachable GitHub or
     * a timeout must never lock anyone out of the app.
     */
    private static void noteGateFailure(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_GATE_OK, false).apply();
    }

    /** True when a working check saw a published build whose versionCode is above this install. */
    public static boolean forcedUpdateRequired(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return gateRequired(prefs.getInt(KEY_GATE_BUILD, 0), installedVersionCode(context),
                prefs.getBoolean(KEY_GATE_OK, false), prefs.getString(KEY_GATE_URL, ""),
                prefs.getBoolean(KEY_GATE_FORCED, false),
                prefs.getLong(KEY_FORCE_FIRST_SEEN, 0L), System.currentTimeMillis());
    }

    /**
     * The whole gate decision, in one place so it can be reasoned about on its own: only a
     * check that worked, that saw a numbered asset, and that is above this install blocks.
     * Anything else leaves the app working.
     */
    static boolean gateRequired(int latestBuild, int installedCode, boolean checkOk, String url,
                                boolean forced, long firstSeen, long now) {
        return checkOk && forced && url != null && url.length() > 0 && latestBuild > 0
                && latestBuild > installedCode && firstSeen > 0L
                && now - firstSeen >= MANDATORY_WINDOW_MS;
    }

    /** Reads the advertised build and its summary from the same successful check. */
    static String[] forcedDisplay(Context context) {
        java.util.Map<String, ?> state = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getAll();
        Object build = state.get(KEY_GATE_BUILD);
        String url = gateString(state, KEY_GATE_URL);
        if (!gateRequired(build instanceof Integer ? (Integer) build : 0,
                installedVersionCode(context), Boolean.TRUE.equals(state.get(KEY_GATE_OK)), url,
                Boolean.TRUE.equals(state.get(KEY_GATE_FORCED)),
                state.get(KEY_FORCE_FIRST_SEEN) instanceof Long
                        ? (Long) state.get(KEY_FORCE_FIRST_SEEN) : 0L,
                System.currentTimeMillis())) {
            return new String[]{"", ""};
        }
        boolean arabic = "ar".equals(LocaleManager.getLanguage(context));
        String preferred = gateString(state, arabic ? KEY_GATE_SUMMARY_AR : KEY_GATE_SUMMARY_EN);
        if (preferred.isEmpty()) {
            preferred = gateString(state, arabic ? KEY_GATE_SUMMARY_EN : KEY_GATE_SUMMARY_AR);
        }
        return new String[]{gateString(state, KEY_GATE_VERSION), preferred};
    }

    private static String gateString(java.util.Map<String, ?> state, String key) {
        Object value = state.get(key);
        return value instanceof String ? (String) value : "";
    }

    /** The version key of the build the gate holds the app for, e.g. "1.3.2-18". */
    public static String forcedVersion(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_GATE_VERSION, "");
    }

    /** The download the gate's button uses: the same asset the normal prompt would. */
    public static String forcedUrl(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_GATE_URL, "");
    }

    /** Puts the blocking screen in front, on the UI thread. */
    private static void showForced(final Activity activity) {
        if (activity == null) {
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                ForceUpdateActivity.show(activity);
            }
        });
    }

    /** True once a notification has already been posted for this exact build. */
    static boolean alreadyNotified(Context context, String key) {
        return key != null && key.equals(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_NOTIFIED, ""));
    }

    /**
     * A newer release is known and the user has not dismissed it.
     *
     * <p>A saved update is only a pending update while it is still above this install. The
     * preference survives an app update, so the entry written before he installed 1.5.2 was
     * still there afterwards and offered him the build he was already running, once more, on
     * every open. Anything that is not newer is dropped here, at the one place every screen
     * asks.
     */
    public static boolean hasPending(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String version = prefs.getString(KEY_PENDING_VERSION, "");
        String url = prefs.getString(KEY_PENDING_URL, "");
        if (version.length() == 0 || url.length() == 0) {
            return false;
        }
        if (!pendingIsNewer(context, version)) {
            clearPending(context);
            clearUpdateNotice(context);
            return false;
        }
        return true;
    }

    /** True while a saved update is still a build above the one installed. */
    private static boolean pendingIsNewer(Context context, String version) {
        int build = keyBuild(version);
        if (build > 0) {
            return build > installedVersionCode(context);
        }
        return compare(version, installedVersion(context)) > 0;
    }

    /** Takes back the "a new version is out" notification and its row in the app's own list. */
    private static void clearUpdateNotice(Context context) {
        if (context == null) {
            return;
        }
        try {
            UpdateNotifier.clear(context);
            NoticeLog.removeKind(context, NoticeLog.KIND_UPDATE);
        } catch (Throwable ignored) {
            // Tidying up must never break a screen.
        }
    }

    /** Shows the update dialog for a version found in the background, if there is one. */
    public static void promptPending(final Activity activity) {
        if (forcedUpdateRequired(activity)) {
            showForced(activity);
            return;
        }
        if (!hasPending(activity)) {
            // Nothing newer is waiting: the saved entry was for the build he just installed.
            return;
        }
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        String version = prefs.getString(KEY_PENDING_VERSION, "");
        String url = prefs.getString(KEY_PENDING_URL, "");
        if (version.length() == 0 || url.length() == 0) {
            return;
        }
        prompt(activity, version, version, installedVersion(activity),
                pendingSummary(activity), url);
    }

    private static void clearPending(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_PENDING_VERSION)
                .remove(KEY_PENDING_URL)
                .remove(KEY_PENDING_SUMMARY)
                .apply();
    }

    static void markNotified(Context context, String version) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_NOTIFIED, version).apply();
    }

    private static void finish(final BackgroundResult callback) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onDone();
                }
            }
        });
    }
}
