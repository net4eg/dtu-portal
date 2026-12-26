package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The list of what sits in the shared Drive folder, and the copy of the last good list that
 * lives on the phone.
 *
 * The folder is public to anyone holding its link, so the app reads it with a plain API key:
 * no account, no sign-in, nothing about him leaves the phone. The whole response is kept as
 * one line per file, which is what the offline copy stores too, so the offline list is read
 * by exactly the same parser as the live one.
 */
final class FilesStore {

    private static final String PREFS = "dtu_files_cache";
    private static final String FOLDER_MIME = "application/vnd.google-apps.folder";
    private static final int MAX_PAGES = 5;

    /** One file or one folder. */
    static final class Item {
        final String id;
        final String name;
        final String mimeType;
        final long size;
        final long modified;
        final String webLink;

        Item(String id, String name, String mimeType, long size, long modified, String webLink) {
            this.id = id;
            this.name = name;
            this.mimeType = mimeType == null ? "" : mimeType;
            this.size = size;
            this.modified = modified;
            this.webLink = webLink == null ? "" : webLink;
        }

        boolean isFolder() {
            return FOLDER_MIME.equals(mimeType);
        }

        boolean isPdf() {
            return "application/pdf".equals(mimeType);
        }

        boolean isImage() {
            return mimeType.startsWith("image/");
        }
    }

    /** What the screen shows: the files, and whether they came from the phone's copy. */
    static final class Listing {
        final List<Item> items;
        final long fetchedAt;
        final boolean fromCache;
        /** True when the folder holds more files than the page cap allowed us to read. */
        final boolean capped;

        Listing(List<Item> items, long fetchedAt, boolean fromCache) {
            this(items, fetchedAt, fromCache, false);
        }

        Listing(List<Item> items, long fetchedAt, boolean fromCache, boolean capped) {
            this.items = items;
            this.fetchedAt = fetchedAt;
            this.fromCache = fromCache;
            this.capped = capped;
        }
    }

    private FilesStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The phone's copy of the last good list for a folder, or null when there is none. */
    static Listing cached(Context context, String folderId) {
        SharedPreferences prefs = prefs(context);
        String body = prefs.getString("list_" + folderId, null);
        if (body == null) {
            return null;
        }
        try {
            return new Listing(parse(body), prefs.getLong("at_" + folderId, 0L), true,
                    prefs.getBoolean("capped_" + folderId, false));
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Asks Drive for the folder's contents, newest first with the folders on top, and keeps a
     * copy on the phone. Throws when the call fails, so the screen can fall back to the copy.
     */
    static Listing fetch(Context context, String folderId) throws IOException {
        boolean[] capped = new boolean[]{false};
        String body = fetchBody(folderId, capped);
        List<Item> items = parse(body);
        prefs(context).edit()
                .putString("list_" + folderId, body)
                .putLong("at_" + folderId, System.currentTimeMillis())
                // The copy he sees offline has to say the same thing about being incomplete.
                .putBoolean("capped_" + folderId, capped[0])
                .apply();
        return new Listing(items, System.currentTimeMillis(), false, capped[0]);
    }

    private static String fetchBody(String folderId, boolean[] capped) throws IOException {
        StringBuilder lines = new StringBuilder();
        String pageToken = "";
        for (int page = 0; page < MAX_PAGES; page++) {
            String url = url(folderId, pageToken);
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(25000);
                connection.setRequestProperty("Accept", "application/json");
                applyKeyHeaders(connection);
                int status = connection.getResponseCode();
                InputStream stream = status >= 200 && status < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                String body = read(stream);
                if (status < 200 || status >= 300) {
                    throw new IOException("HTTP " + status);
                }
                JSONObject json = new JSONObject(body);
                JSONArray files = json.optJSONArray("files");
                if (files != null) {
                    for (int i = 0; i < files.length(); i++) {
                        JSONObject file = files.optJSONObject(i);
                        if (file != null) {
                            lines.append(file.toString()).append('\n');
                        }
                    }
                }
                pageToken = json.optString("nextPageToken", "");
                if (pageToken.length() == 0) {
                    break;
                }
                if (page == MAX_PAGES - 1) {
                    // The folder has more than the cap allows: the screen says so rather than
                    // showing a list that looks complete and is not.
                    capped[0] = true;
                }
            } catch (IOException e) {
                throw e;
            } catch (Throwable t) {
                throw new IOException("bad response");
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            if (pageToken.length() == 0) {
                break;
            }
        }
        return lines.toString();
    }

    /**
     * Names the app on a Drive request: the two headers Google checks once the key is tied to this
     * package and signing certificate. They are ignored while the key carries no app restriction,
     * and they are what keeps every other copy of the key out the moment one is added.
     */
    static void applyKeyHeaders(HttpURLConnection connection) {
        connection.setRequestProperty("X-Android-Package", FilesConfig.ANDROID_PACKAGE);
        connection.setRequestProperty("X-Android-Cert", FilesConfig.CERT_SHA1);
    }

    /** The Drive API host only, so no other download ever carries the app's package or cert. */
    static boolean isDriveApiUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            String host = new URL(url).getHost();
            return host != null && host.equalsIgnoreCase("www.googleapis.com");
        } catch (Throwable t) {
            return false;
        }
    }

    private static String url(String folderId, String pageToken) {
        String query = "'" + folderId + "' in parents and trashed = false";
        StringBuilder url = new StringBuilder("https://www.googleapis.com/drive/v3/files");
        url.append("?q=").append(encode(query));
        url.append("&orderBy=").append(encode("folder,modifiedTime desc"));
        url.append("&pageSize=200");
        url.append("&fields=").append(encode("nextPageToken,files(id,name,mimeType,size,modifiedTime,webViewLink)"));
        url.append("&key=").append(encode(FilesConfig.API_KEY));
        if (pageToken != null && pageToken.length() > 0) {
            url.append("&pageToken=").append(encode(pageToken));
        }
        return url.toString();
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Throwable t) {
            return value;
        }
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            try {
                stream.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static List<Item> parse(String body) {
        List<Item> items = new ArrayList<Item>();
        if (body == null || body.length() == 0) {
            return items;
        }
        String[] lines = body.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.length() == 0) {
                continue;
            }
            try {
                JSONObject json = new JSONObject(line);
                String id = json.optString("id", "");
                if (id.length() == 0) {
                    continue;
                }
                items.add(new Item(id, json.optString("name", ""),
                        json.optString("mimeType", ""),
                        json.optLong("size", -1L),
                        time(json.optString("modifiedTime", "")),
                        json.optString("webViewLink", "")));
            } catch (Throwable ignored) {
            }
        }
        return items;
    }

    /** Drive writes RFC 3339 in UTC; anything unreadable becomes "unknown", never today. */
    private static long time(String value) {
        if (value == null || value.length() < 19) {
            return 0L;
        }
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SS'Z'"};
        for (int i = 0; i < patterns.length; i++) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(patterns[i], Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date date = format.parse(value);
                if (date != null) {
                    return date.getTime();
                }
            } catch (Throwable ignored) {
            }
        }
        return 0L;
    }

    /** The download link for a file's bytes; the same key, so it works in the browser too. */
    static String downloadUrl(String fileId) {
        return "https://www.googleapis.com/drive/v3/files/" + fileId
                + "?alt=media&key=" + encode(FilesConfig.API_KEY);
    }
}
