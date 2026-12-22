package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * «نزّل ملفات المادة»: every file on a course page, pressed one at a time from the app.
 *
 * <p>The page offers a button per row, not a link, so there is no list of URLs to hand to the
 * downloader. The app reads the table instead: it takes the rows that still have a download
 * button, keeps the ones whose window has closed out of the run, and then presses the rows in
 * order - one press, wait for the file to be intercepted, then re-read the page (a press is a
 * postback, so the page comes back reloaded) and press the next one. Nothing runs in parallel,
 * because two postbacks at once break each other.
 *
 * <p>What it cannot promise, and does not pretend to: the size of a file is unknown until it
 * starts, so no total is shown; a row whose window closed is never pressed; and if the page
 * stops looking like itself (an expired session, a changed table) the run stops where it is and
 * says so, keeping the rest for one more tap.
 */
final class CourseFiles {

    interface ScanCallback {
        void onScan(Scan scan);
    }

    interface PressCallback {
        void onPressed(String result);
    }

    /** What one reading of the page found. */
    static final class Scan {
        String subject = "";
        final List<String> ready = new ArrayList<String>();
        int closed;

        boolean empty() {
            return ready.isEmpty() && closed == 0;
        }
    }

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_DONE = "bulk_done_";
    private static final String FALLBACK_FOLDER = "ملفات المادة";
    private static final long PRESS_TIMEOUT_MS = 25L * 1000L;
    private static final long SETTLE_MS = 1500L;

    private static final Handler handler = new Handler(Looper.getMainLooper());

    private static Activity host;
    private static WebView web;
    private static Scan current;
    private static final List<String> queue = new ArrayList<String>();
    private static int index;
    private static int done;
    private static int failed;
    private static int closed;
    private static boolean running;
    private static boolean awaiting;
    private static boolean pressing;
    private static boolean paused;
    private static String subject = "";

    private CourseFiles() {
    }

    // ------------------------------------------------------------------ reading the page

    private static final String HELPERS =
            "function tx(e){return e?(String(e.innerText||e.textContent||'')).replace(/\\s+/g,' ').trim():'';}"
                    + "function norm(t){return String(t||'').replace(/[^0-9A-Za-z\\u0600-\\u06FF ]+/g,' ').replace(/\\s+/g,' ').trim();}"
                    + "function ctrlOf(tr){var els=tr.querySelectorAll('a,button,input[type=submit],input[type=button],[role=button]');"
                    + "for(var i=0;i<els.length;i++){var l=tx(els[i])||els[i].value||'';"
                    + "if(/تنزيل|تحميل|download/i.test(norm(l))){return els[i];}}return null;}"
                    + "function nameOf(tr){var cells=tr.querySelectorAll('td,th'),best='';"
                    + "for(var i=0;i<cells.length;i++){var t=tx(cells[i]);if(!t){continue;}"
                    + "var n=norm(t);if(/^(تنزيل الملف|تحميل الملف|تنزيل|تحميل|download)$/i.test(n)){continue;}"
                    + "if(t.length>best.length){best=t;}}return best;}";

    private static final String JS_SCAN =
            "(function(){" + HELPERS
                    + "var subject='';var all=document.body?document.body.querySelectorAll('*'):[];"
                    + "for(var i=0;i<all.length;i++){var t=tx(all[i]);"
                    + "if(t&&t.length<200&&/المادة\\s*:/.test(t)){"
                    + "var v=t.replace(/^[\\s\\S]*?المادة\\s*:\\s*/,'').trim();"
                    + "if(v.length>1&&v.length<120){subject=v;break;}}}"
                    + "var trs=document.querySelectorAll('tr'),rows=[],closed=0;"
                    + "for(var r=0;r<trs.length;r++){var tr=trs[r];var c=ctrlOf(tr);var text=tx(tr);"
                    + "if(!c){if(/انتهى موعد|انتهي موعد|منتهي|expired/i.test(text)){closed++;}continue;}"
                    + "var name=nameOf(tr);if(!name){continue;}rows.push(name);}"
                    + "return JSON.stringify({s:subject,r:rows,c:closed});})()";

    private static final String JS_PRESS =
            "(function(key){" + HELPERS
                    + "var trs=document.querySelectorAll('tr');"
                    + "for(var r=0;r<trs.length;r++){var tr=trs[r];"
                    + "if(nameOf(tr)!==key){continue;}"
                    + "var c=ctrlOf(tr);if(!c){return 'gone';}"
                    + "try{c.click();}catch(e){return 'gone';}"
                    + "return 'pressed';}"
                    + "return 'missing';})(__KEY__)";

