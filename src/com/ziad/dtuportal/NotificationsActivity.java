package com.ziad.dtuportal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;
import java.util.List;

/** Everything the app has notified him about, newest first, kept on this phone. */
public class NotificationsActivity extends Activity {

    private LinearLayout list;
    private View emptyView;
    private TextView clearButton;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notifications);
        Glass.apply(this);
        Motion.apply(this);

        list = (LinearLayout) findViewById(R.id.notice_list);
        emptyView = findViewById(R.id.empty_view);
        clearButton = (TextView) findViewById(R.id.btn_clear);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        clearButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClear();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Lock.require(this)) {
            return;
        }
        UpdateGate.enforce(this);
        render();
    }

    private void confirmClear() {
        AppDialog.show(this,
                getString(R.string.notices_clear_title),
                getString(R.string.notices_clear_body),
                getString(R.string.notices_clear_yes),
                new AppDialog.Action() {
                    @Override
                    public void run() {
                        NoticeLog.clear(NotificationsActivity.this);
                        render();
                    }
                },
                getString(R.string.cancel), null);
    }

    private void render() {
        list.removeAllViews();
        List<NoticeLog.Notice> notices = NoticeLog.load(this);
        emptyView.setVisibility(notices.isEmpty() ? View.VISIBLE : View.GONE);
        clearButton.setVisibility(notices.isEmpty() ? View.GONE : View.VISIBLE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (final NoticeLog.Notice notice : notices) {
            View row = inflater.inflate(R.layout.item_notice, list, false);
            TextView title = (TextView) row.findViewById(R.id.item_title);
            TextView body = (TextView) row.findViewById(R.id.item_body);
            TextView when = (TextView) row.findViewById(R.id.item_when);
            title.setText(notice.title);
            body.setText(notice.body);
            body.setVisibility(notice.body.length() > 0 ? View.VISIBLE : View.GONE);
            when.setText(kindLabel(notice) + " \u00b7 " + when(notice.at));
            row.findViewById(R.id.item_dot).setVisibility(notice.read ? View.INVISIBLE : View.VISIBLE);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(notice);
                }
            });
            list.addView(row);
        }
    }

    private String kindLabel(NoticeLog.Notice notice) {
        if (NoticeLog.KIND_UPDATE.equals(notice.kind)) {
            return getString(R.string.notices_kind_update);
        }
        if (NoticeLog.KIND_FILES.equals(notice.kind)) {
            return getString(R.string.notices_kind_files);
        }
        if (NoticeLog.KIND_PUSH.equals(notice.kind)) {
            return getString(R.string.notices_kind_push);
        }
        return getString(R.string.notices_kind_reminder);
    }

    private String when(long at) {
        String date = DateFormat.getMediumDateFormat(this).format(new Date(at));
        return date + " " + Dates.timeText(this, at);
    }

    private void open(NoticeLog.Notice notice) {
        NoticeLog.markRead(this, notice.id);
        render();
        if (NoticeLog.KIND_UPDATE.equals(notice.kind)) {
            UpdateChecker.showUpdateFlow(this);
            return;
        }
        if (NoticeLog.KIND_FILES.equals(notice.kind)) {
            // A new-file notice leads to the screen that lists the files.
            startActivity(new Intent(this, FilesActivity.class));
            return;
        }
        if (NoticeLog.KIND_PUSH.equals(notice.kind)) {
            // The message names the screen it is about; without one there is nothing to open,
            // and the entry he is reading is the whole content.
            Routes.open(this, notice.extra);
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES);
        intent.putExtra(MainActivity.EXTRA_FOCUS_DATE, notice.ref);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }
}
