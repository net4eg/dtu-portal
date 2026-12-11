package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

/** The app's own sections in the bottom bar. Portal pages live in quick access instead. */
final class Nav {

    static final int TAB_HOME = 0;
    static final int TAB_DATES = 1;
    static final int TAB_SETTINGS = 2;

    private static final int[] ITEMS = {R.id.nav_home, R.id.nav_dates, R.id.nav_settings};
    private static final int[] ICONS = {R.id.nav_home_icon, R.id.nav_dates_icon,
            R.id.nav_settings_icon};
    private static final int[] LABELS = {R.id.nav_home_label, R.id.nav_dates_label,
            R.id.nav_settings_label};

    private Nav() {
    }

    /** Wires the three bar items on any screen that shows the bar, then marks the open one. */
    static void bind(Activity activity, int selected) {
        final Activity host = activity;
        for (int i = 0; i < ITEMS.length; i++) {
            final int tab = i;
            View item = activity.findViewById(ITEMS[i]);
            if (item == null) {
                continue;
            }
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(host, tab);
                }
            });
        }
        paint(activity, selected);
        fitLabels(activity);
    }

    /**
     * Keeps every label whole. A phone with a large system font makes "الإعدادات" wider than its
     * third of the bar, and a truncated label is a broken label, so shrink the text to the slot
     * instead of ellipsising it.
     */
    private static void fitLabels(Activity activity) {
        for (int i = 0; i < ITEMS.length; i++) {
            final View item = activity.findViewById(ITEMS[i]);
            final TextView label = (TextView) activity.findViewById(LABELS[i]);
            if (item == null || label == null) {
                continue;
            }
            label.setEllipsize(null);
            item.post(new Runnable() {
                @Override
                public void run() {
                    int avail = item.getWidth() - item.getPaddingStart() - item.getPaddingEnd();
                    CharSequence text = label.getText();
                    if (avail <= 0 || text == null || text.length() == 0) {
                        return;
                    }
                    label.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11f * activity.getResources()
                            .getDisplayMetrics().scaledDensity);
                    float width = label.getPaint().measureText(text.toString());
                    float floor = 8f * activity.getResources().getDisplayMetrics().scaledDensity;
                    if (width > avail && width > 0f) {
                        float target = Math.max(floor, label.getTextSize() * avail / width * 0.97f);
                        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, target);
                    }
                }
            });
        }
    }

    /**
     * Opens a section. The three sections live in one screen, so a tap only swaps what is
     * inside the content area; the bar never moves.
     */
    static void open(Activity activity, int tab) {
        if (activity instanceof MainActivity) {
            ((MainActivity) activity).showTab(tab);
            return;
        }
        Intent intent = new Intent(activity, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_TAB, tab);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(intent);
        activity.finish();
    }

    /** Marks the open section and greys the rest. */
    static void paint(Activity activity, int selected) {
        for (int i = 0; i < ITEMS.length; i++) {
            View item = activity.findViewById(ITEMS[i]);
            if (item == null) {
                continue;
            }
            boolean on = i == selected;
            int color = activity.getResources().getColor(
                    on ? R.color.brand : R.color.text_secondary, activity.getTheme());
            TextView label = (TextView) activity.findViewById(LABELS[i]);
            ImageView icon = (ImageView) activity.findViewById(ICONS[i]);
            if (label != null) {
                label.setTextColor(color);
            }
            if (icon != null) {
                icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            }
        }
    }
}
