package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Intent;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Date;
import java.util.List;

/** The list of reminders: what he typed in, and what he confirmed from a page. */
final class DatesScreen {

    /** A saved date to highlight the next time the list is drawn, 0 for none. */
    private static long focusId;

    private DatesScreen() {
    }

    /** Asks the next redraw to highlight this saved date, when a notification points at one. */
    static void setFocus(long id) {
        focusId = id;
    }

    /** Builds the section once; the tab host keeps this view and only redraws the list. */
    static View create(Activity host) {
        final Activity activity = host;
        View root = LayoutInflater.from(host).inflate(R.layout.content_dates, null, false);
        root.findViewById(R.id.btn_add).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activity.startActivity(new Intent(activity, AddDateActivity.class));
            }
        });
        refresh(host, root);
        return root;
    }

    /** Redraws the list from what is saved now. */
    static void refresh(final Activity host, final View root) {
        if (root == null) {
            return;
        }
        final LinearLayout list = (LinearLayout) root.findViewById(R.id.date_list);
        final View emptyView = root.findViewById(R.id.empty_view);
        if (list == null || emptyView == null) {
            return;
        }
        final long focus = focusId;
        focusId = 0L;
        list.removeAllViews();
        List<Dates.Entry> entries = Dates.load(host);
        emptyView.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        View focused = null;
        LayoutInflater inflater = LayoutInflater.from(host);
        for (final Dates.Entry entry : entries) {
            View row = inflater.inflate(R.layout.item_date, list, false);
            TextView title = (TextView) row.findViewById(R.id.item_title);
            TextView when = (TextView) row.findViewById(R.id.item_when);
            TextView source = (TextView) row.findViewById(R.id.item_source);
            if (source != null) {
                boolean fromSchedule = entry.source != null
                        && entry.source.length() > 0;
                source.setVisibility(fromSchedule ? View.VISIBLE : View.GONE);
                if (fromSchedule) {
                    source.setText(R.string.sched_source_schedule);
                }
            }
            title.setText(entry.title);
            when.setText(describe(host, entry));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(host, AddDateActivity.class);
                    intent.putExtra(AddDateActivity.EXTRA_EDIT_ID, entry.id);
                    host.startActivity(intent);
                }
            });
            View calendar = row.findViewById(R.id.btn_calendar);
            if (calendar != null) {
                calendar.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        CalendarAdd.add(host, entry);
                    }
                });
            }
            row.findViewById(R.id.btn_delete).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Dates.remove(host, entry.id);
                    refresh(host, root);
                }
            });
            if (entry.id == focus) {
                row.setBackgroundResource(R.drawable.bg_card_focus);
                focused = row;
            }
            list.addView(row);
        }
        View note = root.findViewById(R.id.focus_note);
        if (note != null) {
            note.setVisibility(focus != 0L && focused == null ? View.VISIBLE : View.GONE);
        }
        if (focus != 0L && focused != null) {
            final View target = focused;
            final ScrollView scroll = (ScrollView) root.findViewById(R.id.dates_scroll);
            if (scroll != null) {
                scroll.post(new Runnable() {
                    @Override
                    public void run() {
                        scroll.smoothScrollTo(0, Math.max(0, target.getTop() - 16));
                    }
                });
            }
        }
    }

    private static String describe(Activity host, Dates.Entry entry) {
        String date = DateFormat.getMediumDateFormat(host).format(new Date(entry.at));
        String time = Dates.timeText(host, entry.at);
        String lead;
        if (entry.leadMinutes <= 0) {
            lead = host.getString(R.string.lead_at);
        } else if (entry.leadMinutes < 60) {
            lead = host.getResources().getQuantityString(
                    R.plurals.lead_minutes, entry.leadMinutes, entry.leadMinutes);
        } else if (entry.leadMinutes < 1440) {
            int hours = entry.leadMinutes / 60;
            lead = host.getResources().getQuantityString(R.plurals.lead_hours, hours, hours);
        } else {
            int days = entry.leadMinutes / 1440;
            lead = host.getResources().getQuantityString(R.plurals.lead_days, days, days);
        }
        return date + " " + time + " \u00b7 " + lead;
    }
}
