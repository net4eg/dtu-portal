package com.ziad.dtuportal;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.CalendarContract;

import java.util.TimeZone;

/**
 * «ضيفه على تقويم الموبايل»: hands one of his dates to the phone's own calendar.
 *
 * <p>The editor opens with the title, the date and the time already filled, and he saves it. The
 * app writes nothing itself and asks for no calendar permission: the date already has the app's own
 * reminder, and the calendar entry is there so it shows up where he looks at his week. The reminder
 * inside the calendar stays his choice in the editor.
 */
final class CalendarAdd {

    /** A class is an hour on the timetable: the entry covers it, not the whole day. */
    private static final long DURATION_MS = 60L * 60L * 1000L;

    private CalendarAdd() {
    }

    static void add(final Activity activity, Dates.Entry entry) {
        if (activity == null || entry == null) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI);
        intent.putExtra(CalendarContract.Events.TITLE, entry.title);
        intent.putExtra(CalendarContract.Events.DESCRIPTION,
                activity.getString(R.string.calendar_event_note));
        intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, entry.at);
        intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, entry.at + DURATION_MS);
        intent.putExtra(CalendarContract.Events.ALL_DAY, false);
        // The phone's own zone: the date is stored as the wall clock he reads on the screen.
        intent.putExtra(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException missing) {
            // No calendar app answers this on the phone: say it plainly instead of nothing.
            sayMissing(activity);
        } catch (Throwable t) {
            sayMissing(activity);
        }
    }

    private static void sayMissing(Activity activity) {
        AppDialog.show(activity,
                activity.getString(R.string.calendar_missing_title),
                activity.getString(R.string.calendar_missing_body),
                activity.getString(R.string.calendar_ok), null, null, null);
    }
}