    /** Reads the page and hands back what is on it. Safe to call on every page load. */
    static void scan(final WebView view, final ScanCallback callback) {
        if (view == null || callback == null) {
            return;
        }
        try {
            view.evaluateJavascript(JS_SCAN, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    callback.onScan(parseScan(value));
                }
            });
        } catch (Throwable t) {
            callback.onScan(new Scan());
        }
    }

    private static Scan parseScan(String value) {
        Scan scan = new Scan();
        if (value == null) {
            return scan;
        }
        try {
            Object inner = new JSONTokener(value).nextValue();
            JSONObject o = new JSONObject(String.valueOf(inner));
            scan.subject = o.optString("s", "");
            scan.closed = o.optInt("c", 0);
            JSONArray rows = o.optJSONArray("r");
            if (rows != null) {
                for (int i = 0; i < rows.length(); i++) {
                    String key = rows.optString(i, "");
                    if (key != null && key.length() > 0) {
                        scan.ready.add(key);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return scan;
    }

    // ------------------------------------------------------------------ the strip

    /** Every page load asks the page what it holds; the strip appears only when it holds files. */
    static void pageReady(final Activity activity, final WebView view) {
        if (activity == null || view == null) {
            return;
        }
        host = activity;
        web = view;
        scan(view, new ScanCallback() {
            @Override
            public void onScan(Scan scan) {
                current = scan;
                if (running) {
                    afterReload(scan);
                } else if (paused) {
                    paintStrip(activity, scan);
                } else {
                    paintStrip(activity, scan);
                }
            }
        });
    }

    private static void paintStrip(Activity activity, Scan scan) {
        View banner = activity.findViewById(R.id.files_banner);
        TextView text = (TextView) activity.findViewById(R.id.files_banner_text);
        TextView action = (TextView) activity.findViewById(R.id.btn_bulk);
        if (banner == null || text == null || action == null) {
            return;
        }
        if (running) {
            banner.setVisibility(View.VISIBLE);
            text.setText(activity.getString(R.string.bulk_running, done, queue.size()));
            action.setText(R.string.bulk_stop);
            return;
        }
        if (scan == null || scan.empty()) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        if (scan.closed > 0) {
            text.setText(activity.getString(R.string.bulk_ready_closed,
                    scan.ready.size(), scan.closed));
        } else {
            text.setText(activity.getString(R.string.bulk_ready, scan.ready.size()));
        }
        action.setText(paused && index < queue.size()
                ? R.string.bulk_continue : R.string.bulk_action);
    }

    // ------------------------------------------------------------------ asking him

    /** The action in the strip: a fresh run asks first, a stopped run simply carries on. */
    static void confirm(final Activity activity, final WebView view) {
        if (running) {
            stop(activity, R.string.bulk_stopped_by_him);
            return;
        }
        if (paused && index < queue.size()) {
            running = true;
            paused = false;
            host = activity;
            web = view;
            paintStrip(activity, current);
            next();
            return;
        }
        Scan scan = current;
        if (scan == null || scan.ready.isEmpty()) {
            android.widget.Toast.makeText(activity, R.string.bulk_nothing,
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        String body = scan.closed > 0
                ? activity.getString(R.string.bulk_ready_closed, scan.ready.size(), scan.closed)
                : activity.getString(R.string.bulk_ready, scan.ready.size());
        String folderLine = activity.getString(R.string.bulk_folder_line, folderFor(scan.subject));
        showDialog(activity, body, folderLine, new Runnable() {
            @Override
            public void run() {
                begin(activity, view, false);
            }
        }, new Runnable() {
            @Override
            public void run() {
                begin(activity, view, true);
            }
        });
    }

    private static void showDialog(final Activity activity, String body, String folderLine,
                                   final Runnable now, final Runnable wifi) {
        final android.app.Dialog dialog = new android.app.Dialog(activity);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        View root = LayoutInflater.from(activity).inflate(R.layout.view_bulk_dialog, null, false);
        ((TextView) root.findViewById(R.id.bulk_title)).setText(R.string.bulk_action);
        ((TextView) root.findViewById(R.id.bulk_body)).setText(body);
        ((TextView) root.findViewById(R.id.bulk_folder)).setText(folderLine);
        root.findViewById(R.id.bulk_now).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                now.run();
            }
        });
        root.findViewById(R.id.bulk_wifi).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                wifi.run();
            }
        });
        root.findViewById(R.id.bulk_cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        dialog.setContentView(root);
        dialog.show();
        Glass.glassDialog(dialog);
    }

    // ------------------------------------------------------------------ the run

    private static void begin(Activity activity, WebView view, boolean wifiOnly) {
        Scan scan = current;
        if (activity == null || view == null || scan == null || scan.ready.isEmpty()) {
            return;
        }
        host = activity;
        web = view;
        subject = scan.subject;
        Set<String> already = completed(activity, folderFor(subject));
        queue.clear();
        for (String key : scan.ready) {
            if (!already.contains(key)) {
                queue.add(key);
            }
        }
        index = 0;
        done = 0;
        failed = 0;
        closed = scan.closed;
        paused = false;
        running = true;
        WebDownload.setFolder(folderFor(subject));
        if (wifiOnly) {
            WebDownload.setWifiOnly(true);
        }
        paintStrip(activity, scan);
        if (queue.isEmpty()) {
            finish(activity);
            return;
        }
        next();
    }

    private static void next() {
        if (!running || web == null || awaiting || pressing) {
            return;
        }
        if (index >= queue.size()) {
            finish(host);
            return;
        }
        final String key = queue.get(index);
        pressing = true;
        try {
            web.evaluateJavascript(JS_PRESS.replace("__KEY__", JSONObject.quote(key)),
                    new ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                            pressing = false;
                            if (!running) {
                                return;
                            }
                            String result = unquote(value);
                            if ("pressed".equals(result)) {
                                awaiting = true;
                                handler.postDelayed(timeout, PRESS_TIMEOUT_MS);
                            } else {
                                // The row is not there any more: count it and move on.
                                failed++;
                                index++;
                                paintStrip(host, current);
                                handler.postDelayed(nextLater, 600L);
                            }
                        }
                    });
        } catch (Throwable t) {
            pressing = false;
            failed++;
            index++;
            handler.postDelayed(nextLater, 600L);
        }
    }

    private static final Runnable nextLater = new Runnable() {
        @Override
        public void run() {
            next();
        }
    };

    private static final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            if (!running || !awaiting) {
                return;
            }
            // No file arrived for this row: say so and take the next one.
            awaiting = false;
            failed++;
            index++;
            paintStrip(host, current);
            handler.postDelayed(nextLater, 600L);
        }
    };

    /** The download listener caught a file: this row worked, take the next one after a beat. */
    static void downloadStarted() {
        if (!running || !awaiting) {
            return;
        }
        awaiting = false;
        handler.removeCallbacks(timeout);
        done++;
        String key = index < queue.size() ? queue.get(index) : null;
        if (key != null && host != null) {
            markDone(host, folderFor(subject), key);
        }
        index++;
        paintStrip(host, current);
        handler.postDelayed(nextLater, SETTLE_MS);
    }

    /** A press is a postback, so the page comes back: re-read it, then carry on. */
    private static void afterReload(Scan scan) {
        if (!running) {
            return;
        }
        current = scan;
        if (awaiting || pressing) {
            return;
        }
        if (scan.empty()) {
            // The page is not the course page it was: an expired session or a changed table.
            stop(host, R.string.bulk_stopped_page);
            return;
        }
        paintStrip(host, scan);
        handler.postDelayed(nextLater, 800L);
    }

    private static void stop(Activity activity, int reason) {
        running = false;
        awaiting = false;
        pressing = false;
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(nextLater);
        WebDownload.clearFolder();
        WebDownload.setWifiOnly(false);
        paused = index < queue.size();
        if (activity != null) {
            android.widget.Toast.makeText(activity, reason, android.widget.Toast.LENGTH_LONG).show();
            paintStrip(activity, current);
            if (paused) {
                TextView text = (TextView) activity.findViewById(R.id.files_banner_text);
                if (text != null) {
                    text.setText(activity.getString(R.string.bulk_stopped,
                            index, queue.size()));
                }
            }
        }
    }

    private static void finish(Activity activity) {
        running = false;
        awaiting = false;
        pressing = false;
        paused = false;
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(nextLater);
        WebDownload.clearFolder();
        WebDownload.setWifiOnly(false);
        if (activity == null) {
            return;
        }
        TextView text = (TextView) activity.findViewById(R.id.files_banner_text);
        if (text != null) {
            text.setText(activity.getString(R.string.bulk_summary, done, failed, closed));
        }
        TextView action = (TextView) activity.findViewById(R.id.btn_bulk);
        if (action != null) {
            action.setText(R.string.bulk_action);
        }
    }

    /** Called when the screen goes away: the queue is kept, so the next tap carries on. */
    static void detach() {
        web = null;
        if (running) {
            stop(host, R.string.bulk_stopped_page);
        }
    }

    // ------------------------------------------------------------------ names and memory

    /**
     * The folder the files land in: the page's own «المادة:» line, with the characters a file name
     * cannot hold removed. An unnamed page falls back to a plain label rather than a broken name.
     */
    static String folderFor(String raw) {
        String name = raw == null ? "" : raw.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (name.length() > 60) {
            name = name.substring(0, 60).trim();
        }
        if (name.length() == 0) {
            name = FALLBACK_FOLDER;
        }
        return name;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String doneKey(String folder) {
        return KEY_DONE + folder;
    }

    private static Set<String> completed(Context context, String folder) {
        Set<String> out = new HashSet<String>();
        try {
            String raw = prefs(context).getString(doneKey(folder), "");
            if (raw != null && raw.length() > 0) {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    String key = array.optString(i, "");
                    if (key.length() > 0) {
                        out.add(key);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void markDone(Context context, String folder, String key) {
        Set<String> all = completed(context, folder);
        if (!all.add(key)) {
            return;
        }
        JSONArray array = new JSONArray();
        for (String item : all) {
            array.put(item);
        }
        prefs(context).edit().putString(doneKey(folder), array.toString()).apply();
    }

    private static String unquote(String value) {
        if (value == null) {
            return "";
        }
        try {
            Object inner = new JSONTokener(value).nextValue();
            return inner == null ? "" : String.valueOf(inner);
        } catch (Throwable t) {
            return value;
        }
    }
}
