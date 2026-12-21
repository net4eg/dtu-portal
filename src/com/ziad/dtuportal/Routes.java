package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Intent;

/**
 * Where a tapped notification lands.
 *
 * <p>A pushed message may name one of the app's own screens, and nothing else. The name is matched
 * against this fixed list before anything opens, so a message can never send the app to a URL or to
 * a place it would not go on its own, and a message that names nothing - or names something this
 * build does not know - leaves the app where it is rather than failing.
 */
final class Routes {

    static final String UPDATE = "update";
    static final String HOME = "home";
    static final String PLATFORM = "platform";
    static final String HAITHAM = "haitham";
    static final String FILES = "files";
    static final String DATES = "dates";
    static final String SUGGESTIONS = "suggestions";
    static final String SUGGESTIONS_PROBLEM = "suggestions_problem";
    static final String SETTINGS = "settings";
    static final String ABOUT = "about";
    static final String NOTICES = "notices";

    /** Every destination a push may name, in the order the workflow offers them. */
    static final String[] ALL = {
            UPDATE, HOME, PLATFORM, HAITHAM, FILES, DATES,
            SUGGESTIONS, SUGGESTIONS_PROBLEM, SETTINGS, ABOUT, NOTICES};

    private Routes() {
    }

    /** True when this key is one the app knows how to open. */
    static boolean known(String key) {
        if (key == null) {
            return false;
        }
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Opens the screen a key names. An unknown key does nothing at all. */
    static void open(Activity from, String key) {
        if (from == null || !known(key)) {
            return;
        }
        if (UPDATE.equals(key)) {
            if (!UpdateGate.enforce(from)) {
                UpdateChecker.showUpdateFlow(from);
            }
            return;
        }
        Intent intent;
        if (PLATFORM.equals(key)) {
            intent = new Intent(from, MainActivity.class).putExtra(MainActivity.EXTRA_SITE, "1");
        } else if (HAITHAM.equals(key)) {
            intent = new Intent(from, MainActivity.class).putExtra(MainActivity.EXTRA_SITE, "2");
        } else if (FILES.equals(key)) {
            intent = new Intent(from, FilesActivity.class);
        } else if (DATES.equals(key)) {
            intent = new Intent(from, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES);
        } else if (SETTINGS.equals(key)) {
            intent = new Intent(from, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_SETTINGS);
        } else if (HOME.equals(key)) {
            intent = new Intent(from, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_HOME);
        } else if (SUGGESTIONS.equals(key)) {
            intent = new Intent(from, SuggestionsActivity.class);
        } else if (SUGGESTIONS_PROBLEM.equals(key)) {
            intent = new Intent(from, SuggestionsActivity.class)
                    .putExtra(SuggestionsActivity.EXTRA_MODE, SuggestionsActivity.MODE_PROBLEM_KEY);
        } else if (ABOUT.equals(key)) {
            intent = new Intent(from, AboutActivity.class);
        } else {
            intent = new Intent(from, NotificationsActivity.class);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            from.startActivity(intent);
        } catch (Throwable ignored) {
            // A screen that will not open must not take the tap down with it.
        }
    }
}
