package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps the portal's sign-in session on this phone so the portal opens without typing.
 *
 * What is stored is the cookie the university server handed out after a successful sign-in,
 * encrypted with a key that is made inside the Android Keystore and never leaves it. The
 * password is never read from the login form and never stored anywhere in the app. The
 * stored value is a token the server can revoke: signing out, changing the password, or
 * clearing it here makes it useless.
 */
final class SessionVault {

    static final String HOST_PORTAL = "dtu.deltateach.com";
    static final String HOST_HAYTHAM = "technostda.mans.edu.eg";

    private static final String PREFS = "dtu_session_vault";
    private static final String APP_PREFS = "dtu_portal_prefs";
    private static final String KEY_REMEMBER = "remember_login";
    private static final String ALIAS = "dtu_session_key";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;

    private SessionVault() {
    }

    /** True when the app may tick "remember me" on the portal's own login page. */
    static boolean rememberEnabled(Context context) {
        return prefs(context).getBoolean(KEY_REMEMBER, true);
    }

    static void setRememberEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_REMEMBER, enabled).apply();
    }

    static void save(Context context, String host, String cookies) {
        if (host == null || host.length() == 0 || cookies == null || cookies.length() == 0) {
            return;
        }
        try {
            String sealed = seal(cookies);
            if (sealed == null) {
                return;
            }
            prefs(context).edit()
                    .putString("cookie_" + host, sealed)
                    .putLong("saved_" + host, System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {
            // No vault is better than a broken app: the portal simply asks for a sign-in.
        }
    }

    static String load(Context context, String host) {
        if (host == null || host.length() == 0) {
            return null;
        }
        String sealed = prefs(context).getString("cookie_" + host, null);
        if (sealed == null || sealed.length() == 0) {
            return null;
        }
        try {
            return unseal(sealed);
        } catch (Throwable t) {
            // A key that no longer opens its own data (reset, restored backup) is dead weight.
            clear(context, host);
            return null;
        }
    }

    static boolean has(Context context, String host) {
        String saved = prefs(context).getString("cookie_" + host, null);
        return saved != null && saved.length() > 0;
    }

    static long savedAt(Context context, String host) {
        return prefs(context).getLong("saved_" + host, 0L);
    }

    static boolean anySaved(Context context) {
        return has(context, HOST_PORTAL) || has(context, HOST_HAYTHAM);
    }

    static void clear(Context context, String host) {
        if (host == null) {
            return;
        }
        prefs(context).edit().remove("cookie_" + host).remove("saved_" + host).apply();
    }

    static void clearAll(Context context) {
        SharedPreferences store = prefs(context);
        SharedPreferences.Editor editor = store.edit();
        for (String key : store.getAll().keySet()) {
            if (key.startsWith("cookie_") || key.startsWith("saved_")) {
                editor.remove(key);
            }
        }
        editor.apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) {
            return (SecretKey) store.getKey(ALIAS, null);
        }
        if (!create) {
            return null;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }

    private static String seal(String plain) throws Exception {
        SecretKey key = key(true);
        if (key == null) {
            return null;
        }
        Cipher cipher = Cipher.getInstance(TRANSFORM);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        if (iv == null || iv.length != IV_BYTES) {
            return null;
        }
        byte[] body = cipher.doFinal(plain.getBytes("UTF-8"));
        return Base64.encodeToString(iv, Base64.NO_WRAP) + "." + Base64.encodeToString(body, Base64.NO_WRAP);
    }

    private static String unseal(String stored) throws Exception {
        int dot = stored.indexOf('.');
        if (dot <= 0) {
            return null;
        }
        byte[] iv = Base64.decode(stored.substring(0, dot), Base64.NO_WRAP);
        byte[] body = Base64.decode(stored.substring(dot + 1), Base64.NO_WRAP);
        SecretKey key = key(false);
        if (key == null) {
            return null;
        }
        Cipher cipher = Cipher.getInstance(TRANSFORM);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
        return new String(cipher.doFinal(body), "UTF-8");
    }
}
