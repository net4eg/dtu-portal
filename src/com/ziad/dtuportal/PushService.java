package com.ziad.dtuportal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * The way a message from the app's own Firebase project reaches this phone.
 *
 * <p>One channel, one topic. The channel is created the first time the app opens, and the phone
 * joins the "all-users" topic at that same moment, so one message from the project reaches every
 * install. A message that arrives while the app is open is drawn here; with the app in the
 * background Android draws it itself, in the same channel, because the manifest names it.
 */
public class PushService extends FirebaseMessagingService {

    /** The channel the manifest also names, so both paths land in the same place. */
    static final String CHANNEL_ID = "dtu_updates";
    static final String TOPIC = "all-users";

    /** Called on every app start: the channel exists and this install is on the topic. */
    static void start(Context context) {
        if (context == null) {
            return;
        }
        try {
            createChannel(context);
        } catch (Throwable ignored) {
            // A channel that cannot be made must not stop the app from opening.
        }
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance()
                    .subscribeToTopic(TOPIC);
        } catch (Throwable ignored) {
            // No Firebase configured, or no network: the rest of the app works anyway.
        }
    }

    static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.push_channel), NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.push_channel_desc));
        manager.createNotificationChannel(channel);
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        try {
            Context context = LocaleManager.wrap(this);
            String title = "";
            String body = "";
            if (message.getNotification() != null) {
                title = message.getNotification().getTitle();
                body = message.getNotification().getBody();
            }
            Map<String, String> data = message.getData();
            if (title == null || title.length() == 0) {
                title = data.get("title");
            }
            if (body == null || body.length() == 0) {
                body = data.get("body");
            }
            if (title == null || title.length() == 0) {
                title = context.getString(R.string.app_name);
            }
            show(context, title, body == null ? "" : body);
        } catch (Throwable ignored) {
            // A message that cannot be drawn must never take the app down with it.
        }
    }

    private void show(Context context, String title, String body) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        createChannel(context);
        // The splash screen, not the main one: the app lock still asks for the fingerprint.
        Intent open = new Intent(context, SplashActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        builder.setSmallIcon(R.drawable.ic_notif_update)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setPriority(Notification.PRIORITY_HIGH)
                .setContentIntent(pending)
                .setAutoCancel(true);
        manager.notify((int) (System.currentTimeMillis() % 100000), builder.build());
    }
}
