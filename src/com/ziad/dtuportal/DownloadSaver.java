package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Saves a file the portal handed to the WebView, keeping the name the server gave it.
 *
 * <p>Android's DownloadManager turns anything the server labels application/octet-stream without a
 * filename into "File.bin", and it fails outright when the same name is already in Downloads. This
 * asks the server once for the real headers, and when those carry no usable name (the portal sends
 * "file.pdf" for every lecture) it uses the words the page shows where he tapped, then the URL, then
 * the clock. It streams the bytes itself with the session cookie attached, so a file behind the login
 * downloads under the name he sees on the platform.
 */
final class DownloadSaver {

    private static final Map<String, String> EXTENSIONS = new HashMap<String, String>();

    static {
        EXTENSIONS.put("application/pdf", "pdf");
        EXTENSIONS.put("application/zip", "zip");
        EXTENSIONS.put("application/x-zip-compressed", "zip");
        EXTENSIONS.put("application/msword", "doc");
        EXTENSIONS.put("application/vnd.ms-word", "doc");
        EXTENSIONS.put("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx");
        EXTENSIONS.put("application/vnd.ms-excel", "xls");
        EXTENSIONS.put("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx");
        EXTENSIONS.put("application/vnd.ms-powerpoint", "ppt");
        EXTENSIONS.put("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx");
        EXTENSIONS.put("application/rtf", "rtf");
        EXTENSIONS.put("text/plain", "txt");
        EXTENSIONS.put("text/csv", "csv");
        EXTENSIONS.put("text/html", "html");
        EXTENSIONS.put("application/json", "json");
        EXTENSIONS.put("image/jpeg", "jpg");
        EXTENSIONS.put("image/png", "png");
        EXTENSIONS.put("image/gif", "gif");
        EXTENSIONS.put("image/webp", "webp");
        EXTENSIONS.put("image/svg+xml", "svg");
        EXTENSIONS.put("audio/mpeg", "mp3");
        EXTENSIONS.put("audio/mp4", "m4a");
        EXTENSIONS.put("audio/ogg", "ogg");
        EXTENSIONS.put("audio/wav", "wav");
        EXTENSIONS.put("video/mp4", "mp4");
        EXTENSIONS.put("video/webm", "webm");
        EXTENSIONS.put("video/quicktime", "mov");
        EXTENSIONS.put("application/vnd.android.package-archive", "apk");
    }

    /**
     * Names a server or a page invents for a file it will not name. They are never the answer: the
     * lecture title the page shows is, even if it has to be taken from the row he tapped.
     */
    private static final java.util.Set<String> GENERIC_NAMES =
            new java.util.HashSet<String>(java.util.Arrays.asList(
                    "file", "files", "file attachment", "attachment", "attachments", "download",
                    "downloads", "download file", "downloadfile", "getfile", "get file", "viewfile",
                    "view file", "document", "documents", "doc", "unnamed", "untitled", "index",
                    "default", "blob", "tmp", "temp", "content", "material", "materials",
                    "upload", "uploads", "data", "output", "result", "new file", "no name",
                    "ملف", "ملفات", "تحميل", "تنزيل", "تحميل الملف", "تنزيل الملف", "اضغط هنا",
                    "هنا", "عرض", "فتح", "المزيد", "مرفق", "مرفقات", "وثيقة", "مستند", "الملف"));

    /** Extensions a title may legitimately carry already; anything else is part of the title. */
    private static final java.util.Set<String> FILE_EXTENSIONS =
            new java.util.HashSet<String>(java.util.Arrays.asList(
                    "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "rtf", "txt", "csv",
                    "zip", "rar", "7z", "png", "jpg", "jpeg", "gif", "webp", "svg", "mp3",
                    "m4a", "ogg", "wav", "mp4", "webm", "mov", "apk", "html", "htm", "json",
                    "xml", "odt", "ods", "odp"));

    private DownloadSaver() {
    }

