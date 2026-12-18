package com.ziad.dtuportal;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;

/**
 * The screen a build sees when it is older than the published one. It is a plain, localized
 * screen in the app's own style with a single action: run the app's own update flow. There is no
 * dismiss, no "later" and no back: the only ways out are installing the update, or the update
 * check failing, which means the app must keep working.
 *
 * <p>The download is drawn in the screen itself, under the version card, and it survives the trip
 * to Android's install-permission screen: the file stays on disk and the way back goes straight
 * to the installer instead of fetching it again.
 */
public class ForceUpdateActivity extends Activity {

    private TextView versions;
    private TextView summary;
    private View summaryCard;
    private Button action;
    private View progressCard;
    private ProgressBar progressBar;
    private TextView progressPercent;
    private boolean downloading;

    /** The download reports here, so the progress sits in the screen instead of over it. */
    private final UpdateChecker.DownloadProgress progress = new UpdateChecker.DownloadProgress() {
        @Override
        void begin() {
            showProgress(0);
        }

        @Override
        void update(int percent, long done, long total) {
            if (percent < 0) {
                // No length from the server: keep the card's bar moving rather than a dead 0.
                showProgress(0);
                return;
            }
            showProgress(percent);
        }

        @Override
        void done(File apk) {
            downloading = false;
            hideProgress();
        }

        @Override
        void failed() {
            downloading = false;
            hideProgress();
        }
    };

    /** Puts the blocking screen in front of whatever the app was doing. */
    static void show(Activity from) {
        if (from == null || from instanceof ForceUpdateActivity) {
            return;
        }
        try {
            Intent intent = new Intent(from, ForceUpdateActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            from.startActivity(intent);
        } catch (Throwable ignored) {
            // Never crash the app over the gate; the next resume tries again.
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleManager.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_force_update);
            Motion.apply(this);
            versions = (TextView) findViewById(R.id.force_versions);
            summary = (TextView) findViewById(R.id.force_summary);
            summaryCard = findViewById(R.id.force_summary_card);
            action = (Button) findViewById(R.id.force_action);
            progressCard = findViewById(R.id.force_progress_card);
            progressBar = (ProgressBar) findViewById(R.id.force_progress);
            progressPercent = (TextView) findViewById(R.id.force_progress_percent);
            action.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startUpdate();
                }
            });
            paint();
        } catch (Throwable t) {
            // A screen that cannot draw must not hold the app hostage.
            finish();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        paint();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!UpdateChecker.forcedUpdateRequired(this)) {
            // Already updated, or the check cannot be completed right now: let the app work.
            finish();
            return;
        }
        paint();
        // Confirm against the published release again, so a newer build is picked up and a
        // dead network releases the block instead of trapping anyone.
        UpdateChecker.checkNow(this, new UpdateChecker.Listener() {
            @Override
            public void onResult(int status, String latestVersion, String downloadUrl) {
                if (UpdateChecker.forcedUpdateRequired(ForceUpdateActivity.this)) {
                    paint();
                } else {
                    finish();
                }
            }
        });
        if (!downloading) {
            // The package the installer was handed is no longer needed once he is back; then
            // any update waiting on the install permission carries on from the file it already
            // has, instead of starting the download over.
            UpdateChecker.settleDownloads(this);
            UpdateChecker.resumeWaiting(this, progress);
        }
    }

    private void paint() {
        if (versions == null) {
            return;
        }
        String installed = UpdateChecker.displayVersion(this);
        String[] display = UpdateChecker.forcedDisplay(this);
        String latest = display[0];
        int dash = latest.indexOf('-');
        if (dash > 0) {
            latest = latest.substring(0, dash);
        }
        if (latest.length() > 0) {
            latest = "v" + latest;
        }
        versions.setText(getString(R.string.force_versions, installed, latest));
        TextView body = (TextView) findViewById(R.id.force_body);
        if (body != null) {
            body.setText(R.string.force_deadline_body);
        }
        String notes = display[1];
        if (summaryCard != null) {
            summaryCard.setVisibility(notes.isEmpty() ? View.GONE : View.VISIBLE);
        }
        summary.setVisibility(notes.isEmpty() ? View.GONE : View.VISIBLE);
        summary.setText(notes.isEmpty() ? "" : getString(R.string.force_whats_new,
                android.text.BidiFormatter.getInstance().unicodeWrap(notes)));
    }

    private void startUpdate() {
        if (action == null || downloading) {
            return;
        }
        String version = UpdateChecker.forcedVersion(this);
        String url = UpdateChecker.forcedUrl(this);
        if (version.length() == 0 || url.length() == 0) {
            action.setEnabled(false);
            action.setText(R.string.force_checking);
            UpdateChecker.checkNow(this, new UpdateChecker.Listener() {
                @Override
                public void onResult(int status, String latestVersion, String downloadUrl) {
                    if (action == null) {
                        return;
                    }
                    action.setEnabled(true);
                    action.setText(R.string.force_action);
                    if (UpdateChecker.forcedUpdateRequired(ForceUpdateActivity.this)) {
                        paint();
                    } else {
                        finish();
                    }
                }
            });
            return;
        }
        File ready = UpdateChecker.downloaded(this, version);
        if (ready != null) {
            // An earlier attempt already fetched it: straight to the installer.
            UpdateChecker.install(this, ready, url);
            return;
        }
        if (!UpdateChecker.installAllowed(this)) {
            // Ask first, so the download does not run before Android will let it install.
            UpdateChecker.askInstallPermission(this, version, url);
            return;
        }
        UpdateChecker.downloadAndInstall(this, version, url, progress);
    }

    /** The progress card is part of the screen, so nothing is covered while it runs. */
    private void showProgress(int percent) {
        downloading = true;
        if (progressCard != null) {
            progressCard.setVisibility(View.VISIBLE);
        }
        if (progressBar != null) {
            progressBar.setIndeterminate(false);
            progressBar.setProgress(percent);
        }
        if (progressPercent != null) {
            progressPercent.setText(getString(R.string.force_percent, percent));
        }
        if (action != null) {
            action.setEnabled(false);
            action.setAlpha(0.75f);
            action.setText(R.string.force_action_wait);
        }
    }

    private void hideProgress() {
        if (progressCard != null) {
            progressCard.setVisibility(View.GONE);
        }
        if (action != null) {
            action.setEnabled(true);
            action.setAlpha(1f);
            action.setText(R.string.force_action);
        }
    }

    /** There is nothing behind this screen to go back to. */
    @Override
    public void onBackPressed() {
    }
}
