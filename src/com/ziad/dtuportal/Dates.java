package com.ziad.dtuportal;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * The reminder list: deadlines he typed in, or dates he confirmed after the app read them
 * off a portal page. Everything stays on the phone; each entry is backed by one alarm.
 */
final class Dates {

    static final class Entry {
        long id;
        String title = "";
        /** The deadline itself, in wall clock milliseconds. */
        long at;
        /** How long before the deadline to remind, in minutes. */
        int leadMinutes;
        boolean fired;
        /** "schedule" when the app wrote it from a timetable; empty for what he typed. */
        String source = "";

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("title", title);
                o.put("at", at);
                o.put("lead", leadMinutes);
                o.put("fired", fired);
                o.put("source", source);
            } catch (Exception ignored) {
            }
            return o;
        }

        static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optLong("id", 0L);
            e.title = o.optString("title", "");
            e.at = o.optLong("at", 0L);
            e.leadMinutes = o.optInt("lead", 1440);
            e.fired = o.optBoolean("fired", false);
            e.source = o.optString("source", "");
            return e;
        }
    }

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY = "saved_dates";
    /** The whole feature can be switched off in Settings; off means off. */
    private static final String KEY_ENABLED = "dates_enabled";
    /** Dates he removed on purpose: the automatic pass never puts them back. */
    private static final String KEY_DISMISSED = "dismissed_dates";

    private Dates() {
    }

    static List<Entry> load(Context context) {
        List<Entry> out = new ArrayList<Entry>();
        try {
            String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY, "");
            if (raw == null || raw.length() == 0) {
                return out;
            }
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o != null) {
                    out.add(Entry.fromJson(o));
                }
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.at < b.at ? -1 : (a.at == b.at ? 0 : 1);
            }
        });
        return out;
    }

    static void save(Context context, List<Entry> entries) {
        JSONArray array = new JSONArray();
        for (Entry e : entries) {
            array.put(e.toJson());
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, array.toString()).apply();
        // The widget shows the same list, and the launcher only redraws when told.
        ExamWidget.refresh(context);
    }

    static void add(Context context, Entry entry) {
        List<Entry> all = load(context);
        if (entry.id == 0L) {
            entry.id = System.currentTimeMillis();
        }
        all.add(entry);
        save(context, all);
        schedule(context, entry);
    }

    static void remove(Context context, long id) {
        List<Entry> all = load(context);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id == id) {
                // Deleting it means he does not want it; the scan must not bring it back.
                dismiss(context, keyOf(all.get(i).title, all.get(i).at));
                cancel(context, all.get(i));
                all.remove(i);
            }
        }
        save(context, all);
    }

    /**
     * The time as the app shows it: always 12-hour with an explicit ص/م (AM/PM), built here
     * rather than from a locale pattern, so the meridiem can never be wrong or missing.
     */
    static String timeText(Context context, long at) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(at);
        int hour24 = c.get(java.util.Calendar.HOUR_OF_DAY);
        int hour12 = ((hour24 + 11) % 12) + 1;
        String meridiem = context.getString(hour24 < 12 ? R.string.time_am : R.string.time_pm);
        return context.getString(R.string.time_12h, hour12, c.get(java.util.Calendar.MINUTE), meridiem);
    }

    /** Identity of a deadline, used to avoid listing the same one twice. */
    static String keyOf(String title, long at) {
        String t = title == null ? "" : title.trim().toLowerCase(java.util.Locale.ENGLISH);
        return t + "|" + at;
    }

    private static java.util.Set<String> dismissed(Context context) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        try {
            String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_DISMISSED, "");
            if (raw != null && raw.length() > 0) {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    String k = array.optString(i, "");
                    if (k.length() > 0) {
                        out.add(k);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static void dismiss(Context context, String key) {
        if (key == null || key.length() == 0) {
            return;
        }
        java.util.Set<String> all = dismissed(context);
        if (!all.add(key)) {
            return;
        }
        JSONArray array = new JSONArray();
        for (String k : all) {
            array.put(k);
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_DISMISSED, array.toString()).apply();
    }

    /**
     * Adds what a page showed. Skips anything already listed and anything he removed before,
     * and returns the ids it created so the caller can offer one-tap undo.
     */
    static List<Long> addFromScan(Context context, List<DateScan.Candidate> found) {
        List<Long> added = new ArrayList<Long>();
        List<Entry> all = load(context);
        java.util.Set<String> seen = dismissed(context);
        for (Entry e : all) {
            seen.add(keyOf(e.title, e.at));
        }
        long now = System.currentTimeMillis();
        long base = now;
        for (DateScan.Candidate c : found) {
            // A deadline that has already gone is not a reminder: it never fires, it only clutters.
            if (c == null || c.at <= now || c.title == null || c.title.length() == 0) {
                continue;
            }
            String key = keyOf(c.title, c.at);
            if (!seen.add(key)) {
                continue;
            }
            Entry entry = new Entry();
            entry.id = base + added.size();
            entry.title = c.title;
            entry.at = c.at;
            entry.leadMinutes = 1440;
            all.add(entry);
            added.add(entry.id);
        }
        if (!added.isEmpty()) {
            save(context, all);
            for (Entry e : all) {
                if (added.contains(e.id)) {
                    schedule(context, e);
                }
            }
        }
        return added;
    }

    /** Changes one entry in place, keeping its id so the undo batch stays coherent. */
    static void update(Context context, Entry entry) {
        List<Entry> all = load(context);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id == entry.id) {
                cancel(context, all.get(i));
                all.set(i, entry);
                save(context, all);
                schedule(context, entry);
                return;
            }
        }
        add(context, entry);
    }

    static void removeAll(Context context, List<Long> ids) {
        for (Long id : ids) {
            remove(context, id);
        }
    }

    static boolean enabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, true);
    }

    /** Switching it off cancels every pending alarm; switching it back on re-arms them. */
    static void setEnabled(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, on).apply();
        if (on) {
            scheduleAll(context);
        } else {
            for (Entry e : load(context)) {
                cancel(context, e);
            }
        }
    }

    /** After a reboot the alarms are gone; this puts them back. */
    static void scheduleAll(Context context) {
        long now = System.currentTimeMillis();
        for (Entry e : load(context)) {
            if (e.at > now) {
                schedule(context, e);
            }
        }
    }

    static void schedule(Context context, Entry entry) {
        if (!enabled(context) || entry.fired) {
            return;
        }
        try {
            AlarmManager manager =
                    (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) {
                return;
            }
            long trigger = ReminderTiming.trigger(entry.at, entry.leadMinutes,
                    System.currentTimeMillis());
            if (trigger <= 0L) {
                return;
            }
            // Exact when Android allows it, otherwise the closest inexact delivery.
            try {
                if (android.os.Build.VERSION.SDK_INT >= 31 && !manager.canScheduleExactAlarms()) {
                    throw new SecurityException("exact alarms not allowed");
                }
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger,
                            pending(context, entry));
                } else {
                    manager.setExact(AlarmManager.RTC_WAKEUP, trigger, pending(context, entry));
                }
            } catch (Throwable exactFailed) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger,
                        pending(context, entry));
            }
        } catch (Throwable ignored) {
        }
    }

    /** Ignore stale broadcasts for deleted/changed entries and deliver each reminder only once. */
    static boolean markFired(Context context, long id, long at, int lead) {
        if (!ReminderTiming.shouldDeliver(at, lead, System.currentTimeMillis())) {
            return false;
        }
        List<Entry> all = load(context);
        for (Entry e : all) {
            if (e.id == id && e.at == at && e.leadMinutes == lead && !e.fired) {
                e.fired = true;
                save(context, all);
                return true;
            }
        }
        return false;
    }

    /** True when Android will let a reminder fire at the exact minute. */
    static boolean exactAllowed(Context context) {
        try {
            if (android.os.Build.VERSION.SDK_INT < 31) {
                return true;
            }
            AlarmManager manager =
                    (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            return manager != null && manager.canScheduleExactAlarms();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The system screen where "Alarms & reminders" is granted to this app. */
    static android.content.Intent exactSettingsIntent(Context context) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                return new android.content.Intent(
                        android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        android.net.Uri.parse("package:" + context.getPackageName()));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static void cancel(Context context, Entry entry) {
        try {
            AlarmManager manager =
                    (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (manager != null) {
                manager.cancel(pending(context, entry));
            }
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent pending(Context context, Entry entry) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.putExtra("id", entry.id);
        intent.putExtra("title", entry.title);
        intent.putExtra("at", entry.at);
        intent.putExtra("lead", entry.leadMinutes);
        int code = (int) (entry.id & 0x7fffffff);
        return PendingIntent.getBroadcast(context, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
