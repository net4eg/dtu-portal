package com.ziad.dtuportal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Switch;
import android.widget.Toast;
import java.text.NumberFormat;
import java.util.Locale;

/** Test-package visual fixture only. It never writes or calls the real update gate. */
final class PreviewCountdown {
    static final boolean INCLUDED = true;
    private static final String PREFS = "dtu_test_countdown_preview";
    private static final String ENABLED = "enabled";
    private static final String HOURS = "hours";
    private static final int DEFAULT_HOURS = 12;
    private static final int MAX_HOURS = 24;

    private static SharedPreferences prefs(Activity host) {
        return host.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static long remainingMs(Activity host) {
        SharedPreferences pref = prefs(host);
        // Fixed chosen time makes visual checks repeatable. This value cannot expire into a lock.
        return pref.getBoolean(ENABLED, false) ? hours(pref) * 3600000L : 0L;
    }

    private static int hours(SharedPreferences pref) {
        return Math.min(MAX_HOURS, Math.max(1, pref.getInt(HOURS, DEFAULT_HOURS)));
    }

    static void onTap(Activity host) {
        Toast.makeText(host, R.string.test_countdown_tap, Toast.LENGTH_SHORT).show();
    }

    static void bind(Activity host, View root) {
        ViewGroup scroll = root.findViewById(R.id.settings_scroll);
        ViewGroup list = (ViewGroup) scroll.getChildAt(0);
        View section = LayoutInflater.from(host).inflate(R.layout.test_countdown_settings, list, false);
        list.addView(section, 0);
        SharedPreferences pref = prefs(host);
        Switch toggle = section.findViewById(R.id.test_countdown_switch);
        TextView selector = section.findViewById(R.id.test_countdown_hours);
        NumberFormat format = NumberFormat.getIntegerInstance(new Locale(LocaleManager.getLanguage(host)));
        String[] options = new String[MAX_HOURS];
        for (int n = 1; n <= MAX_HOURS; n++) {
            options[n - 1] = format.format(n);
        }
        selector.setText(host.getString(R.string.test_countdown_hours_short, options[hours(pref) - 1]));
        toggle.setChecked(pref.getBoolean(ENABLED, false));
        setSelectorState(selector, toggle.isChecked());
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            pref.edit().putBoolean(ENABLED, enabled).apply();
            setSelectorState(selector, enabled);
            UpdateChip.sync(host);
        });
        selector.setOnClickListener(view -> new AlertDialog.Builder(host)
                .setTitle(R.string.test_countdown_hours)
                .setSingleChoiceItems(options, hours(pref) - 1, (dialog, position) -> {
                    pref.edit().putInt(HOURS, position + 1).apply();
                    selector.setText(host.getString(R.string.test_countdown_hours_short, options[position]));
                    dialog.dismiss();
                    UpdateChip.sync(host);
                }).setNegativeButton(android.R.string.cancel, null).show());
    }

    private static void setSelectorState(TextView selector, boolean enabled) {
        selector.setEnabled(enabled);
        selector.setAlpha(enabled ? 1f : .5f);
    }
}
