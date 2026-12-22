package com.ziad.dtuportal;

import android.content.Context;

import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The six final exam dates from his own sheet, built into the app for every user.
 *
 * The sheet is a scan no reader can turn into dates reliably, and a wrong exam date is worse than
 * none, so the six dates below are written here by hand from it. Each one is an ordinary reminder:
 * it shows in the list and in the widget exactly like a date he types, and he can edit it or
 * delete it like any other.
 *
 * Four rules are built in:
 *  - It merges, it does not insert once. Every launch checks the six and adds only the ones that
 *    are missing, so an update over the top, a fresh install or a cleared app all end up with the
 *    same list, and nothing is ever added twice.
 *  - A date he deleted stays deleted. Removing a row records its identity, and the merge skips it
 *    for good instead of putting it back on the next launch.
 *  - His own entry wins. If anything already sits at the same day and hour - whether he typed it,
 *    or edited the built-in one and moved it - nothing is added.
 *  - A date that has already gone is skipped. It could not fire, and it would only clutter the
 *    list and the widget.
 */
final class SeedDates {

    private static final String SOURCE = "builtin";

    /** The finals: same hall, 1-3 PM, in the order the sheet lists them. */
    private static final Object[][] FINALS = {
            {2026, 12, 29, "Java Programming II"},
            {2027, 1, 2, "Advanced Programming in C"},
            {2027, 1, 5, "Computer Architecture"},
            {2027, 1, 9, "Microprocessor"},
            {2027, 1, 12, "Data Communication"},
            {2027, 1, 16, "Computer Graphics"},
    };

    private SeedDates() {
    }

    static void apply(Context context) {
        if (context == null) {
            return;
        }
        List<Dates.Entry> all = Dates.load(context);
        Set<Long> ids = new HashSet<Long>();
        Set<String> slots = new HashSet<String>();
        for (Dates.Entry entry : all) {
            ids.add(entry.id);
            slots.add(slotOf(entry.at));
        }
        add(context, ids, slots, Dates.dismissed(context), FINALS,
                context.getString(R.string.sched_seed_exam), 13, 0);
    }

    private static void add(Context context, Set<Long> ids, Set<String> slots,
                            Set<String> dismissed, Object[][] rows, String kind,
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
            // The id is worked out from the date itself, so the same entry is always the same id.
            long id = at + (hour == 13 ? 1L : 2L);
            if (ids.contains(id)) {
                continue;
            }
            String slot = slotOf(at);
            if (slots.contains(slot)) {
                continue;
            }
            String title = kind + " \u2014 " + row[3];
            if (dismissed.contains(Dates.keyOf(title, at))) {
                continue;
            }
            Dates.Entry entry = new Dates.Entry();
            entry.id = id;
            entry.title = title;
            entry.at = at;
            entry.leadMinutes = 1440;
            entry.source = SOURCE;
            Dates.add(context, entry);
            ids.add(id);
            slots.add(slot);
        }
    }

    /** One reminder per day and hour: what tells a built-in apart from one already listed. */
    private static String slotOf(long at) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(at);
        return calendar.get(Calendar.YEAR) + "-" + calendar.get(Calendar.DAY_OF_YEAR)
                + "-" + calendar.get(Calendar.HOUR_OF_DAY);
    }
}
