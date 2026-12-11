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
        final String link;
        final String card;
        final String page;

        NameHint(String link, String card, String page) {
            this.link = link == null ? "" : link;
            this.card = card == null ? "" : card;
            this.page = page == null ? "" : page;
        }

        static final NameHint EMPTY = new NameHint("", "", "");
    }

    /** Starts the download off the UI thread; the toast reports how it ended. */
    static void start(final Activity activity, final String url, final String userAgent,
                      final String contentDisposition, final String mimeType, final String referer) {
        start(activity, url, userAgent, contentDisposition, mimeType, referer, NameHint.EMPTY);
    }

    /** Starts the download off the UI thread, naming it from what the page showed. */
    static void start(final Activity activity, final String url, final String userAgent,
                      final String contentDisposition, final String mimeType, final String referer,
                      final NameHint hint) {
        if (activity == null || url == null) {
            return;
        }
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            return;
        }
        final Activity target = activity;
        final String pageUrl = referer;
        final NameHint shown = hint == null ? NameHint.EMPTY : hint;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String saved = null;
                try {
                    saved = fetch(target, url, userAgent, contentDisposition, mimeType, pageUrl, shown);
                } catch (Throwable t) {
                    saved = null;
                }
                if (saved == null) {
                    toast(target, target.getString(R.string.file_unsupported_body));
                } else {
                    toast(target, target.getString(R.string.download_saved, saved));
                }
            }
        }).start();
    }

    /** One request that resolves the real headers, then one stream that writes the file. */
    private static String fetch(Activity activity, String url, String userAgent,
                                String contentDisposition, String mimeType, String referer,
                                NameHint hint) throws Exception {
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
            if (cookie == null || cookie.length() == 0) {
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

            InputStream in = new BufferedInputStream(connection.getInputStream(), 65536);
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    return writeToMediaStore(activity, in, name, type);
                }
                return writeToFolder(activity, in, name);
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
    private static String writeToMediaStore(Context context, InputStream in, String name, String type)
            throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String unique = uniqueMediaName(resolver, name);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, unique);
        values.put(MediaStore.Downloads.MIME_TYPE, type);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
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
                copy(in, out);
            } finally {
                closeQuietly(out);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(item, done, null, null);
            return unique;
        } catch (Throwable t) {
            try {
                resolver.delete(item, null, null);
            } catch (Throwable ignored) {
            }
            throw t instanceof Exception ? (Exception) t : new Exception(t);
        }
    }

    /** Android 9 and older: the app's own Downloads folder, which needs no permission either. */
    private static String writeToFolder(Context context, InputStream in, String name) throws Exception {
        File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) {
            dir = new File(context.getFilesDir(), "downloads");
        }
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        File target = uniqueFile(dir, name);
        OutputStream out = new BufferedOutputStream(new FileOutputStream(target), 65536);
        try {
            copy(in, out);
        } finally {
            closeQuietly(out);
        }
        return target.getName();
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buffer = new byte[65536];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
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

        // 1-2: the server's own filename, RFC 5987 first, then the plain parameter.
        String extended = clean(nameFromDispositionExtended(contentDisposition));
        if (usable(extended)) {
            name = extended;
            ownExtension = extensionOf(extended);
        }
        if (name.length() == 0) {
            String plain = clean(nameFromDispositionPlain(contentDisposition));
            if (usable(plain)) {
                name = plain;
                ownExtension = extensionOf(plain);
            }
        }

        // 3-5: what the page shows, which is the name he knows the file by on the platform.
        if (name.length() == 0 && hint != null) {
            String[] shown = {hint.link, hint.card, hint.page};
            for (int i = 0; i < shown.length && name.length() == 0; i++) {
                String candidate = clean(shown[i]);
                if (!usable(candidate)) {
                    continue;
                }
                name = candidate;
                ownExtension = knownExtensionOf(candidate);
            }
        }

        // 6: the last URL segment.
        if (name.length() == 0 && usable(fromUrl)) {
            name = fromUrl;
            ownExtension = urlExtension;
        }

        // 7: the clock.
        if (name.length() == 0) {
            name = "DTU-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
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
    private static String uniqueMediaName(ContentResolver resolver, String name) {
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
