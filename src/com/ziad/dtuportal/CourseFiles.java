package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebView;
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
 * button, leaves out the ones whose window has closed, and then presses the rows in order - one
 * press, wait for that file to finish, then re-read the page (a press is a postback, so the page
 * comes back reloaded) and press the next one. Nothing runs in parallel, because two postbacks at
 * once break each other.
 *
 * <p>A row is identified by a signature of its own cells plus which of the identical rows it is,
 * so two rows that read the same are still two different files. A row is counted only when the
 * phone's downloader says the file arrived, not when it was queued.
 *
 * <p>What it cannot promise, and does not pretend to: the size of a file is unknown until it
 * starts, so no total is shown; a row whose window closed is never pressed; and if the page stops
 * looking like itself (an expired session, a changed table) the run stops where it is and says so,
 * keeping the rest for one more tap.
 */
final class CourseFiles {

    interface ScanCallback {
        void onScan(Scan scan);
    }

    /** One file row as the page shows it. */
    static final class Row {
        String key = "";
        String name = "";
        boolean ready;
    }

    /** What one reading of the page found. */
    static final class Scan {
        String subject = "";
        final List<Row> rows = new ArrayList<Row>();
        int ready;
        int closed;

        boolean empty() {
            return rows.isEmpty();
        }
    }

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_DONE = "bulk_done_";
    private static final long PRESS_TIMEOUT_MS = 25L * 1000L;
    private static final long PRESS_GUARD_MS = 12L * 1000L;
    private static final long DOWNLOAD_WATCHDOG_MS = 10L * 60L * 1000L;
    private static final long SETTLE_MS = 1200L;

    private static final Handler handler = new Handler(Looper.getMainLooper());

    private static Activity host;
    /** Kept so the watchdog can cancel a request after the screen has gone. */
    private static Context appContext;
    private static WebView web;
    private static Scan current;

    private static final List<Row> queue = new ArrayList<Row>();
    private static int index;
    private static int done;
    private static int failed;
    private static int closed;
    private static boolean running;
    private static boolean paused;
    private static boolean finished;
    /** A press has gone out and no file has been seen for it yet. */
    private static boolean awaiting;
    /** The downloader's id for the file in flight, or -1 when nothing is in flight. */
    private static long inFlightId = -1L;
    /** The file for this row is downloading right now. */
    private static Row inFlight;
    private static String subject = "";
    private static String pausedSubject = "";
    private static boolean wifiOnly;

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
                    + "if(t.length>best.length){best=t;}}return best;}"
                    // The row's own cells, in order: what makes it the same row on the next load.
                    + "function sigOf(tr){var cells=tr.querySelectorAll('td,th'),s='';"
                    + "for(var i=0;i<cells.length;i++){s+=norm(tx(cells[i]))+'|';}"
                    + "var h=0;for(var k=0;k<s.length;k++){h=(h*31+s.charCodeAt(k))|0;}"
                    + "return String(h);}";

    private static final String JS_SCAN =
            "(function(){" + HELPERS
                    + "var subject='';"
                    + "try{var body=document.body?document.body.innerText:'';"
                    + "var m=body.match(/المادة\\s*:\\s*([^\\n\\r]{1,120})/);"
                    + "if(m&&m[1]){subject=m[1].replace(/\\s+/g,' ').trim();}}catch(e){}"
                    + "var trs=document.querySelectorAll('tr'),rows=[],seen={},ready=0,closed=0;"
                    + "for(var r=0;r<trs.length;r++){var tr=trs[r];var text=tx(tr);"
                    + "var expired=/انتهى موعد|انتهي موعد|منتهي|expired/i.test(text);"
                    + "var c=ctrlOf(tr);"
                    + "if(!c){if(expired){closed++;}continue;}"
                    + "var name=nameOf(tr);if(!name){continue;}"
                    + "var sig=sigOf(tr);var n=seen[sig]||0;seen[sig]=n+1;"
                    + "var key=sig+'#'+n;"
                    + "if(expired){closed++;rows.push({k:key,n:name,ok:0});continue;}"
                    + "ready++;rows.push({k:key,n:name,ok:1});}"
                    + "return JSON.stringify({s:subject,r:rows,ready:ready,closed:closed});})()";

