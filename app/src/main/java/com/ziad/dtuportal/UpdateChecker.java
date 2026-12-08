package com.ziad.dtuportal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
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
    private static final String KEY_SKIPPED = "skipped_update_version";
    private static final String KEY_LAST_DAY = "last_update_check_day";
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

    /** At most once a day, on the first open of that day. */
    public static void checkOnLaunch(final Activity activity) {
        run(activity, false, null);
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
            SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
            String today = dayStamp();
            if (today.equals(prefs.getString(KEY_LAST_DAY, ""))) {
                return;
            }
            prefs.edit().putString(KEY_LAST_DAY, today).apply();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject release = fetch(LATEST);
                    final String latest = cleanVersion(release.optString("tag_name", ""));
                    final String installed = installedVersion(activity);
                    if (latest.length() == 0 || compare(latest, installed) <= 0) {
                        report(activity, listener, STATUS_UP_TO_DATE, installed);
                        return;
                    }
                    if (!manual) {
                        SharedPreferences prefs =
                                activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
                        if (latest.equals(prefs.getString(KEY_SKIPPED, ""))) {
                            return;
                        }
                    }
                    final String apkUrl = assetUrl(release);
                    if (apkUrl.length() == 0) {
                        report(activity, listener, STATUS_FAILED, "");
                        return;
                    }
                    report(activity, listener, STATUS_AVAILABLE, latest, apkUrl);
                    final String notes = notes(release.optString("body", ""));
                    if (manual) {
                        // The settings screen shows the result inline and offers the install itself.
                        return;
                    }
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prompt(activity, latest, installed, notes, apkUrl);
                        }
                    });
                } catch (Throwable t) {
                    report(activity, listener, STATUS_FAILED, "");
                }
            }
        }).start();
    }

    private static void prompt(final Activity activity, final String latest, String installed,
                               String notes, final String apkUrl) {
        String message = activity.getString(R.string.update_body, latest, installed);
        if (notes.length() > 0) {
            message = message + "\n\n" + notes;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.update_title)
                .setMessage(message)
                .setPositiveButton(R.string.update_now, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        download(activity, latest, apkUrl);
                    }
                })
                .setNegativeButton(R.string.update_later, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                                .putString(KEY_SKIPPED, latest).apply();
                    }
                })
                .show();
    }

    private static void download(final Activity activity, final String version, final String apkUrl) {
        Toast.makeText(activity, R.string.update_downloading, Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                File out = null;
                try {
                    File dir = new File(activity.getCacheDir(), "updates");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IOException("no cache directory");
                    }
                    out = new File(dir, "dtu-portal-" + version + ".apk");
                    HttpURLConnection connection = open(apkUrl);
                    InputStream in = connection.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        fos.write(buffer, 0, read);
                    }
                    fos.close();
                    in.close();
                    connection.disconnect();
                    final File ready = out;
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            install(activity, ready);
                        }
                    });
                } catch (Throwable t) {
                    if (out != null && out.exists()) {
                        out.delete();
                    }
                    toast(activity, R.string.update_failed);
                }
            }
        }).start();
    }

    /** Download a release the user chose in the settings screen, then hand it to the installer. */
    public static void downloadAndInstall(Activity activity, String version, String apkUrl) {
        if (version == null || apkUrl == null || version.length() == 0 || apkUrl.length() == 0) {
            return;
        }
        download(activity, version, apkUrl);
    }

    /** Hands the downloaded APK to the system installer. Never installs anything itself. */
    private static void install(Activity activity, File apk) {
        try {
            Uri uri = Uri.parse("content://" + UpdateFileProvider.AUTHORITY + "/" + apk.getName());
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(activity, R.string.update_install_blocked, Toast.LENGTH_LONG).show();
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

    private static String assetUrl(JSONObject release) {
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) {
            return "";
        }
        String fallback = "";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "").toLowerCase();
            String url = asset.optString("browser_download_url", "");
            if (!name.endsWith(".apk") || url.length() == 0) {
                continue;
            }
            if (name.startsWith("dtu-portal")) {
                return url;
            }
            if (fallback.length() == 0) {
                fallback = url;
            }
        }
        return fallback;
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

    private static String installedVersion(Activity activity) {
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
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
        if (listener == null) {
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
}
