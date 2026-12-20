package com.ziad.dtuportal;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.os.Build;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The Settings row that puts the widget on the home screen.
 *
 * Android 8 and up can ask the launcher to pin a widget, and the launcher shows its own confirm
 * dialog - that is the only supported way to add one without leaving the app. A launcher that does
 * not support pinning is told so plainly, with the manual route, rather than leaving the row doing
 * nothing when it is pressed.
 */
final class WidgetPinner {

    private WidgetPinner() {
    }

    static void request(Activity host, View root) {
        if (host == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                AppWidgetManager manager = AppWidgetManager.getInstance(host);
                if (manager != null && manager.isRequestPinAppWidgetSupported()) {
                    ComponentName provider = new ComponentName(host, ExamWidget.class);
                    if (manager.requestPinAppWidget(provider, null, (PendingIntent) null)) {
                        return;
                    }
                }
            } catch (Throwable ignored) {
                // Falls through to the plain answer below.
            }
        }
        manual(host, root);
    }

    /** Says where the widget lives when this launcher cannot pin one for us. */
    private static void manual(Activity host, View root) {
        if (root != null) {
            TextView note = (TextView) root.findViewById(R.id.widget_add_note);
            if (note != null) {
                note.setText(R.string.widget_settings_manual);
            }
        }
        Toast.makeText(host, R.string.widget_settings_manual, Toast.LENGTH_LONG).show();
    }
}
