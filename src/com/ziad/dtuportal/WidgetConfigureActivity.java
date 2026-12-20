package com.ziad.dtuportal;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.RadioButton;

/**
 * Asked once, when a widget is dropped on the home screen: what should this one show?
 *
 * Every widget keeps its own answer, so one can carry all the dates while another carries only
 * the exams. The launcher reopens this screen whenever he asks for a widget's settings.
 */
public class WidgetConfigureActivity extends Activity {

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Cancel by default: a widget only exists once he has actually saved a choice.
        setResult(RESULT_CANCELED);
        setContentView(R.layout.activity_widget_config);
        Glass.apply(this);
        Motion.apply(this);

        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }

        String mode = WidgetStore.mode(this, widgetId);
        ((RadioButton) findViewById(R.id.mode_all)).setChecked(WidgetStore.MODE_ALL.equals(mode));
        ((RadioButton) findViewById(R.id.mode_exams)).setChecked(WidgetStore.MODE_EXAMS.equals(mode));
        ((RadioButton) findViewById(R.id.mode_nearest)).setChecked(WidgetStore.MODE_NEAREST.equals(mode));

        findViewById(R.id.btn_widget_save).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                WidgetStore.setMode(WidgetConfigureActivity.this, widgetId, chosen());
                ExamWidget.refresh(WidgetConfigureActivity.this);
                Intent result = new Intent();
                result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
                setResult(RESULT_OK, result);
                finish();
            }
        });
        findViewById(R.id.btn_widget_cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    private String chosen() {
        if (((RadioButton) findViewById(R.id.mode_exams)).isChecked()) {
            return WidgetStore.MODE_EXAMS;
        }
        if (((RadioButton) findViewById(R.id.mode_nearest)).isChecked()) {
            return WidgetStore.MODE_NEAREST;
        }
        return WidgetStore.MODE_ALL;
    }
}
