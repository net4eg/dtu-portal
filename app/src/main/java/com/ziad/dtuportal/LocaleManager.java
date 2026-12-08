package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * Stores the in-app language (English by default) and appearance (follow the system
 * by default) choices, and applies both to every screen.
 */
public final class LocaleManager {

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_LANG = "app_language";
    private static final String KEY_APPEARANCE = "app_appearance";

    public static final String EN = "en";
    public static final String AR = "ar";

    public static final String SYSTEM = "system";
    public static final String LIGHT = "light";
    public static final String DARK = "dark";

    private LocaleManager() {}

    public static String getLanguage(Context context) {
        return prefs(context).getString(KEY_LANG, EN);
    }

    public static void setLanguage(Context context, String language) {
        prefs(context).edit().putString(KEY_LANG, language).apply();
    }

    public static String getAppearance(Context context) {
        return prefs(context).getString(KEY_APPEARANCE, SYSTEM);
    }

    public static void setAppearance(Context context, String appearance) {
        prefs(context).edit().putString(KEY_APPEARANCE, appearance).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Context wrap(Context base) {
        Configuration config = new Configuration(base.getResources().getConfiguration());

        Locale locale = new Locale(getLanguage(base));
        Locale.setDefault(locale);
        config.setLocale(locale);
        config.setLayoutDirection(locale);

        String appearance = getAppearance(base);
        if (DARK.equals(appearance) || LIGHT.equals(appearance)) {
            int rest = config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK;
            int nightMode = DARK.equals(appearance)
                    ? Configuration.UI_MODE_NIGHT_YES
                    : Configuration.UI_MODE_NIGHT_NO;
            config.uiMode = rest | nightMode;
        }
        return base.createConfigurationContext(config);
    }
}
