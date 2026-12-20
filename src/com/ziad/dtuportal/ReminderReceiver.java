package com.ziad.dtuportal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.format.DateFormat;

import java.util.Date;

/** Fires the local reminder notification for one saved date. */
public class ReminderReceiver extends BroadcastReceiver {

    private static final String CHANNEL_ID = "reminders";
    private static final int NOTIFICATION_ID = 4200;

    @Override
    public void onReceive(Context context, Intent intent) {
        // The app's own language, not the phone's, so the reminder matches the screen.
        context = LocaleManager.wrap(context);
        try {
            // Off means off: a reminder that was already scheduled must not fire either.
            if (!Dates.enabled(context)) {
                return;
            }
            String title = intent.getStringExtra("title");
            long at = intent.getLongExtra("at", 0L);
            long id = intent.getLongExtra("id", 0L);
            int lead = intent.getIntExtra("lead", 0);
            if (!Dates.markFired(context, id, at, lead)) {
                return;
            }
            if (title == null || title.length() == 0) {
                title = context.getString(R.string.dates_title);
            }
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) {
                return;
            }
            String when = at > 0
                    ? DateFormat.getMediumDateFormat(context).format(new Date(at))
                      + " " + Dates.timeText(context, at)
                    : "";
            // Kept in the app's own list first: he can read it again even if the
            // notification is never shown or gets swiped away.
            NoticeLog.add(context, NoticeLog.KIND_REMINDER, title,
                    when.length() > 0 ? context.getString(R.string.reminder_body, when) : "",
                    intent.getLongExtra("id", 0L), "");
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        context.getString(R.string.reminder_channel),
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription(context.getString(R.string.reminder_channel_desc));
                manager.createNotificationChannel(channel);
            }
            Intent open = new Intent(context, MainActivity.class);
            open.putExtra(MainActivity.EXTRA_TAB, Nav.TAB_DATES);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            builder.setSmallIcon(R.drawable.ic_notif_update)
                    .setContentTitle(title)
                    .setContentText(when.length() > 0
                            ? context.getString(R.string.reminder_body, when) : "")
                    .setStyle(new Notification.BigTextStyle().bigText(when))
                    .setContentIntent(pending)
                    .setAutoCancel(true);
            // One notification per reminder: the id is spread over twenty bits of its own
            // moment instead of the last eight, which only had room for 256 reminders.
            manager.notify(NOTIFICATION_ID
                            + (int) ((intent.getLongExtra("id", 0L) >> 10) & 0xFFFFF),
                    builder.build());
        } catch (Throwable ignored) {
            // A reminder that cannot be shown must never crash anything.
        }
    }
}
