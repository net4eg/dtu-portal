package com.ziad.dtuportal;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/**
 * The ten exam dates he confirmed, written into the list once, as if he had typed them himself.
 *
 * This exists because the timetable the faculty uploaded is a scan that no offline reader can
 * turn into dates reliably, and a wrong exam date is worse than none. The list below is his own
 * confirmed schedule, so nothing here is guessed; each entry is an ordinary reminder he can edit
 * or delete, and the widget shows them exactly like the ones he types.
 *
 * Three rules are built in:
 *  - It runs once. The flag is stored with the app's other settings, so a restart, a re-read or
 *    an update over the top never adds a deleted entry back.
 *  - Running it twice cannot duplicate anything. Every seeded entry's id is worked out from its
 *    own moment, and an id already on the list is skipped, so a process killed halfway through
 *    simply finishes the job on the next start.
 *  - It refuses to run in the production app at all. The seeding is tied to the Test package
 *    name, so a release build carries the class and never uses it.
 */
final class SeedDates {

    private static final String PREFS = "dtu_portal_prefs";
    private static final String KEY_SEEDED = "schedule_seed_v1";
    private static final String TEST_SUFFIX = ".test";
    private static final String SOURCE = "schedule";

    /** The finals: same hall, 1-3 PM, in the order the sheet lists them. */
    private static final Object[][] FINALS = {
            {2026, 12, 29, "Java Programming II"},
            {2027, 1, 2, "Advanced Programming in C"},
            {2027, 1, 5, "Computer Architecture"},
            {2027, 1, 9, "Microprocessor"},
            {2027, 1, 12, "Data Communication"},
            {2027, 1, 16, "Computer Graphics"},
    };

    /** The practicals: the sheet gives a 9 AM - 3 PM window, so the entry sits at its start. */
    private static final Object[][] PRACTICALS = {
            {2026, 12, 19, "Advanced C"},
            {2026, 12, 20, "Java"},
            {2026, 12, 21, "Graphics"},
            {2026, 12, 23, "Microprocessor"},
    };

    private SeedDates() {
    }

    static void apply(Context context) {
        if (context == null) {
            return;
        }
        // Test builds only: the production app must never gain entries he did not type.
        if (!BuildConfig.APPLICATION_ID.endsWith(TEST_SUFFIX)) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_SEEDED, false)) {
            return;
        }
        Set<Long> existing = new HashSet<Long>();
        for (Dates.Entry entry : Dates.load(context)) {
            existing.add(entry.id);
        }
        add(context, existing, FINALS, context.getString(R.string.sched_seed_exam), 13, 0);
        add(context, existing, PRACTICALS, context.getString(R.string.sched_seed_practical), 9, 0);
        prefs.edit().putBoolean(KEY_SEEDED, true).apply();
    }

    private static void add(Context context, Set<Long> existing, Object[][] rows, String kind,
                            int hour, int minute) {
        long now = System.currentTimeMillis();
        for (Object[] row : rows) {
            Calendar calendar = Calendar.getInstance();
            calendar.set((Integer) row[0], (Integer) row[1] - 1, (Integer) row[2],
                    hour, minute, 0);
            calendar.set(Calendar.MILLISECOND, 0);
            long at = calendar.getTimeInMillis();
            // A date that has already gone is not a reminder he can act on.
            if (at <= now) {
                continue;
            }
            long id = at + (hour == 13 ? 1L : 2L);
            if (!existing.add(id)) {
                continue;
            }
            Dates.Entry entry = new Dates.Entry();
            entry.id = id;
            entry.title = kind + " \u2014 " + row[3];
            entry.at = at;
            entry.leadMinutes = 1440;
            entry.source = SOURCE;
            Dates.add(context, entry);
        }
    }
}
