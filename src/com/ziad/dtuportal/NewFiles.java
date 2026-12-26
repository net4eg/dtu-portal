package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which files in the shared folder this phone has already seen.
 *
 * <p>The last list the phone saw is kept per folder, and anything whose id is not in it is new.
 * Ids, not names: renaming a file in Drive keeps its id, and a renamed lecture must not come back
 * as «جديد». A file that disappears is dropped from the baseline only when the list that missed it
 * was complete, so a capped page or a file restored from the Drive bin is not announced twice.
 *
 * <p>The root folder is the one checked on its own (app start and the hourly job). A subfolder
 * gets its baseline the first time he opens it, and from then on its new files carry the badge
 * without a notice, so the Drive listing is still asked for once per check.
 */
final class NewFiles {

    private static final String PREFS = "dtu_files_cache";
    private static final String SEEN = "seen_";
    private static final String PENDING = "new_";
    private static final String KEY_CHECKED = "files_checked_at";
    /** One look per six hours at most, so opening the app again does not ask Drive again. */
    static final long CHECK_EVERY_MS = 6L * 60L * 60L * 1000L;
    private static final int MAX_IDS = 1000;

    /** One writer at a time: the screen, an app start and the background job can all arrive. */
    private static final Object LOCK = new Object();
    private static boolean checking;

    private NewFiles() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * Records the list this phone just saw and returns the files in it that the last one did not
     * have. Call it on the thread that fetched, after the fetch succeeded, never on a cached list.
     */
    static List<FilesStore.Item> observe(Context context, FilesStore.Listing listing,
                                        String folderId) {
        List<FilesStore.Item> fresh = new ArrayList<FilesStore.Item>();
        if (context == null || listing == null || folderId == null) {
            return fresh;
        }
        synchronized (LOCK) {
            Set<String> ids = new LinkedHashSet<String>();
            for (FilesStore.Item item : listing.items) {
                if (item != null && item.id != null && item.id.length() > 0) {
                    ids.add(item.id);
                }
            }
            String stored = prefs(context).getString(SEEN + folderId, null);
            if (stored == null) {
                // The first look on this phone is the baseline itself: nothing here is new, and
                // a first install must not announce a folder he has had for months.
                write(context, SEEN + folderId, ids);
                return fresh;
            }
            Set<String> seen = split(stored);
            for (FilesStore.Item item : listing.items) {
                if (item != null && item.id != null && item.id.length() > 0
                        && !seen.contains(item.id)) {
                    fresh.add(item);
                }
            }
            if (listing.capped) {
                // A capped list has not seen everything, so nothing may be treated as gone.
                seen.addAll(ids);
                write(context, SEEN + folderId, seen);
            } else {
                write(context, SEEN + folderId, ids);
            }
            if (!fresh.isEmpty()) {
                Set<String> pending = split(prefs(context).getString(PENDING + folderId, ""));
                for (FilesStore.Item item : fresh) {
                    pending.add(item.id);
                }
                write(context, PENDING + folderId, pending);
            }
        }
        return fresh;
    }

    /** True while this file carries a badge: it arrived and he has not opened it. */
    static boolean isNew(Context context, String folderId, String fileId) {
        if (context == null || folderId == null || fileId == null) {
            return false;
        }
        synchronized (LOCK) {
            return split(prefs(context).getString(PENDING + folderId, "")).contains(fileId);
        }
    }

    /** He opened it: the badge goes, and it stays gone. */
    static void markOpened(Context context, String folderId, String fileId) {
        if (context == null || folderId == null || fileId == null) {
            return;
        }
        synchronized (LOCK) {
            Set<String> pending = split(prefs(context).getString(PENDING + folderId, ""));
            if (pending.remove(fileId)) {
                write(context, PENDING + folderId, pending);
            }
        }
    }

    /** A check asked for by a screen: never on the thread that asked, and never twice at once. */
    static void check(Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        synchronized (LOCK) {
            if (checking || !due(app)) {
                return;
            }
            checking = true;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    checkNow(app);
                } finally {
                    synchronized (LOCK) {
                        checking = false;
                    }
                }
            }
        }, "dtu-files-check").start();
    }

    /**
     * The check itself, for a thread that is already a worker (the job's callback). Reads the root
     * folder only, and stamps the time only when the read succeeded, so a failure is retried on the
     * next chance instead of silencing the feature for six hours.
     */
    static boolean checkNow(Context context) {
        if (context == null) {
            return false;
        }
        Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        synchronized (LOCK) {
            if (!due(app)) {
                return false;
            }
        }
        FilesStore.Listing listing;
        try {
            listing = FilesStore.fetch(app, FilesConfig.FOLDER_ID);
        } catch (Throwable t) {
            return false;
        }
        List<FilesStore.Item> fresh = observe(app, listing, FilesConfig.FOLDER_ID);
        prefs(app).edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply();
        if (!fresh.isEmpty()) {
            FilesNotifier.notifyNew(app, fresh);
        }
        return true;
    }

    private static boolean due(Context context) {
        long last = prefs(context).getLong(KEY_CHECKED, 0L);
        return System.currentTimeMillis() - last >= CHECK_EVERY_MS;
    }

    private static Set<String> split(String raw) {
        Set<String> ids = new LinkedHashSet<String>();
        if (raw == null || raw.length() == 0) {
            return ids;
        }
        for (String part : raw.split(",")) {
            String id = part.trim();
            if (id.length() > 0) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static void write(Context context, String key, Set<String> ids) {
        StringBuilder builder = new StringBuilder();
        int skip = Math.max(0, ids.size() - MAX_IDS);
        int index = 0;
        for (String id : ids) {
            if (index++ < skip) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(id);
        }
        prefs(context).edit().putString(key, builder.toString()).apply();
    }
}
