package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * What the app read off the page, offered for confirmation. Nothing is saved here until the
 * user ticks it and taps the button; a wrong guess simply stays unticked.
 */
public class DatesReviewActivity extends Activity {

    public static final String EXTRA_CANDIDATES = "extra_candidates";

    private final List<CheckBox> boxes = new ArrayList<CheckBox>();
    private final List<DateScan.Candidate> candidates = new ArrayList<DateScan.Candidate>();

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dates_review);
        Glass.apply(this);
        Motion.apply(this);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        LinearLayout list = (LinearLayout) findViewById(R.id.candidate_list);
        LayoutInflater inflater = LayoutInflater.from(this);
        String raw = getIntent().getStringExtra(EXTRA_CANDIDATES);
        candidates.addAll(parse(raw));
        long now = System.currentTimeMillis();
        for (DateScan.Candidate candidate : candidates) {
            if (candidate.at <= now) {
                continue;
            }
            View row = inflater.inflate(R.layout.item_candidate, list, false);
            CheckBox box = (CheckBox) row.findViewById(R.id.item_check);
            TextView title = (TextView) row.findViewById(R.id.item_title);
            TextView when = (TextView) row.findViewById(R.id.item_when);
            title.setText(candidate.title);
            when.setText(DateFormat.getMediumDateFormat(this).format(new Date(candidate.at)));
            boxes.add(box);
            list.addView(row);
        }

        findViewById(R.id.btn_add_selected).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addSelected();
            }
        });
    }

    private List<DateScan.Candidate> parse(String raw) {
        List<DateScan.Candidate> out = new ArrayList<DateScan.Candidate>();
        if (raw == null) {
            return out;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                DateScan.Candidate c = new DateScan.Candidate();
                c.title = o.optString("title", "");
                c.at = o.optLong("at", 0L);
                if (c.at > System.currentTimeMillis() && c.title.length() > 0) {
                    out.add(c);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private void addSelected() {
        int added = 0;
        for (int i = 0; i < candidates.size() && i < boxes.size(); i++) {
            if (!boxes.get(i).isChecked()) {
                continue;
            }
            DateScan.Candidate c = candidates.get(i);
            Dates.Entry entry = new Dates.Entry();
            entry.title = c.title;
            entry.at = c.at;
            entry.leadMinutes = 1440;
            Dates.add(this, entry);
            added++;
        }
        if (added == 0) {
            Toast.makeText(this, R.string.dates_none_selected, Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, getResources().getQuantityString(
                R.plurals.dates_added, added, added), Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Lock.require(this)) {
            return;
        }
        UpdateGate.enforce(this);
    }
}