    /** What the page showed where the download came from, in the order it is trusted. */
    static final class NameHint {
        /** The words of the exact link or button he pressed. */
        final String link;
        /** The nearest row, cell or card heading that belongs to that link. */
        final String card;
        /** The nearest block around it that carries its own label. */
        final String block;
        /** The page title, which is usually the site name and therefore the weakest hint. */
        final String page;

        NameHint(String link, String card, String page) {
            this(link, card, "", page);
        }

        NameHint(String link, String card, String block, String page) {
            this.link = link == null ? "" : link;
            this.card = card == null ? "" : card;
            this.block = block == null ? "" : block;
            this.page = page == null ? "" : page;
        }

        static final NameHint EMPTY = new NameHint("", "", "", "");
    }

    /** What a running download reports: the notification is drawn from these calls. */
    interface Listener {
        void onProgress(String name, long done, long total, String where);

        void onDone(String name, Uri uri, String mime, String where);

        void onFailed(String name);

        /** The same, with the reason the file did not arrive, when there is one to give. */
        default void onFailed(String name, String why) {
            onFailed(name);
        }
    }

    /** A finished file: the name it kept, how to read it, its type, and where it was saved. */
    static final class Result {
        final String name;
        final Uri uri;
        final String mime;
        final String where;

        Result(String name, Uri uri, String mime, String where) {
            this.name = name;
            this.uri = uri;
            this.mime = mime;
            this.where = where;
        }
    }

    /** Starts a download in the service, so it keeps going after he leaves the screen. */
    static boolean start(Context context, String url, String userAgent, String contentDisposition,
                      String mimeType, String referer) {
        return start(context, url, userAgent, contentDisposition, mimeType, referer, NameHint.EMPTY);
    }

    static boolean start(Context context, String url, String userAgent, String contentDisposition,
                      String mimeType, String referer, NameHint hint) {
        if (context == null || url == null) {
            return false;
        }
        return DownloadService.start(context, url, userAgent, contentDisposition, mimeType, referer,
                hint);
    }

    /** The download itself: called by the service on its own thread. */
    static void run(Context context, String url, String userAgent, String contentDisposition,
                    String mimeType, String referer, NameHint hint, Listener listener) {
        run(context, url, userAgent, contentDisposition, mimeType, referer, hint, listener, null);
    }

    /**
     * The same, into a folder under Downloads when a course batch asked for one, so a file the
     * service takes over still lands with its subject instead of in the Downloads root.
     */
    static void run(Context context, String url, String userAgent, String contentDisposition,
                    String mimeType, String referer, NameHint hint, Listener listener, String folder) {
        final String[] state = new String[]{""};
        final String[] why = new String[]{""};
        try {
            Result result = fetch(context, url, userAgent, contentDisposition, mimeType, referer,
                    hint == null ? NameHint.EMPTY : hint, listener, state, folder, why);
            if (result == null) {
                listener.onFailed(state[0], why[0]);
                return;
            }
            listener.onDone(result.name, result.uri, result.mime, result.where);
        } catch (Throwable t) {
            listener.onFailed(state[0], why[0].length() > 0 ? why[0] : "exception");
        }
    }

    /** What the server says it is sending, asked before the system downloader takes over. */
    static final class Probe {
        /** The answer was the file itself. */
        static final int OK = 0;
        /** The server answered with a page, and no session cookie was sent at all. */
        static final int NO_SESSION = 1;
        /** A session cookie was sent and the server still answered with a page: it has ended. */
        static final int SESSION_ENDED = 2;
        /** The server refused the request outright. */
        static final int HTTP_ERROR = 3;

        final String name;
        final String mime;
        final int reason;
        final int status;

        Probe(String name, String mime, int reason, int status) {
            this.name = name;
            this.mime = mime;
            this.reason = reason;
            this.status = status;
        }
    }

