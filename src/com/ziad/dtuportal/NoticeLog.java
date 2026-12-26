package com.ziad.dtuportal;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The app's own copy of the notifications it posted, so he can go back and read one.
 * Kept in the app's private storage, newest first: the last 100, nothing older than
 * 30 days. Nothing leaves the phone and no permission is needed to keep it.
 */
final class NoticeLog {

    static final String KIND_REMINDER = "reminder";
    static final String KIND_UPDATE = "update";
    /** A message pushed from the app's Firebase project. */
    static final String KIND_PUSH = "push";
    /** A new file landed in the Files folder. */
    static final String KIND_FILES = "files";

    private static final String FILE = "notices.json";
    private static final int MAX_ENTRIES = 100;
    private static final long MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final Object LOCK = new Object();

    static final class Notice {
        long id;
        String kind = KIND_REMINDER;
        String title = "";
        String body = "";
        /** When it fired. */
        long at;
        /** Reminder: the saved date it came from, so tapping can open it. */
        long ref;
        /** Update: the build key, so the same release is not logged twice. */
        String extra = "";
        boolean read;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("kind", kind);
                o.put("title", title);
                o.put("body", body);
                o.put("at", at);
                o.put("ref", ref);
                o.put("extra", extra);
                o.put("read", read);
            } catch (Exception ignored) {
            }
            return o;
        }

        static Notice fromJson(JSONObject o) {
            Notice n = new Notice();
            n.id = o.optLong("id", 0L);
            n.kind = o.optString("kind", KIND_REMINDER);
            n.title = o.optString("title", "");
            n.body = o.optString("body", "");
            n.at = o.optLong("at", 0L);
            n.ref = o.optLong("ref", 0L);
            n.extra = o.optString("extra", "");
            n.read = o.optBoolean("read", false);
            return n;
        }
    }

    private NoticeLog() {
    }

    /** Everything still worth showing, newest first. */
    static List<Notice> load(Context context) {
        synchronized (LOCK) {
            List<Notice> out = new ArrayList<Notice>();
            long cutoff = System.currentTimeMillis() - MAX_AGE_MS;
            String raw = read(context);
            if (raw.length() > 0) {
                try {
                    JSONArray array = new JSONArray(raw);
                    for (int i = 0; i < array.length(); i++) {
                        Notice n = Notice.fromJson(array.optJSONObject(i));
                        if (n.id != 0L && n.at >= cutoff) {
                            out.add(n);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            return out;
        }
    }

    /** The newest entry, or null when the list is empty. */
    static Notice newest(Context context) {
        List<Notice> all = load(context);
        return all.isEmpty() ? null : all.get(0);
    }

    static int unreadCount(Context context) {
        int count = 0;
        for (Notice n : load(context)) {
            if (!n.read) {
                count++;
            }
        }
        return count;
    }

    static void add(Context context, String kind, String title, String body, long ref, String extra) {
        if (title == null || title.length() == 0) {
            return;
        }
        synchronized (LOCK) {
            List<Notice> all = load(context);
            // An update is logged once per build, however often the check runs.
            if (KIND_UPDATE.equals(kind) && !all.isEmpty()) {
                Notice first = all.get(0);
                if (KIND_UPDATE.equals(first.kind) && extra != null && extra.equals(first.extra)) {
                    return;
                }
            }
            Notice n = new Notice();
            n.id = System.currentTimeMillis();
            while (idTaken(all, n.id)) {
                n.id++;
            }
            n.kind = kind;
            n.title = title;
            n.body = body == null ? "" : body;
            n.at = n.id;
            n.ref = ref;
            n.extra = extra == null ? "" : extra;
            n.read = false;
            all.add(0, n);
            while (all.size() > MAX_ENTRIES) {
                all.remove(all.size() - 1);
            }
            save(context, all);
        }
    }

    /** Drops every entry of one kind, e.g. the update notices once this build is current. */
    static void removeKind(Context context, String kind) {
        if (kind == null || kind.length() == 0) {
            return;
        }
        synchronized (LOCK) {
            List<Notice> all = load(context);
            boolean changed = false;
            for (int i = all.size() - 1; i >= 0; i--) {
                if (kind.equals(all.get(i).kind)) {
                    all.remove(i);
                    changed = true;
                }
            }
            if (changed) {
                save(context, all);
            }
        }
    }

    static void markRead(Context context, long id) {
        synchronized (LOCK) {
            List<Notice> all = load(context);
            boolean changed = false;
            for (Notice n : all) {
                if (n.id == id && !n.read) {
                    n.read = true;
                    changed = true;
                }
            }
            if (changed) {
                save(context, all);
            }
        }
    }

    static void clear(Context context) {
        synchronized (LOCK) {
            try {
                File file = new File(context.getFilesDir(), FILE);
                if (file.exists()) {
                    file.delete();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean idTaken(List<Notice> all, long id) {
        for (Notice n : all) {
            if (n.id == id) {
                return true;
            }
        }
        return false;
    }

    private static void save(Context context, List<Notice> all) {
        try {
            JSONArray array = new JSONArray();
            for (Notice n : all) {
                array.put(n.toJson());
            }
            File file = new File(context.getFilesDir(), FILE);
            FileOutputStream out = new FileOutputStream(file);
            out.write(array.toString().getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
            // A list that cannot be written must never break the app.
        }
    }

    private static String read(Context context) {
        FileInputStream in = null;
        try {
            File file = new File(context.getFilesDir(), FILE);
            if (!file.exists()) {
                return "";
            }
            in = new FileInputStream(file);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "";
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