    private static final String JS_PRESS =
            "(function(key){" + HELPERS
                    + "var trs=document.querySelectorAll('tr'),seen={};"
                    + "for(var r=0;r<trs.length;r++){var tr=trs[r];"
                    + "var c=ctrlOf(tr);if(!c){continue;}"
                    + "var name=nameOf(tr);if(!name){continue;}"
                    + "var sig=sigOf(tr);var n=seen[sig]||0;seen[sig]=n+1;"
                    + "if((sig+'#'+n)!==key){continue;}"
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
                    Scan scan;
                    try {
                        scan = parseScan(value);
                    } catch (Throwable t) {
                        CrashLog.note("scan parse", t);
                        scan = new Scan();
                    }
                    try {
                        callback.onScan(scan);
                    } catch (Throwable t) {
                        CrashLog.note("scan answer", t);
                    }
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
            scan.ready = o.optInt("ready", 0);
            scan.closed = o.optInt("closed", 0);
            JSONArray rows = o.optJSONArray("r");
            if (rows != null) {
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject item = rows.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    Row row = new Row();
                    row.key = item.optString("k", "");
                    row.name = item.optString("n", "");
                    row.ready = item.optInt("ok", 0) == 1;
                    if (row.key.length() > 0) {
                        scan.rows.add(row);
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
        appContext = activity.getApplicationContext();
        web = view;
        scan(view, new ScanCallback() {
            @Override
            public void onScan(Scan scan) {
                if (running) {
                    afterReload(scan);
                } else {
                    current = scan;
                    paintStrip(activity);
                }
            }
        });
    }

    private static void paintStrip(Activity activity) {
        try {
            paintStripInner(activity);
        } catch (Throwable t) {
            CrashLog.note("batch strip", t);
        }
        notice();
    }

    /**
     * One quiet line for the whole course batch, on the same background channel the folder batch
     * uses: it moves in place as the files arrive and says the last word once when it settles.
     */
    private static void notice() {
        if (!running && !finished && !paused) {
            return;
        }
        Context context = appContext;
        if (context == null && host != null) {
            context = host.getApplicationContext();
        }
        if (context == null) {
            return;
        }
        try {
            DownloadNotifier.showCourseBatch(context, index, queue.size(), failed, running,
                    paused && !finished);
        } catch (Throwable t) {
            CrashLog.note("batch notice", t);
        }
    }

    /** True while this download belongs to the course batch running now, not to a single tap. */
    static boolean ownsDownload(long downloadId) {
        return running && downloadId >= 0L && downloadId == inFlightId;
    }

    private static void paintStripInner(Activity activity) {
        View banner = activity == null ? null : activity.findViewById(R.id.files_banner);
        TextView text = activity == null ? null : (TextView) activity.findViewById(R.id.files_banner_text);
        TextView action = activity == null ? null : (TextView) activity.findViewById(R.id.btn_bulk);
        if (banner == null || text == null || action == null) {
            return;
        }
        if (running) {
            banner.setVisibility(View.VISIBLE);
            // Progress that moves: a row that fails still moves the count on.
            text.setText(activity.getString(R.string.bulk_running, index, queue.size()));
            action.setText(R.string.bulk_stop);
            return;
        }
        if (finished) {
            banner.setVisibility(View.VISIBLE);
            text.setText(summaryText(activity));
            action.setText(R.string.bulk_action);
            return;
        }
        Scan scan = current;
        if (scan == null || scan.empty()) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        text.setText(countsText(activity, scan.ready, scan.closed));
        action.setText(paused && index < queue.size()
                ? R.string.bulk_continue : R.string.bulk_action);
    }

    private static String countsText(Activity activity, int ready, int closedRows) {
        String readyText = activity.getResources().getQuantityString(R.plurals.bulk_ready, ready, ready);
        if (closedRows <= 0) {
            return readyText;
        }
        return readyText + " \u00b7 " + activity.getResources()
                .getQuantityString(R.plurals.bulk_closed, closedRows, closedRows);
    }

    private static String summaryText(Activity activity) {
        String doneText = activity.getResources().getQuantityString(R.plurals.bulk_done, done, done);
        String failedText = activity.getResources()
                .getQuantityString(R.plurals.bulk_failed, failed, failed);
        String out = doneText + " \u00b7 " + failedText;
        if (closed > 0) {
            out = out + " \u00b7 " + activity.getResources()
                    .getQuantityString(R.plurals.bulk_closed, closed, closed);
        }
        return out;
    }

    // ------------------------------------------------------------------ asking him

    /** The action in the strip: a fresh run asks first, a stopped run carries on. */
    static void confirm(final Activity activity, final WebView view) {
        if (running) {
            stop(activity, R.string.bulk_stopped_by_him);
            return;
        }
        host = activity;
        appContext = activity.getApplicationContext();
        web = view;
        if (paused && index < queue.size()) {
            String pageSubject = folderFor(activity, current == null ? "" : current.subject);
            if (pageSubject.equals(pausedSubject)) {
                resume(activity);
                return;
            }
            // A different course page: the paused queue belongs to another subject, so it is
            // dropped rather than pressed onto this page and filed under the wrong folder.
            android.widget.Toast.makeText(activity, R.string.bulk_other_page,
                    android.widget.Toast.LENGTH_LONG).show();
            resetRun();
            paintStrip(activity);
            return;
        }
        Scan scan = current;
        if (scan == null || scan.ready == 0) {
            android.widget.Toast.makeText(activity, R.string.bulk_nothing,
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        String body = countsText(activity, scan.ready, scan.closed);
        String folderLine = Build.VERSION.SDK_INT >= 29
                ? activity.getString(R.string.bulk_folder_line, folderFor(activity, scan.subject))
                : activity.getString(R.string.bulk_folder_plain);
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

    private static void begin(Activity activity, WebView view, boolean onWifiOnly) {
        Scan scan = current;
        if (activity == null || view == null || scan == null) {
            return;
        }
        resetRun();
        host = activity;
        appContext = activity.getApplicationContext();
        web = view;
        subject = scan.subject;
        wifiOnly = onWifiOnly;
        String folder = folderFor(activity, subject);
        Set<String> already = completed(activity, folder);
        for (Row row : scan.rows) {
            if (!row.ready || already.contains(row.key)) {
                continue;
            }
            boolean alreadyThere = false;
            try {
                alreadyThere = DownloadsFolder.hasNameIn(activity, folder, row.name);
            } catch (Throwable ignored) {
                // Looking for the file must never be the reason the batch does not start.
            }
            if (alreadyThere) {
                // The file is already in this subject's folder: it counts as done and is not
                // downloaded a second time.
                try {
                    markDone(activity, folder, row.key);
                } catch (Throwable ignored) {
                }
                continue;
            }
            queue.add(row);
        }
        closed = scan.closed;
        if (queue.isEmpty()) {
            finished = true;
            android.widget.Toast.makeText(activity, R.string.bulk_all_done,
                    android.widget.Toast.LENGTH_LONG).show();
            paintStrip(activity);
            return;
        }
        running = true;
        index = 0;
        paintStrip(activity);
        next();
    }

    private static void resume(Activity activity) {
        running = true;
        paused = false;
        finished = false;
        paintStrip(activity);
        next();
    }

    private static void resetRun() {
        handler.removeCallbacksAndMessages(null);
        queue.clear();
        index = 0;
        done = 0;
        failed = 0;
        closed = 0;
        awaiting = false;
        inFlight = null;
        inFlightId = -1L;
        running = false;
        paused = false;
        finished = false;
        pausedSubject = "";
    }

    private static void next() {
        try {
            nextRow();
        } catch (Throwable t) {
            // A batch that stops here would leave him with half the files and no word: count the
            // row that could not go and carry on.
            CrashLog.note("next row", t);
            clearAwaiting();
            failed++;
            index++;
            handler.postDelayed(nextLater, 600L);
        }
    }

    private static void nextRow() {
        if (!running || web == null) {
            return;
        }
        if (index >= queue.size()) {
            finish(host);
            return;
        }
        if (awaiting || inFlight != null) {
            return;
        }
        final Row row = queue.get(index);
        // Optimistic: a download that starts before the JS answer comes back still counts.
        awaiting = true;
        handler.postDelayed(timeout, PRESS_TIMEOUT_MS);
        handler.postDelayed(pressGuard, PRESS_GUARD_MS);
        try {
            web.evaluateJavascript(JS_PRESS.replace("__KEY__", JSONObject.quote(row.key)),
                    new ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                          try {
                            handler.removeCallbacks(pressGuard);
                            if (!running) {
                                return;
                            }
                            String result = unquote(value);
                            if ("pressed".equals(result)) {
                                return;
                            }
                            // The row is gone from the page, or the press threw: nothing will
                            // download for it, so it is counted and the run moves on.
                            clearAwaiting();
                            failed++;
                            index++;
                            paintStrip(host);
                            handler.postDelayed(nextLater, 600L);
                          } catch (Throwable t) {
                            // An answer the page did not give must not close the app mid-batch:
                            // this row is counted and the run moves on.
                            CrashLog.note("press answer", t);
                            clearAwaiting();
                            failed++;
                            index++;
                            handler.postDelayed(nextLater, 600L);
                          }
                        }
                    });
        } catch (Throwable t) {
            clearAwaiting();
            failed++;
            index++;
            handler.postDelayed(nextLater, 600L);
        }
    }

    private static void clearAwaiting() {
        awaiting = false;
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(pressGuard);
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
            if (!running || !awaiting || inFlight != null) {
                return;
            }
            clearAwaiting();
            failed++;
            index++;
            paintStrip(host);
            handler.postDelayed(nextLater, 600L);
        }
    };

    /** The JS answer never came: the run must not wait on it forever. */
    private static final Runnable pressGuard = new Runnable() {
        @Override
        public void run() {
            if (!running || !awaiting || inFlight != null) {
                return;
            }
            failed++;
            index++;
            awaiting = false;
            handler.removeCallbacks(timeout);
            paintStrip(host);
            handler.postDelayed(nextLater, 600L);
        }
    };

    private static final Runnable downloadWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!running || inFlight == null) {
                return;
            }
            // The download never reported back: cancel it, so it cannot answer later and count
            // against the next row, then count this one as not delivered and carry on.
            if (inFlightId >= 0L && appContext != null) {
                try {
                    android.app.DownloadManager manager =
                            (android.app.DownloadManager) appContext.getSystemService(
                                    Context.DOWNLOAD_SERVICE);
                    if (manager != null) {
                        manager.remove(inFlightId);
                    }
                } catch (Throwable ignored) {
                }
            }
            inFlightId = -1L;
            inFlight = null;
            failed++;
            index++;
            paintStrip(host);
            handler.postDelayed(nextLater, 600L);
        }
    };

    /** A press went out: the row is waiting for the downloader to take it. */
    static void pressWorked() {
        if (!running || inFlight != null || index >= queue.size()) {
            return;
        }
        try {
            clearAwaiting();
            paintStrip(host);
        } catch (Throwable t) {
            CrashLog.note("press worked", t);
        }
    }

    /** A file was handed to the downloader, with the id the downloader gave it. */
    static void downloadStarted(long downloadId) {
        try {
            downloadStartedInner(downloadId);
        } catch (Throwable t) {
            // The batch must keep going even when this row's bookkeeping cannot.
            CrashLog.note("download started", t);
        }
    }

    private static void downloadStartedInner(long downloadId) {
        if (!running || inFlight != null || index >= queue.size()) {
            return;
        }
        clearAwaiting();
        inFlight = queue.get(index);
        inFlightId = downloadId;
        handler.postDelayed(downloadWatchdog, DOWNLOAD_WATCHDOG_MS);
        paintStrip(host);
    }

    /** The downloader's verdict for the file this row produced. Called by DownloadMonitor. */
    static void note(Context context, long downloadId, boolean success) {
        try {
            noteInner(context, downloadId, success);
        } catch (Throwable t) {
            // The verdict for one file must never close the app in the middle of a batch.
            CrashLog.note("batch verdict", t);
        }
    }

    private static void noteInner(Context context, long downloadId, boolean success) {
        if (!running || inFlight == null) {
            return;
        }
        // Only the download this row asked for may move the queue: a late verdict from an
        // earlier request must not count against the row in front of him now.
        if (downloadId != inFlightId) {
            return;
        }
        handler.removeCallbacks(downloadWatchdog);
        Row row = inFlight;
        inFlight = null;
        inFlightId = -1L;
        if (success) {
            done++;
            if (context != null) {
                markDone(context, folderFor(context, subject), row.key);
            }
        } else {
            failed++;
        }
        index++;
        paintStrip(host);
        handler.postDelayed(nextLater, SETTLE_MS);
    }

    /** A press is a postback, so the page comes back: re-read it, then carry on. */
    private static void afterReload(Scan scan) {
        try {
            afterReloadInner(scan);
        } catch (Throwable t) {
            CrashLog.note("page came back", t);
        }
    }

    private static void afterReloadInner(Scan scan) {
        if (!running) {
            return;
        }
        String pageSubject = folderFor(host, scan.subject);
        if (scan.empty() || !pageSubject.equals(folderFor(host, subject))) {
            // The page is not the course page any more: an expired session or a changed table.
            // Whatever is left stays in the queue, so one tap carries on.
            stop(host, R.string.bulk_stopped_page);
            return;
        }
        current = scan;
        if (awaiting || inFlight != null) {
            return;
        }
        paintStrip(host);
        handler.postDelayed(nextLater, 800L);
    }

    private static void stop(Activity activity, int reason) {
        clearAwaiting();
        handler.removeCallbacks(downloadWatchdog);
        handler.removeCallbacks(nextLater);
        running = false;
        inFlight = null;
        paused = index < queue.size();
        pausedSubject = folderFor(activity, subject);
        notice();
        if (activity != null) {
            android.widget.Toast.makeText(activity, reason, android.widget.Toast.LENGTH_LONG).show();
            paintStrip(activity);
            if (paused) {
                TextView text = (TextView) activity.findViewById(R.id.files_banner_text);
                if (text != null) {
                    text.setText(activity.getString(R.string.bulk_stopped, index, queue.size()));
                }
            }
        }
    }

    private static void finish(Activity activity) {
        clearAwaiting();
        handler.removeCallbacks(downloadWatchdog);
        running = false;
        inFlight = null;
        paused = false;
        finished = true;
        if (activity == null) {
            return;
        }
        TextView text = (TextView) activity.findViewById(R.id.files_banner_text);
        if (text != null) {
            text.setText(summaryText(activity));
        }
        TextView action = (TextView) activity.findViewById(R.id.btn_bulk);
        if (action != null) {
            action.setText(R.string.bulk_action);
        }
        notice();
    }

    /** The screen is going away: the queue is kept, so the next tap carries on. */
    static void detach() {
        web = null;
        host = null;
        if (running) {
            stop(host, R.string.bulk_stopped_left);
        }
    }

    // ------------------------------------------------------------------ what the download uses

    /** The folder this batch writes into, or null when no batch is running. */
    static String folder() {
        return running ? folderFor(host, subject) : null;
    }

    /** True while a batch is running, so its own files wait for Wi-Fi when he asked for that. */
    static boolean wifiOnly() {
        return running && wifiOnly;
    }

    // ------------------------------------------------------------------ names and memory

    /**
     * The folder the files land in: the page's own «المادة:» line, with the characters a file name
     * cannot hold removed. An unnamed page falls back to a plain label rather than a broken name.
     */
    static String folderFor(Context context, String raw) {
        String name = raw == null ? "" : raw.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (name.length() > 60) {
            name = name.substring(0, 60).trim();
        }
        if (name.length() == 0) {
            name = context == null ? "" : context.getString(R.string.bulk_default_folder);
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
