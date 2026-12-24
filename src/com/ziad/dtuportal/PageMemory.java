package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.Locale;

/**
 * Where he was on a portal: the page he was reading and how far down it, so opening the portal
 * again carries on from there instead of dropping him back at the top of the entry page.
 *
 * <p>It is deliberately narrow. Only the portal's own host is remembered; a sign-in or sign-out
 * page is never remembered and never restored; anything older than a day is ignored, because a
 * day-old page is more likely to be wrong than useful; and the remembered copy is used as a
 * cache-first load only for the first five minutes. Nothing here reads or keeps form data, and
 * nothing here has anything to do with the app lock.
 */
final class PageMemory {

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_URL = "page_url_";
    private static final String KEY_SCROLL = "page_scroll_";
    private static final String KEY_AT = "page_at_";

    /** A page remembered longer ago than this is not restored at all. */
    static final long MAX_AGE_MS = 24L * 60L * 60L * 1000L;

    /** Inside this window the first load may come from the phone's cache instead of the network. */
    static final long CACHE_WINDOW_MS = 5L * 60L * 1000L;

    /**
     * Path pieces that mean the page is the door in or the door out. Neither is ever remembered:
     * a sign-in page is not a place, and a sign-out page would be a trap to restore into.
     */
    private static final String[] AUTH_WORDS = {
            "login", "log-in", "logon", "log-on", "logout", "log-out", "logoff", "log-off",
            "signin", "sign-in", "signon", "sign-on", "signout", "sign-out"};

    /** One remembered page: where it is, how far down, and when it was left. */
    static final class Entry {
        final String url;
        final int scroll;
        final long at;

        Entry(String url, int scroll, long at) {
            this.url = url;
            this.scroll = scroll;
            this.at = at;
        }
    }

    private PageMemory() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Remembers the page he is leaving. A page that must not be remembered is dropped instead. */
    static void save(Context context, String key, String url, int scroll) {
        if (context == null || key == null || key.length() == 0) {
            return;
        }
        if (!isRememberable(url)) {
            clear(context, key);
            return;
        }
        prefs(context).edit()
                .putString(KEY_URL + key, url)
                .putInt(KEY_SCROLL + key, Math.max(0, scroll))
                .putLong(KEY_AT + key, System.currentTimeMillis())
                .apply();
    }

    /**
     * The page to carry on from, or null when there is nothing worth restoring: nothing saved,
     * saved for another host, a sign-in page, or an entry that has gone stale.
     */
    static Entry load(Context context, String key, String host) {
        if (context == null || key == null || key.length() == 0) {
            return null;
        }
        SharedPreferences prefs = prefs(context);
        String url = prefs.getString(KEY_URL + key, null);
        if (!isRememberable(url) || !onHost(url, host)) {
            return null;
        }
        long at = prefs.getLong(KEY_AT + key, 0L);
        long age = System.currentTimeMillis() - at;
        if (at <= 0L || age < 0L || age > MAX_AGE_MS) {
            return null;
        }
        return new Entry(url, prefs.getInt(KEY_SCROLL + key, 0), at);
    }

    static void clear(Context context, String key) {
        if (context == null || key == null) {
            return;
        }
        prefs(context).edit()
                .remove(KEY_URL + key)
                .remove(KEY_SCROLL + key)
                .remove(KEY_AT + key)
                .apply();
    }

    /** True when this URL is a page the app may bring back later. */
    static boolean isRememberable(String url) {
        if (url == null || url.length() == 0) {
            return false;
        }
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("https://")) {
            return false;
        }
        return !isAuthPage(url);
    }

    /** True when this URL is a sign-in or sign-out page, whatever its host. */
    static boolean isAuthPage(String url) {
        if (url == null || url.length() == 0) {
            return false;
        }
        String path;
        try {
            path = Uri.parse(url).getPath();
        } catch (Throwable t) {
            path = null;
        }
        if (path == null) {
            return false;
        }
        String[] pieces = path.toLowerCase(Locale.US).split("[^a-z0-9]+");
        for (int i = 0; i < pieces.length; i++) {
            for (int j = 0; j < AUTH_WORDS.length; j++) {
                if (AUTH_WORDS[j].equals(pieces[i])) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True when the URL sits on exactly the portal's own host, not a neighbour and not a subdomain. */
    static boolean onHost(String url, String host) {
        if (url == null || host == null || host.length() == 0) {
            return false;
        }
        String actual;
        try {
            actual = Uri.parse(url).getHost();
        } catch (Throwable t) {
            actual = null;
        }
        return actual != null && actual.equalsIgnoreCase(host);
    }
}
