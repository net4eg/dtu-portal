package com.ziad.dtuportal;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The home-screen widget: his shortcuts and his dates, in the size the launcher gives it.
 *
 * The shape follows the cell, not the other way round. A short cell carries the nearest date
 * alone, a normal one adds the three shortcuts, and a tall one lists every following date it can
 * hold at a readable size. Nothing is ever scaled down or squashed to fit: the widget chooses
 * among shapes, and each shape is laid out for the space it is given.
 *
 * The widget is inflated by the launcher, not by the app, so neither the launcher's language nor
 * its day/night setting can be trusted: every string comes from a context wrapped by
 * LocaleManager, and every colour is decided here, as one matched set, from the app's own
 * appearance setting.
 *
 * His dates live on the phone, so there is no network to fail: the last known list is always on
 * screen, and the states below say what is happening without ever blanking it.
 */
public final class ExamWidget extends AppWidgetProvider {

    /** Fired at the exact minute of the next appointment, so a passed one stops being "next". */
    static final String ACTION_TICK = "com.ziad.dtuportal.WIDGET_TICK";
    /** The refresh control in the widget's own header. */
    static final String ACTION_REFRESH = "com.ziad.dtuportal.WIDGET_REFRESH";
    /** Clears the "refreshing" line a moment after a manual refresh. */
    static final String ACTION_REFRESH_DONE = "com.ziad.dtuportal.WIDGET_REFRESH_DONE";

    private static final int REQ_TICK = 4201;
    private static final int REQ_REFRESH_DONE = 4203;

    /** Cell heights, in dp, that decide which shape is used. */
    private static final int SMALL_MAX_DP = 160;
    /** From here up the cell gets the expanded panel with the destination grid. */
    private static final int EXPANDED_MIN_DP = 285;
    /** From here up the basic shape can carry a second date row instead of stretching one. */
    private static final int TWO_ROW_MIN_DP = 250;
    /** A refresh older than this is worth mentioning on the widget itself. */
    private static final long STALE_MS = 24L * 60L * 60L * 1000L;

    private static final int LIGHT_TEXT = 0xFF111820;
    private static final int LIGHT_TEXT2 = 0xFF5A6B7C;
    private static final int LIGHT_ICON = 0xFF33506B;
    private static final int DARK_TEXT = 0xFFE6EDF3;
    private static final int DARK_TEXT2 = 0xFF9FB0BF;
    private static final int DARK_ICON = 0xFF9FB0BF;
    /** On the blue primary button, in both appearances. */
    private static final int ON_PRIMARY = 0xFFFFFFFF;
    private static final int ACCENT_LIGHT = 0xFF3B7BF6;
    private static final int ACCENT_DARK = 0xFF6EA0FF;

