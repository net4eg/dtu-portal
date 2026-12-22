package com.ziad.dtuportal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The «جرّب تاني» action on a finished batch: queues the files that failed, once more. */
public class BulkReceiver extends BroadcastReceiver {

    static final String ACTION_RETRY = "com.ziad.dtuportal.BULK_RETRY";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION_RETRY.equals(intent.getAction())) {
            return;
        }
        BulkDownloads.retry(context);
    }
}
