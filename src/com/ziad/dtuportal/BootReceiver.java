package com.ziad.dtuportal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarms do not survive a reboot, so the saved reminders are put back. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (android.os.Build.VERSION.SDK_INT >= 31
                && android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
                        .equals(intent.getAction())) {
            if (Dates.exactAllowed(context)) {
                Dates.scheduleAll(context);
            }
            return;
        }
        try {
            Dates.scheduleAll(context);
        } catch (Throwable ignored) {
        }
        // The hourly update check is scheduled again here too: the job is persisted, and this
        // covers the case where the system dropped it (force-stop, an app update, a wipe).
        try {
            UpdateJobService.schedule(context);
        } catch (Throwable ignored) {
        }
    }
}
