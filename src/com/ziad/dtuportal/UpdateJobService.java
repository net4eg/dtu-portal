package com.ziad.dtuportal;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/**
 * Background check for a new release, on the platform's own JobScheduler. Android decides
 * when it may run, batches it with other jobs and drops it when the battery is low, so the
 * app needs no battery exemption and no always-on service.
 */
public class UpdateJobService extends JobService {

    private static final int JOB_ID = 4101;
    /** One hour: a release should reach him quickly, and 24 requests a day is nothing. */
    private static final long PERIOD_MS = 60L * 60L * 1000L;

    /** Safe to call on every app start; a job that is already scheduled is left alone. */
    static void schedule(Context context) {
        try {
            JobScheduler scheduler =
                    (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) {
                return;
            }
            for (JobInfo info : scheduler.getAllPendingJobs()) {
                if (info.getId() == JOB_ID) {
                    return;
                }
            }
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, UpdateJobService.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD_MS)
                    // Persisted, so the hourly check comes back on its own after a reboot.
                    .setPersisted(true)
                    .build();
            scheduler.schedule(job);
        } catch (Throwable ignored) {
            // No scheduler on this build: the app still checks when it opens.
        }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        UpdateChecker.checkInBackground(this, new UpdateChecker.BackgroundResult() {
            @Override
            public void onUpdate(String version, String apkUrl) {
                // The check announces the update itself: notification here, dialog in front.
            }

            @Override
            public void onDone() {
                // The new-file look shares this wake-up: one more request on a worker that is
                // already running, and the job is only finished when both are done.
                NewFiles.checkNow(UpdateJobService.this);
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // Interrupted (no network, battery saver): ask for another run later.
        return true;
    }
}
