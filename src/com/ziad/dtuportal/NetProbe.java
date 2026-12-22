package com.ziad.dtuportal;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Which of the three things actually failed when a page did not load.
 *
 * <p>Every failure used to read the same: «check your internet». That is wrong more often than it
 * is right - the portal goes down on its own, and a session expires while the connection is
 * perfect. So the app asks two questions in order: does the phone have a connection the system
 * considers usable, and does the portal host itself answer. The answer picks the sentence.
 *
 * <p>Both checks run off the UI thread and never throw: an unreachable host is a fact to report,
 * not a reason to fail again.
 */
final class NetProbe {

    private static final int TIMEOUT_MS = 6000;

    private NetProbe() {
    }

    /** True when the phone has a connection the system itself considers usable. */
    static boolean online(Context context) {
        try {
            ConnectivityManager manager =
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) {
                return false;
            }
            Network network = manager.getActiveNetwork();
            if (network == null) {
                return false;
            }
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** True when the connection in use is metered: mobile data, not Wi-Fi. */
    static boolean metered(Context context) {
        try {
            ConnectivityManager manager =
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) {
                return false;
            }
            Network network = manager.getActiveNetwork();
            if (network == null) {
                return false;
            }
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps == null) {
                return false;
            }
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** The host of a page URL, so the message can name the thing that is not answering. */
    static String hostOf(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host == null ? "" : host.toLowerCase(java.util.Locale.US);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Asks the portal host itself. Any answer at all - even an error page - means the host is up;
     * only a connection that cannot be made means it is not.
     */
    static boolean reachable(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("HEAD");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "DTUPortal reachability check");
            return connection.getResponseCode() > 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