    /** Repaints every placed widget. Safe to call from anywhere the list changes. */
    static void refresh(Context context) {
        if (context == null) {
            return;
        }
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) {
            return;
        }
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ExamWidget.class));
        if (ids == null || ids.length == 0) {
            return;
        }
        for (int id : ids) {
            manager.updateAppWidget(id, build(context, id));
        }
        scheduleTick(context);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            manager.updateAppWidget(id, build(context, id));
        }
        scheduleTick(context);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        super.onDeleted(context, ids);
        for (int id : ids) {
            WidgetStore.forget(context, id);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        if (ACTION_TICK.equals(action)) {
            // The next appointment has just started: repaint, and arm the one after it.
            refresh(context);
        } else if (ACTION_REFRESH.equals(action)) {
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                WidgetStore.markRefresh(context, id);
                AppWidgetManager manager = AppWidgetManager.getInstance(context);
                if (manager != null) {
                    manager.updateAppWidget(id, build(context, id, true));
                }
                scheduleRefreshDone(context, id);
            }
        } else if (ACTION_REFRESH_DONE.equals(action)) {
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                WidgetStore.clearRefresh(context, id);
                AppWidgetManager manager = AppWidgetManager.getInstance(context);
                if (manager != null) {
                    manager.updateAppWidget(id, build(context, id));
                }
            }
        }
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager,
                                          int id, Bundle options) {
        manager.updateAppWidget(id, build(context, id));
    }

    /**
     * Wakes the widget at the next appointment's own minute. The launcher's update period is
     * half an hour, which is long enough to keep showing an exam that has already started.
     */
    private static void scheduleTick(Context context) {
        try {
            AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) {
                return;
            }
            Intent intent = new Intent(context, ExamWidget.class).setAction(ACTION_TICK);
            PendingIntent pending = PendingIntent.getBroadcast(context, REQ_TICK, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            manager.cancel(pending);
            Dates.Entry next = null;
            long now = System.currentTimeMillis();
            for (Dates.Entry entry : Dates.load(context)) {
                if (entry.at > now) {
                    next = entry;
                    break;
                }
            }
            if (next == null) {
                return;
            }
            long at = next.at + 60000L;
            try {
                if (Build.VERSION.SDK_INT >= 31 && !manager.canScheduleExactAlarms()) {
                    throw new SecurityException("exact alarms not allowed");
                }
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            } catch (Throwable inexact) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            }
        } catch (Throwable ignored) {
            // A widget that cannot be woken early still redraws on its own period.
        }
    }

    /** Ends the "refreshing" line a moment later, so the state is seen and then clears. */
    private static void scheduleRefreshDone(Context context, int id) {
        try {
            AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) {
                return;
            }
            Intent intent = new Intent(context, ExamWidget.class)
                    .setAction(ACTION_REFRESH_DONE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            PendingIntent pending = PendingIntent.getBroadcast(context, REQ_REFRESH_DONE + id,
                    intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            manager.set(AlarmManager.RTC, System.currentTimeMillis() + 1200L, pending);
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent open(Context context, Intent intent, int code) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Height and width of the cell, in dp, taking whichever bound the launcher fills in. */
    private static int heightDp(Context raw, int id) {
        Bundle options = AppWidgetManager.getInstance(raw).getAppWidgetOptions(id);
        if (options == null) {
            return 0;
        }
        return Math.max(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0));
    }

    /** True when the app itself is set to dark, whatever the launcher is doing. */
    private static boolean dark(Context context) {
        String appearance = LocaleManager.getAppearance(context);
        if (LocaleManager.DARK.equals(appearance)) {
            return true;
        }
        if (LocaleManager.LIGHT.equals(appearance)) {
            return false;
        }
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static RemoteViews build(Context raw, int id) {
        return build(raw, id, false);
    }

    private static RemoteViews build(Context raw, int id, boolean loading) {
        try {
            return buildChecked(raw, id, loading);
        } catch (Throwable failure) {
            // A widget that cannot be drawn must still be addable: fall back to the plain shape
            // rather than letting the exception cancel the add on the launcher.
            RemoteViews plain = new RemoteViews(raw.getPackageName(), R.layout.widget_exam_small);
            try {
                plain.setTextViewText(R.id.widget_small_title,
                        LocaleManager.wrap(raw).getString(R.string.app_name));
                plain.setViewVisibility(R.id.widget_small_when, View.GONE);
            } catch (Throwable ignored) {
            }
            return plain;
        }
    }

    private static RemoteViews buildChecked(Context raw, int id, boolean loading) {
        Context context = LocaleManager.wrap(raw);
        boolean arabic = LocaleManager.AR.equals(LocaleManager.getLanguage(context));
        boolean night = dark(raw);
        int height = heightDp(raw, id);
        int width = widthDp(raw, id);

        List<Dates.Entry> upcoming = upcoming(context, WidgetStore.mode(raw, id));
        int shape;
        if (height > 0 && height < SMALL_MAX_DP) {
            shape = 0;
        } else if (height >= EXPANDED_MIN_DP && width >= 320) {
            shape = 2;
        } else {
            shape = 1;
        }
        int layout = shape == 0 ? R.layout.widget_exam_small
                : (shape == 1 ? R.layout.widget_exam : R.layout.widget_exam_tall);
        RemoteViews views = new RemoteViews(context.getPackageName(), layout);
        views.setInt(R.id.widget_root, "setLayoutDirection",
                arabic ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        int text = night ? DARK_TEXT : LIGHT_TEXT;
        int text2 = night ? DARK_TEXT2 : LIGHT_TEXT2;
        int icon = night ? DARK_ICON : LIGHT_ICON;
        int accent = night ? ACCENT_DARK : ACCENT_LIGHT;
        int panel = night ? R.drawable.bg_glass_panel_dark : R.drawable.bg_glass_panel_light;
        int pill = night ? R.drawable.bg_glass_pill_dark : R.drawable.bg_glass_pill_light;
        int circle = night ? R.drawable.bg_glass_circle_dark : R.drawable.bg_glass_circle_light;
        int row = night ? R.drawable.bg_widget_row_dark : R.drawable.bg_widget_row_light;
        views.setInt(R.id.widget_root, "setBackgroundResource", panel);

        if (shape == 0) {
            // Smallest shape: the nearest date alone, and the whole panel opens the list.
            views.setInt(R.id.widget_small_accent, "setBackgroundResource", R.drawable.bg_widget_accent);
            views.setInt(R.id.widget_small_icon, "setColorFilter", text2);
            if (upcoming.isEmpty()) {
                views.setTextViewText(R.id.widget_small_title,
                        context.getString(R.string.widget_no_exam));
                views.setTextColor(R.id.widget_small_title, text);
                views.setViewVisibility(R.id.widget_small_when, View.GONE);
            } else {
                Dates.Entry next = upcoming.get(0);
                views.setTextViewText(R.id.widget_small_title, subjectOf(titleOf(context, next)));
                views.setTextColor(R.id.widget_small_title, text);
                views.setViewVisibility(R.id.widget_small_when, View.VISIBLE);
                views.setTextViewText(R.id.widget_small_when, whenOf(context, next));
                views.setTextColor(R.id.widget_small_when, text2);
            }
            views.setOnClickPendingIntent(R.id.widget_root, open(raw,
                    new Intent(raw, MainActivity.class)
                            .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES), 16));
            return views;
        }

        if (shape == 1) {
            // Basic shape: refresh control, three shortcuts, one or two dates, one footer line.
            views.setInt(R.id.widget_refresh, "setBackgroundResource", circle);
            views.setInt(R.id.widget_refresh, "setColorFilter", icon);
            views.setInt(R.id.widget_shortcut_platform, "setBackgroundResource", pill);
            views.setInt(R.id.widget_shortcut_haytham, "setBackgroundResource", pill);
            views.setInt(R.id.widget_shortcut_notices, "setBackgroundResource", pill);
            views.setInt(R.id.widget_icon_platform, "setColorFilter", text);
            views.setInt(R.id.widget_icon_haytham, "setColorFilter", text);
            views.setInt(R.id.widget_icon_notices, "setColorFilter", text);
            views.setTextColor(R.id.widget_label_platform, text);
            views.setTextColor(R.id.widget_label_haytham, text);
            views.setTextColor(R.id.widget_label_notices, text);
            views.setTextViewText(R.id.widget_label_platform, context.getString(R.string.site1_title));
            views.setTextViewText(R.id.widget_label_haytham, context.getString(R.string.site2_title));
            views.setTextViewText(R.id.widget_label_notices, context.getString(R.string.widget_notices));

            views.setOnClickPendingIntent(R.id.widget_shortcut_platform, open(raw,
                    new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_SITE, "1"), 11));
            views.setOnClickPendingIntent(R.id.widget_shortcut_haytham, open(raw,
                    new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_SITE, "2"), 12));
            views.setOnClickPendingIntent(R.id.widget_shortcut_notices, open(raw,
                    new Intent(raw, NotificationsActivity.class), 13));

            Intent refreshIntent = new Intent(raw, ExamWidget.class)
                    .setAction(ACTION_REFRESH)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
            views.setOnClickPendingIntent(R.id.widget_refresh,
                    PendingIntent.getBroadcast(raw, 4100 + id, refreshIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

            views.setInt(R.id.widget_exam_strip, "setBackgroundResource", row);
            views.setInt(R.id.widget_exam_strip2, "setBackgroundResource", row);
            views.setInt(R.id.widget_accent, "setBackgroundResource", R.drawable.bg_widget_accent);
            views.setInt(R.id.widget_accent2, "setBackgroundResource", R.drawable.bg_widget_accent);
            views.setInt(R.id.widget_exam_icon, "setColorFilter", text2);
            views.setInt(R.id.widget_exam_icon2, "setColorFilter", text2);
            views.setTextColor(R.id.widget_exam_title, text);
            views.setTextColor(R.id.widget_exam_title2, text);
            views.setTextColor(R.id.widget_exam_when, text2);
            views.setTextColor(R.id.widget_exam_when2, text2);
            views.setTextColor(R.id.widget_status, text2);
            views.setInt(R.id.widget_all, "setBackgroundResource", pill);
            views.setTextColor(R.id.widget_all, text);
            views.setTextViewText(R.id.widget_all, context.getString(R.string.widget_all));
            views.setOnClickPendingIntent(R.id.widget_all, open(raw,
                    new Intent(raw, MainActivity.class)
                            .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES), 15));

            if (upcoming.isEmpty()) {
                views.setTextViewText(R.id.widget_exam_title,
                        context.getString(R.string.widget_no_exam));
                views.setTextColor(R.id.widget_exam_title, text);
                views.setViewVisibility(R.id.widget_exam_when, View.GONE);
                views.setOnClickPendingIntent(R.id.widget_exam_strip, open(raw,
                        new Intent(raw, MainActivity.class)
                                .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES), 14));
                views.setViewVisibility(R.id.widget_exam_strip2, View.GONE);
                setStatus(views, context, id, R.string.widget_empty_hint, loading);
                return views;
            }

            Dates.Entry next = upcoming.get(0);
            views.setTextViewText(R.id.widget_exam_title, subjectOf(titleOf(context, next)));
            views.setViewVisibility(R.id.widget_exam_when, View.VISIBLE);
            views.setTextViewText(R.id.widget_exam_when, whenOf(context, next));
            views.setOnClickPendingIntent(R.id.widget_exam_strip, open(raw, detailOf(raw, next), 14));

            boolean second = height >= TWO_ROW_MIN_DP && upcoming.size() > 1;
            if (second) {
                Dates.Entry two = upcoming.get(1);
                views.setViewVisibility(R.id.widget_exam_strip2, View.VISIBLE);
                views.setTextViewText(R.id.widget_exam_title2, subjectOf(titleOf(context, two)));
                views.setTextViewText(R.id.widget_exam_when2, whenOf(context, two));
                views.setOnClickPendingIntent(R.id.widget_exam_strip2, open(raw, detailOf(raw, two), 17));
            } else {
                views.setViewVisibility(R.id.widget_exam_strip2, View.GONE);
            }
            setStatus(views, context, id, 0, loading);
            return views;
        }

        // Expanded shape: header, the destination grid, the nearest date, and the home button.
        views.setInt(R.id.widget_menu, "setColorFilter", text);
        views.setInt(R.id.widget_bell, "setBackgroundResource", circle);
        views.setInt(R.id.widget_bell, "setColorFilter", text);
        views.setInt(R.id.widget_logo, "setColorFilter", accent);
        views.setTextColor(R.id.widget_name, text);
        views.setTextColor(R.id.widget_version, text2);
        views.setTextColor(R.id.widget_status, text2);
        views.setTextViewText(R.id.widget_name, context.getString(R.string.app_name));
        String version = "";
        try {
            version = UpdateChecker.displayVersion(context);
        } catch (Throwable ignored) {
        }
        views.setTextViewText(R.id.widget_version,
                context.getString(R.string.widget_version_line, version));
        views.setOnClickPendingIntent(R.id.widget_menu, open(raw,
                new Intent(raw, MainActivity.class), 30));
        views.setOnClickPendingIntent(R.id.widget_bell, open(raw,
                new Intent(raw, NotificationsActivity.class), 31));

        int[] cells = {R.id.widget_go_1, R.id.widget_go_2, R.id.widget_go_3,
                R.id.widget_go_4, R.id.widget_go_5, R.id.widget_go_6};
        int[] cellIcons = {R.id.widget_go_1_icon, R.id.widget_go_2_icon, R.id.widget_go_3_icon,
                R.id.widget_go_4_icon, R.id.widget_go_5_icon, R.id.widget_go_6_icon};
        int[] cellLabels = {R.id.widget_go_1_label, R.id.widget_go_2_label, R.id.widget_go_3_label,
                R.id.widget_go_4_label, R.id.widget_go_5_label, R.id.widget_go_6_label};
        int[] cellChev = {R.id.widget_go_1_chev, R.id.widget_go_2_chev, R.id.widget_go_3_chev,
                R.id.widget_go_4_chev, R.id.widget_go_5_chev, R.id.widget_go_6_chev};
        String[] labels = {
                context.getString(R.string.site1_title),
                context.getString(R.string.site2_title),
                context.getString(R.string.row_files),
                context.getString(R.string.dates_row),
                context.getString(R.string.settings_title),
                context.getString(R.string.about_title)};
        Intent[] targets = {
                new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_SITE, "1"),
                new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_SITE, "2"),
                new Intent(raw, FilesActivity.class),
                new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES),
                new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, Nav.TAB_SETTINGS),
                new Intent(raw, AboutActivity.class)};
        for (int i = 0; i < cells.length; i++) {
            views.setInt(cells[i], "setBackgroundResource", pill);
            views.setInt(cellIcons[i], "setColorFilter", accent);
            views.setInt(cellChev[i], "setColorFilter", text2);
            views.setTextColor(cellLabels[i], text);
            views.setTextViewText(cellLabels[i], labels[i]);
            views.setOnClickPendingIntent(cells[i], open(raw, targets[i], 40 + i));
        }

        views.setInt(R.id.widget_primary, "setBackgroundResource",
                night ? R.drawable.bg_widget_primary_dark : R.drawable.bg_widget_primary_light);
        views.setInt(R.id.widget_primary_icon, "setColorFilter", ON_PRIMARY);
        views.setTextColor(R.id.widget_primary_label, ON_PRIMARY);
        views.setTextViewText(R.id.widget_primary_label, context.getString(R.string.widget_primary));
        views.setOnClickPendingIntent(R.id.widget_primary, open(raw,
                new Intent(raw, MainActivity.class).putExtra(MainActivity.EXTRA_TAB, Nav.TAB_HOME), 50));

        setStatus(views, context, id, 0, loading);
        return views;
    }

    /** Opening one date: the Dates section, scrolled to it. */
    private static Intent detailOf(Context context, Dates.Entry entry) {
        return new Intent(context, MainActivity.class)
                .putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES)
                .putExtra(MainActivity.EXTRA_FOCUS_DATE, entry.at);
    }

    /** Width of the cell, in dp, taking whichever bound the launcher fills in. */
    private static int widthDp(Context raw, int id) {
        Bundle options = AppWidgetManager.getInstance(raw).getAppWidgetOptions(id);
        if (options == null) {
            return 0;
        }
        return Math.max(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0));
    }

    /**
     * The quiet line under the strip: what the widget is doing, or nothing at all. A refresh in
     * progress is said first; a list that has not been repainted for a day is dated.
     */
    private static void setStatus(RemoteViews views, Context context, int id, int emptyHint) {
        setStatus(views, context, id, emptyHint, false);
    }

    private static void setStatus(RemoteViews views, Context context, int id, int emptyHint,
                                  boolean loading) {
        int textId = 0;
        if (emptyHint != 0) {
            textId = emptyHint;
        } else if (loading) {
            textId = R.string.widget_status_loading;
        } else {
            long at = WidgetStore.refreshedAt(context, id);
            if (at > 0L && System.currentTimeMillis() - at > STALE_MS) {
                views.setTextViewText(R.id.widget_status,
                        context.getString(R.string.widget_status_stale,
                                android.text.format.DateFormat.getMediumDateFormat(context)
                                        .format(new java.util.Date(at))));
                views.setViewVisibility(R.id.widget_status, View.VISIBLE);
                return;
            }
        }
        if (textId == 0) {
            views.setViewVisibility(R.id.widget_status, View.GONE);
        } else {
            views.setTextViewText(R.id.widget_status, context.getString(textId));
            views.setViewVisibility(R.id.widget_status, View.VISIBLE);
        }
    }

    /** What this widget shows: everything, the exams only, or just the nearest date. */
    private static List<Dates.Entry> upcoming(Context context, String mode) {
        List<Dates.Entry> out = new ArrayList<Dates.Entry>();
        long now = System.currentTimeMillis();
        String exam = context.getString(R.string.sched_seed_exam);
        String practical = context.getString(R.string.sched_seed_practical);
        for (Dates.Entry entry : Dates.load(context)) {
            if (entry.at < now) {
                continue;
            }
            if (WidgetStore.MODE_EXAMS.equals(mode)) {
                String title = entry.title == null ? "" : entry.title;
                if (!title.contains(exam) && !title.contains(practical)) {
                    continue;
                }
            }
            out.add(entry);
            if (WidgetStore.MODE_NEAREST.equals(mode)) {
                break;
            }
        }
        java.util.Collections.sort(out, new java.util.Comparator<Dates.Entry>() {
            @Override
            public int compare(Dates.Entry a, Dates.Entry b) {
                return a.at < b.at ? -1 : (a.at > b.at ? 1 : 0);
            }
        });
        return out;
    }

    /**
     * The list rows carry the subject only. The kind («امتحان») is already said by the strip, and
     * repeating it in every row costs the room the subject needs to stay readable.
     */
    private static String subjectOf(String title) {
        if (title == null) {
            return "";
        }
        int dash = title.indexOf('\u2014');
        if (dash >= 0 && dash + 1 < title.length()) {
            String rest = title.substring(dash + 1).trim();
            if (rest.length() > 0) {
                return rest;
            }
        }
        return title.trim();
    }

    private static String titleOf(Context context, Dates.Entry entry) {
        String title = entry.title == null ? "" : entry.title.trim();
        return title.isEmpty() ? context.getString(R.string.widget_exam_default) : title;
    }

    /** The date, and the time only when the entry really has one. */
    private static String whenOf(Context context, Dates.Entry entry) {
        String when = dateText(context, entry.at);
        if (hasTime(entry.at)) {
            when = when + " \u00b7 " + Dates.timeText(context, entry.at);
        }
        return when;
    }

    /** 23:59 is how the app stores "no time", so the widget shows the date alone then. */
    private static boolean hasTime(long at) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(at);
        return !(c.get(Calendar.HOUR_OF_DAY) == 23 && c.get(Calendar.MINUTE) == 59);
    }

    /** "الأحد 20 ديسمبر": weekday, day number, month name, in the app's language. */
    private static String dateText(Context context, long at) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(at);
        String[] days = context.getResources().getStringArray(R.array.widget_days);
        String[] months = context.getResources().getStringArray(R.array.widget_months);
        int day = c.get(Calendar.DAY_OF_WEEK) - 1;
        int month = c.get(Calendar.MONTH);
        return days[day] + " " + c.get(Calendar.DAY_OF_MONTH) + " " + months[month];
    }
}
