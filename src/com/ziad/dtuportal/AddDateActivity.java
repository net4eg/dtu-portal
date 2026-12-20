package com.ziad.dtuportal;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.util.Calendar;
import java.util.Date;

/** Adds one reminder by hand. This path works with no network and no portal at all. */
public class AddDateActivity extends Activity {

    private static final int[] LEADS = {0, 10, 15, 60, 1440, 4320};
    /** Set when he tapped an existing reminder: save then changes it instead of adding. */
    public static final String EXTRA_EDIT_ID = "extra_edit_id";

    private EditText inputTitle;
    private TextView dateValue;
    private TextView timeValue;
    private Button saveButton;
    private Calendar chosen = Calendar.getInstance();
    private boolean hasTime;
    private Dates.Entry editing;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_date);
        Glass.apply(this);
        Motion.apply(this);

        inputTitle = (EditText) findViewById(R.id.input_title);
        dateValue = (TextView) findViewById(R.id.value_date);
        timeValue = (TextView) findViewById(R.id.value_time);
        saveButton = (Button) findViewById(R.id.btn_save);

        chosen.set(Calendar.HOUR_OF_DAY, 9);
        chosen.set(Calendar.MINUTE, 0);
        chosen.set(Calendar.SECOND, 0);
        chosen.set(Calendar.MILLISECOND, 0);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.row_date).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new DatePickerDialog(AddDateActivity.this, new DatePickerDialog.OnDateSetListener() {
                    @Override
                    public void onDateSet(DatePicker view, int year, int month, int day) {
                        chosen.set(Calendar.YEAR, year);
                        chosen.set(Calendar.MONTH, month);
                        chosen.set(Calendar.DAY_OF_MONTH, day);
                        paint();
                    }
                }, chosen.get(Calendar.YEAR), chosen.get(Calendar.MONTH),
                        chosen.get(Calendar.DAY_OF_MONTH)).show();
            }
        });

        findViewById(R.id.row_time).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Follow the phone's own 12/24-hour setting. On a 12-hour phone this shows the
                // AM/PM buttons, so ص and م are both reachable; before, it was forced to 24-hour,
                // which left no way to say "evening".
                // Always the 12-hour dialog, so ص and م are both on screen and tappable.
                boolean twentyFour = false;
                new TimePickerDialog(AddDateActivity.this, new TimePickerDialog.OnTimeSetListener() {
                    @Override
                    public void onTimeSet(TimePicker view, int hour, int minute) {
                        // Read the hour off the widget: it is always 0-23, whatever the picker
                        // showed, so 8 PM is stored as 20:00 and fires at 20:00.
                        int hourOfDay = Build.VERSION.SDK_INT >= 23 ? view.getHour() : hour;
                        int minutes = Build.VERSION.SDK_INT >= 23 ? view.getMinute() : minute;
                        chosen.set(Calendar.HOUR_OF_DAY, hourOfDay);
                        chosen.set(Calendar.MINUTE, minutes);
                        hasTime = true;
                        paint();
                    }
                }, chosen.get(Calendar.HOUR_OF_DAY), chosen.get(Calendar.MINUTE), twentyFour).show();
            }
        });

        findViewById(R.id.btn_clear_time).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hasTime = false;
                paint();
            }
        });

        Spinner lead = (Spinner) findViewById(R.id.spinner_lead);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, new String[]{
                getString(R.string.lead_at),
                getResources().getQuantityString(R.plurals.lead_minutes, 10, 10),
                getResources().getQuantityString(R.plurals.lead_minutes, 15, 15),
                getResources().getQuantityString(R.plurals.lead_hours, 1, 1),
                getResources().getQuantityString(R.plurals.lead_days, 1, 1),
                getResources().getQuantityString(R.plurals.lead_days, 3, 3)});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        lead.setAdapter(adapter);

        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });

        // Editing an existing reminder: same screen, prefilled.
        long editId = getIntent().getLongExtra(EXTRA_EDIT_ID, 0L);
        if (editId != 0L) {
            for (Dates.Entry e : Dates.load(this)) {
                if (e.id == editId) {
                    editing = e;
                    break;
                }
            }
            if (editing != null) {
                inputTitle.setText(editing.title);
                chosen.setTimeInMillis(editing.at);
                hasTime = !(chosen.get(Calendar.HOUR_OF_DAY) == 23
                        && chosen.get(Calendar.MINUTE) == 59);
                lead.setSelection(indexForLead(editing.leadMinutes));
                saveButton.setText(R.string.dates_save_changes);
            }
        }
        paint();
    }

    private int indexForLead(int minutes) {
        for (int i = 0; i < LEADS.length; i++) {
            if (LEADS[i] == minutes) {
                return i;
            }
        }
        return 4;
    }

    private void paint() {
        dateValue.setText(DateFormat.getMediumDateFormat(this)
                .format(new Date(chosen.getTimeInMillis())));
        timeValue.setText(hasTime
                ? Dates.timeText(this, chosen.getTimeInMillis())
                : getString(R.string.no_time));
    }

    private void save() {
        String title = inputTitle.getText().toString().trim();
        if (title.length() == 0) {
            Toast.makeText(this, R.string.dates_need_title, Toast.LENGTH_SHORT).show();
            inputTitle.requestFocus();
            return;
        }
        Calendar when = (Calendar) chosen.clone();
        if (!hasTime) {
            when.set(Calendar.HOUR_OF_DAY, 23);
            when.set(Calendar.MINUTE, 59);
        }
        // Only a new reminder has to be in the future: an entry that already exists stays
        // editable after its moment has gone, which is what he needs to fix or clean it up.
        if (editing == null && when.getTimeInMillis() < System.currentTimeMillis()) {
            Toast.makeText(this, R.string.dates_in_past, Toast.LENGTH_SHORT).show();
            return;
        }
        Spinner lead = (Spinner) findViewById(R.id.spinner_lead);
        Dates.Entry entry = new Dates.Entry();
        entry.title = title;
        entry.at = when.getTimeInMillis();
        entry.leadMinutes = LEADS[Math.max(0, Math.min(LEADS.length - 1, lead.getSelectedItemPosition()))];
        if (editing != null) {
            entry.id = editing.id;
            // update() replaces the whole row, so where it came from has to travel with it.
            entry.source = editing.source;
            Dates.update(this, entry);
        } else {
            Dates.add(this, entry);
        }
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
