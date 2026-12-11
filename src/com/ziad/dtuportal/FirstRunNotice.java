package com.ziad.dtuportal;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * The one-time notice that says what this app is: an independent student project, not the
 * university's. It shows on the first launch, once he confirms it never comes back by itself
 * (clearing the app's data or reinstalling brings it back), and About can always reopen it.
 */
final class FirstRunNotice {

    private static final String PREFS = "dtu_notice";
    private static final String KEY_ACK = "independent_notice_ack";

    private FirstRunNotice() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean needed(Context context) {
        return !prefs(context).getBoolean(KEY_ACK, false);
    }

    /** First launch: shows it, and remembers the confirmation only when the button is pressed. */
    static void showIfNeeded(final Activity activity) {
        if (activity == null || !needed(activity)) {
            return;
        }
        activity.getWindow().getDecorView().post(new Runnable() {
            @Override
            public void run() {
                if (needed(activity)) {
                    show(activity, true);
                }
            }
        });
    }

    /** The same notice, from About: nothing is stored, the button only closes it. */
    static void show(final Activity activity, final boolean remember) {
        Dialog dialog = AppDialog.show(activity,
                activity.getString(R.string.notice_title),
                activity.getString(R.string.notice_body),
                activity.getString(R.string.notice_button),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        if (remember) {
                            prefs(activity).edit().putBoolean(KEY_ACK, true).apply();
                        }
                    }
                },
                null, null);
        if (dialog != null && remember) {
            // First run needs the button: back and a tap outside do not count as confirming.
            dialog.setCancelable(false);
            dialog.setCanceledOnTouchOutside(false);
        }
    }
}