    /**
     * One look at the server's headers, and at its first bytes when the type says nothing, so the
     * system downloader can be told the file's real name and type before it starts. It saves
     * nothing: the connection is dropped once the answer is known. Null means the server could
     * not be reached, and the download goes ahead with the names the page provided; a Probe with
     * no name means the server answered with a page instead of a file, and nothing should start.
     */
    static Probe probe(String url, String userAgent, String contentDisposition, String mimeType,
                       String referer, NameHint hint) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(true);
            // Short on purpose: this is one look at the headers, and the download itself waits
            // behind it. A slow server costs ten seconds, not a minute.
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (userAgent != null && userAgent.length() > 0) {
                connection.setRequestProperty("User-Agent", userAgent);
            }
            if (referer != null && referer.length() > 0) {
                connection.setRequestProperty("Referer", referer);
            }
            String cookie = CookieManager.getInstance().getCookie(url);
            if ((cookie == null || cookie.length() == 0) && isUniversityUrl(url)) {
                cookie = CookieManager.getInstance().getCookie(referer);
            }
            if (cookie != null && cookie.length() > 0) {
                connection.setRequestProperty("Cookie", cookie);
            }
            if (FilesStore.isDriveApiUrl(url)) {
                FilesStore.applyKeyHeaders(connection);
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                return new Probe(null, null, Probe.HTTP_ERROR, status);
            }
            String responseType = connection.getContentType();
            if (responseType != null) {
                int semicolon = responseType.indexOf(';');
                if (semicolon > 0) {
                    responseType = responseType.substring(0, semicolon);
                }
                responseType = responseType.trim().toLowerCase(Locale.US);
            }
            if ("text/html".equals(responseType) || "application/xhtml+xml".equals(responseType)) {
                // A sign-in page instead of the file. Downloading it would save a web page under a
                // lecture's name, so the download is refused rather than started, and the reason
                // says whether a session was sent at all: that is the difference between a phone
                // that never signed in and a session the server has ended.
                boolean noCookie = cookie == null || cookie.length() == 0;
                return new Probe(null, null,
                        noCookie && isUniversityUrl(url) ? Probe.NO_SESSION
                                : (noCookie ? Probe.HTTP_ERROR : Probe.SESSION_ENDED), status);
            }
            String header = connection.getHeaderField("Content-Disposition");
            if (header == null || header.trim().length() == 0) {
                header = contentDisposition;
            }
            String finalUrl = connection.getURL() == null ? url : connection.getURL().toString();
            String type = responseType != null && responseType.length() > 0 ? responseType
                    : (mimeType != null ? mimeType : "");
            String name = resolveName(header, type, finalUrl, url, hint);
            BufferedInputStream in = new BufferedInputStream(connection.getInputStream(), 8192);
            try {
                Sniffed sniffed = sniffHead(in);
                if (sniffed != null) {
                    if (type.length() == 0 || "application/octet-stream".equals(type)
                            || "binary/octet-stream".equals(type)) {
                        type = sniffed.mime;
                    }
                    name = withRealExtension(name, sniffed.extension);
                }
            } finally {
                closeQuietly(in);
            }
            return new Probe(name, type, Probe.OK, status);
        } catch (Throwable t) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** One request that resolves the real headers, then one stream that writes the file. */
    private static Result fetch(Context context, String url, String userAgent,
                                String contentDisposition, String mimeType, String referer,
                                NameHint hint, Listener listener, String[] state, String folder,
                                String[] why)
            throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (userAgent != null && userAgent.length() > 0) {
                connection.setRequestProperty("User-Agent", userAgent);
            }
            if (referer != null && referer.length() > 0) {
                connection.setRequestProperty("Referer", referer);
            }
            String cookie = CookieManager.getInstance().getCookie(url);
            // The referer's cookie is the portal's session. It is only ever handed to a
            // university host: a download link that points somewhere else gets no cookie at all.
            if ((cookie == null || cookie.length() == 0) && isUniversityUrl(url)) {
                cookie = CookieManager.getInstance().getCookie(referer);
            }
            if (cookie != null && cookie.length() > 0) {
                connection.setRequestProperty("Cookie", cookie);
            }
            // Drive asks for the app's identity; the portal and everything else never see it.
            if (FilesStore.isDriveApiUrl(url)) {
                FilesStore.applyKeyHeaders(connection);
            }

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                why[0] = "HTTP " + status;
                return null;
            }
            String responseType = connection.getContentType();
            if (responseType != null) {
                int semicolon = responseType.indexOf(';');
                if (semicolon > 0) {
                    responseType = responseType.substring(0, semicolon);
                }
                responseType = responseType.trim().toLowerCase(Locale.US);
            }
            // A login page instead of the file: say so rather than saving HTML as a lecture.
            if ("text/html".equals(responseType) || "application/xhtml+xml".equals(responseType)) {
                why[0] = "HTML instead of a file";
                return null;
            }

            String header = connection.getHeaderField("Content-Disposition");
            if (header == null || header.trim().length() == 0) {
                header = contentDisposition;
            }
            String finalUrl = connection.getURL() == null ? url : connection.getURL().toString();
            String name = resolveName(header, responseType != null ? responseType : mimeType,
                    finalUrl, url, hint);
            String type = responseType != null && responseType.length() > 0 ? responseType
                    : (mimeType != null && mimeType.length() > 0 ? mimeType : "application/octet-stream");
            state[0] = name;

            long total = connection.getContentLength();
            String where = Build.VERSION.SDK_INT >= 29
                    ? context.getString(R.string.download_where_downloads)
                    : context.getString(R.string.download_where_folder,
                            DownloadFileProvider.folder(context).getAbsolutePath());
            listener.onProgress(name, 0L, total, where);

            BufferedInputStream in = new BufferedInputStream(connection.getInputStream(), 65536);
            try {
                // The portal labels many files application/octet-stream and sends no name, which is
                // how a lecture used to arrive as .bin. The first bytes say what the file really is.
                Sniffed sniffed = sniffHead(in);
                if (sniffed != null) {
                    if (type.length() == 0 || "application/octet-stream".equals(type)
                            || "binary/octet-stream".equals(type)) {
                        type = sniffed.mime;
                    }
                    name = withRealExtension(name, sniffed.extension);
                    state[0] = name;
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    return writeToMediaStore(context, in, name, type, listener, total, where, folder);
                }
                return writeToFolder(context, in, name, type, listener, total, where, folder);
            } finally {
                closeQuietly(in);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Android 10 and later: a public Downloads entry of our own, no permission needed. */
    private static Result writeToMediaStore(Context context, InputStream in, String name, String type,
                                            Listener listener, long total, String where, String folder)
            throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String unique = uniqueMediaName(resolver, name);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, unique);
        values.put(MediaStore.Downloads.MIME_TYPE, type);
        values.put(MediaStore.Downloads.RELATIVE_PATH, folder == null || folder.length() == 0
                ? Environment.DIRECTORY_DOWNLOADS
                : Environment.DIRECTORY_DOWNLOADS + "/" + folder);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri item = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (item == null) {
            return null;
        }
        try {
            OutputStream out = resolver.openOutputStream(item);
            if (out == null) {
                resolver.delete(item, null, null);
                return null;
            }
            try {
                copy(in, out, listener, unique, total, where);
            } finally {
                closeQuietly(out);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(item, done, null, null);
            return new Result(unique, item, type, where);
        } catch (Throwable t) {
            try {
                resolver.delete(item, null, null);
            } catch (Throwable ignored) {
            }
            throw t instanceof Exception ? (Exception) t : new Exception(t);
        }
    }

    /** Android 9 and older: the app's own Downloads folder, which needs no permission either. */
    private static Result writeToFolder(Context context, InputStream in, String name, String type,
                                        Listener listener, long total, String where, String folder)
            throws Exception {
        File dir = DownloadFileProvider.folder(context);
        if (folder != null && folder.length() > 0) {
            dir = new File(dir, folder);
        }
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        File target = uniqueFile(dir, name);
        OutputStream out = new BufferedOutputStream(new FileOutputStream(target), 65536);
        boolean complete = false;
        try {
            copy(in, out, listener, target.getName(), total, where);
            complete = true;
        } finally {
            closeQuietly(out);
            if (!complete) {
                // The download was interrupted: a half file in his folder is worse than none.
                try {
                    target.delete();
                } catch (Throwable ignored) {
                }
            }
        }
        return new Result(target.getName(), DownloadFileProvider.uriFor(context, target), type, where);
    }

    /** True when the download itself lives on one of the university hosts. */
    static boolean isUniversityUrl(String url) {
        try {
            String host = android.net.Uri.parse(url).getHost();
            return host != null && WebActivity.isUniversityHost(host);
        } catch (Throwable t) {
            return false;
        }
    }

    /** What the first bytes of a file say it is, whatever the server claimed. */
    private static final class Sniffed {
        final String mime;
        final String extension;

        Sniffed(String mime, String extension) {
            this.mime = mime;
            this.extension = extension;
        }
    }

    /** Reads the opening bytes and puts them back, so the file is written whole. */
    private static Sniffed sniffHead(BufferedInputStream in) {
        byte[] head = new byte[4096];
        int length = 0;
        try {
            in.mark(head.length);
            while (length < head.length) {
                int read = in.read(head, length, head.length - length);
                if (read <= 0) {
                    break;
                }
                length += read;
            }
            in.reset();
        } catch (Throwable t) {
            return null;
        }
        return sniff(head, length);
    }

    private static Sniffed sniff(byte[] head, int length) {
        if (head == null || length < 4) {
            return null;
        }
        if (startsWith(head, length, "%PDF")) {
            return new Sniffed("application/pdf", "pdf");
        }
        if ((head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
            return new Sniffed("image/png", "png");
        }
        if ((head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return new Sniffed("image/jpeg", "jpg");
        }
        if (startsWith(head, length, "GIF8")) {
            return new Sniffed("image/gif", "gif");
        }
        if (length >= 12 && startsWith(head, length, "RIFF") && head[8] == 'W'
                && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
            return new Sniffed("image/webp", "webp");
        }
        if (startsWith(head, length, "Rar!")) {
            return new Sniffed("application/vnd.rar", "rar");
        }
        if ((head[0] & 0xFF) == 0x37 && (head[1] & 0xFF) == 0x7A && (head[2] & 0xFF) == 0xBC
                && (head[3] & 0xFF) == 0xAF) {
            return new Sniffed("application/x-7z-compressed", "7z");
        }
        if (startsWith(head, length, "OggS")) {
            return new Sniffed("audio/ogg", "ogg");
        }
        if (startsWith(head, length, "ID3") || ((head[0] & 0xFF) == 0xFF
                && (head[1] & 0xFF) == 0xFB)) {
            return new Sniffed("audio/mpeg", "mp3");
        }
        if (length >= 12 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
            boolean quickTime = head[8] == 'q' && head[9] == 't';
            return new Sniffed(quickTime ? "video/quicktime" : "video/mp4",
                    quickTime ? "mov" : "mp4");
        }
        if ((head[0] & 0xFF) == 0x1A && (head[1] & 0xFF) == 0x45 && (head[2] & 0xFF) == 0xDF
                && (head[3] & 0xFF) == 0xA3) {
            return new Sniffed("video/webm", "webm");
        }
        if (head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4) {
            String text = ascii(head, length);
            if (text.contains("word/")) {
                return new Sniffed(
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "docx");
            }
            if (text.contains("xl/")) {
                return new Sniffed(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx");
            }
            if (text.contains("ppt/")) {
                return new Sniffed(
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        "pptx");
            }
            return new Sniffed("application/zip", "zip");
        }
        if ((head[0] & 0xFF) == 0xD0 && (head[1] & 0xFF) == 0xCF && (head[2] & 0xFF) == 0x11
                && (head[3] & 0xFF) == 0xE0) {
            String text = ascii(head, length);
            if (text.contains("WordDocument")) {
                return new Sniffed("application/msword", "doc");
            }
            if (text.contains("Workbook") || text.contains("Book")) {
                return new Sniffed("application/vnd.ms-excel", "xls");
            }
            if (text.contains("PowerPoint")) {
                return new Sniffed("application/vnd.ms-powerpoint", "ppt");
            }
            return new Sniffed("application/msword", "doc");
        }
        return null;
    }

    private static boolean startsWith(byte[] head, int length, String text) {
        if (length < text.length()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (head[i] != (byte) text.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static String ascii(byte[] head, int length) {
        try {
            return new String(head, 0, length, "ISO-8859-1");
        } catch (Throwable t) {
            return "";
        }
    }

    /** Puts the real extension on a name that had none, or the placeholder ".bin". */
    private static String withRealExtension(String name, String extension) {
        if (extension == null || extension.length() == 0) {
            return name;
        }
        String current = extensionOf(name);
        if (current.length() == 0) {
            return name + "." + extension;
        }
        if ("bin".equalsIgnoreCase(current)) {
            return name.substring(0, name.length() - current.length()) + extension;
        }
        return name;
    }

    /** Writes the file and reports how much has arrived, at most a few times a second. */
    private static long copy(InputStream in, OutputStream out, Listener listener, String name,
                             long total, String where) throws Exception {
        byte[] buffer = new byte[65536];
        long done = 0L;
        long last = 0L;
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
            done += read;
            long now = System.currentTimeMillis();
            if (listener != null && now - last >= 150L) {
                last = now;
                listener.onProgress(name, done, total, where);
            }
        }
        out.flush();
        if (listener != null) {
            listener.onProgress(name, done, total > 0L ? total : done, where);
        }
        return done;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void toast(final Activity activity, final String message) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    /**
     * The name the file should keep. In order: the server's filename* header, its plain filename
     * header, the text or title of the link he tapped, the heading of the card or row that link
     * sits in, the title of the page, the last URL segment, then the clock. A name the portal makes
     * up ("file.pdf", "download", "تحميل") is not a name, so it never wins over the words the page
     * itself shows. The extension comes from the name, else the content type, else the URL, so a
     * lecture is never saved as ".bin".
     */
    static String resolveName(String contentDisposition, String contentType, String finalUrl,
                              String originalUrl, NameHint hint) {
        String typeExtension = extensionForType(contentType);
        String fromUrl = clean(nameFromUrl(finalUrl));
        if (fromUrl.length() == 0) {
            fromUrl = clean(nameFromUrl(originalUrl));
        }
        String urlExtension = extensionOf(fromUrl);

        String name = "";
        String ownExtension = "";

        // 1-3: the file's own label on the page, closest first. The page title is not in this
        // group on purpose: on this platform it is the site name, and the site must never win
        // over the name of the file he pressed.
        if (hint != null) {
            String[] shown = {hint.link, hint.card, hint.block};
            for (int i = 0; i < shown.length && name.length() == 0; i++) {
                String candidate = clean(shown[i]);
                if (!usable(candidate)) {
                    continue;
                }
                name = candidate;
                ownExtension = knownExtensionOf(candidate);
            }
        }

        // 4-5: the server's own filename, RFC 5987 first, then the plain parameter.
        if (name.length() == 0) {
            String extended = clean(nameFromDispositionExtended(contentDisposition));
            if (usable(extended)) {
                name = extended;
                ownExtension = extensionOf(extended);
            }
        }
        if (name.length() == 0) {
            String plain = clean(nameFromDispositionPlain(contentDisposition));
            if (usable(plain)) {
                name = plain;
                ownExtension = extensionOf(plain);
            }
        }

        // 6: the last URL segment, unless it is a token the server made up for the link.
        if (name.length() == 0 && usable(fromUrl) && !looksOpaque(fromUrl)) {
            name = fromUrl;
            ownExtension = urlExtension;
        }

        // 7: nothing names this file. Plain "file" plus the real extension, as he asked: never the
        // platform name from the page title, and never the opaque token out of the URL.
        if (name.length() == 0) {
            name = "file";
            ownExtension = "";
        }
        if (ownExtension.length() > 0) {
            return name;
        }
        String fallback = typeExtension.length() > 0 ? typeExtension : urlExtension;
        if (fallback.length() == 0) {
            fallback = "bin";
        }
        return name + "." + fallback;
    }

    /** RFC 5987: filename*=UTF-8''%D9%85%D8%AD... */
    private static String nameFromDispositionExtended(String header) {
        if (header == null || header.trim().length() == 0) {
            return "";
        }
        String value = header.trim();
        int extended = value.toLowerCase(Locale.US).indexOf("filename*=");
        if (extended < 0) {
            return "";
        }
        String rest = value.substring(extended + 10);
        int semicolon = rest.indexOf(';');
        if (semicolon >= 0) {
            rest = rest.substring(0, semicolon);
        }
        rest = rest.trim();
        if (rest.startsWith("\"") && rest.endsWith("\"") && rest.length() > 1) {
            rest = rest.substring(1, rest.length() - 1);
        }
        int quote = rest.indexOf("''");
        if (quote >= 0) {
            rest = rest.substring(quote + 2);
        }
        try {
            String decoded = URLDecoder.decode(rest, "UTF-8");
            return decoded.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** The plain filename= parameter, which most servers still send. */
    private static String nameFromDispositionPlain(String header) {
        if (header == null || header.trim().length() == 0) {
            return "";
        }
        String value = header.trim();
        int plain = value.toLowerCase(Locale.US).indexOf("filename=");
        if (plain < 0) {
            return "";
        }
        String rest = value.substring(plain + 9);
        int semicolon = rest.indexOf(';');
        if (semicolon >= 0) {
            rest = rest.substring(0, semicolon);
        }
        rest = rest.trim();
        if (rest.startsWith("\"") && rest.endsWith("\"") && rest.length() > 1) {
            rest = rest.substring(1, rest.length() - 1);
        }
        try {
            return URLDecoder.decode(rest, "UTF-8").trim();
        } catch (Throwable ignored) {
            return rest.trim();
        }
    }

    private static String nameFromUrl(String url) {
        if (url == null) {
            return "";
        }
        try {
            Uri parsed = Uri.parse(url);
            String path = parsed.getPath();
            if (path == null) {
                return "";
            }
            int slash = path.lastIndexOf('/');
            String segment = slash >= 0 ? path.substring(slash + 1) : path;
            if (segment.length() == 0) {
                return "";
            }
            return URLDecoder.decode(segment, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String extension = name.substring(dot + 1).trim();
        if (extension.length() == 0 || extension.length() > 8) {
            return "";
        }
        for (int i = 0; i < extension.length(); i++) {
            char c = extension.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                return "";
            }
        }
        return extension;
    }

    private static String extensionForType(String contentType) {
        if (contentType == null) {
            return "";
        }
        String type = contentType.trim().toLowerCase(Locale.US);
        int semicolon = type.indexOf(';');
        if (semicolon > 0) {
            type = type.substring(0, semicolon).trim();
        }
        String known = EXTENSIONS.get(type);
        if (known != null) {
            return known;
        }
        if (type.startsWith("image/") || type.startsWith("audio/") || type.startsWith("video/")
                || type.startsWith("text/")) {
            String guessed = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
            if (guessed != null && guessed.length() > 0) {
                return guessed;
            }
            int slash = type.indexOf('/');
            if (slash > 0) {
                String tail = type.substring(slash + 1).trim();
                if (tail.length() > 0 && tail.length() <= 5) {
                    return tail;
                }
            }
        }
        return "";
    }

    /**
     * Whether a candidate is a real name rather than a placeholder: not empty, not "file" or
     * "تحميل" or a bare number, once the extension and any "(1)" are taken off.
     */
    private static boolean usable(String name) {
        if (name == null || name.length() == 0) {
            return false;
        }
        String base = name;
        String extension = extensionOf(base);
        if (extension.length() > 0) {
            base = base.substring(0, base.length() - extension.length() - 1);
        }
        base = base.replace('_', ' ').replace('-', ' ').replace('(', ' ').replace(')', ' ')
                .replaceAll("[^\\p{L}\\p{N} ]", " ")
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.US);
        if (base.length() == 0) {
            return false;
        }
        if (GENERIC_NAMES.contains(base)) {
            return false;
        }
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (!Character.isDigit(c) && c != ' ') {
                return true;
            }
        }
        return false;
    }

    /**
     * A name the server invented for the link rather than for the file: a long run of letters and
     * digits with no spaces, like the encrypted f= parameter the portal puts in its download URLs.
     * It is never the file's name, so it is never used as one.
     */
    private static boolean looksOpaque(String name) {
        if (name == null || name.length() < 20) {
            return false;
        }
        String base = name;
        String extension = extensionOf(base);
        if (extension.length() > 0) {
            base = base.substring(0, base.length() - extension.length() - 1);
        }
        if (base.length() < 20 || base.indexOf(' ') >= 0) {
            return false;
        }
        int digits = 0;
        int upper = 0;
        int lower = 0;
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c >= '0' && c <= '9') {
                digits++;
            } else if (c >= 'A' && c <= 'Z') {
                upper++;
            } else if (c >= 'a' && c <= 'z') {
                lower++;
            } else if (c != '_' && c != '-' && c != '=' && c != '+' && c != '/') {
                return false;
            }
        }
        return digits > 0 && upper > 0 && lower > 0;
    }

    /** The extension a title already ends with, but only when it is one files really use. */
    private static String knownExtensionOf(String name) {
        String extension = extensionOf(name);
        if (extension.length() == 0) {
            return "";
        }
        return FILE_EXTENSIONS.contains(extension.toLowerCase(Locale.US)) ? extension : "";
    }

    /** No path separators, no control characters, no leading dots, a sane length. */
    private static String clean(String name) {
        if (name == null) {
            return "";
        }
        String value = name.replace('\\', '_').replace('/', '_');
        StringBuilder builder = new StringBuilder(value.length());
        boolean lastSpace = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\u00A0') {
                c = ' ';
            }
            if (c < 32 || c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>'
                    || c == '|') {
                builder.append('_');
                lastSpace = false;
            } else if (c == ' ' || c == '\t') {
                if (!lastSpace) {
                    builder.append(' ');
                }
                lastSpace = true;
            } else {
                builder.append(c);
                lastSpace = false;
            }
        }
        value = builder.toString().trim();
        while (value.length() > 0 && (value.endsWith(".") || value.endsWith(" "))) {
            value = value.substring(0, value.length() - 1).trim();
        }
        while (value.startsWith(".")) {
            value = value.substring(1);
        }
        if (value.length() > 120) {
            String extension = extensionOf(value);
            String base = extension.length() > 0
                    ? value.substring(0, value.length() - extension.length() - 1) : value;
            int keep = Math.max(1, 120 - (extension.length() > 0 ? extension.length() + 1 : 0));
            value = base.substring(0, Math.min(base.length(), keep))
                    + (extension.length() > 0 ? "." + extension : "");
        }
        return value;
    }

    /** Downloads never overwrite: a second copy of the same name gets " (1)" before the extension. */
    static String uniqueMediaName(ContentResolver resolver, String name) {
        String candidate = name;
        for (int index = 1; index < 100; index++) {
            if (!mediaNameExists(resolver, candidate)) {
                return candidate;
            }
            candidate = withSuffix(name, index);
        }
        return withSuffix(name, (int) (System.currentTimeMillis() % 1000));
    }

    private static boolean mediaNameExists(ContentResolver resolver, String name) {
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String[] projection = new String[]{MediaStore.Downloads._ID};
        String selection = MediaStore.Downloads.DISPLAY_NAME + "=?";
        String[] args = new String[]{name};
        android.database.Cursor cursor = null;
        try {
            cursor = resolver.query(collection, projection, selection, args, null);
            return cursor != null && cursor.moveToFirst();
        } catch (Throwable t) {
            return false;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        for (int index = 1; index < 100 && candidate.exists(); index++) {
            candidate = new File(dir, withSuffix(name, index));
        }
        return candidate;
    }

    private static String withSuffix(String name, int index) {
        String extension = extensionOf(name);
        if (extension.length() == 0) {
            return name + " (" + index + ")";
        }
        String base = name.substring(0, name.length() - extension.length() - 1);
        return base + " (" + index + ")." + extension;
    }

    /** Kept for the one place a name has to be URL-encoded again. */
    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Throwable t) {
            return value;
        }
    }
}
