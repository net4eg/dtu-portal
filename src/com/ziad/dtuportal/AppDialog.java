package com.ziad.dtuportal;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * The app's own dialog: the same rounded card, colours and type as every other surface, instead
 * of the platform's grey box. One or two actions, laid out in the reading direction, with the
 * positive one carrying the brand fill.
 */
final class AppDialog {

    /** What a button does once the dialog is gone. */
    interface Action {
        void run();
    }

    private AppDialog() {
    }

    static Dialog show(Activity activity, CharSequence title, CharSequence body,
                       CharSequence positive, final Action onPositive,
                       CharSequence negative, final Action onNegative) {
        if (activity == null || activity.isFinishing()) {
            return null;
        }
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View root = LayoutInflater.from(activity).inflate(R.layout.view_app_dialog, null, false);
        TextView titleView = (TextView) root.findViewById(R.id.dialog_title);
        TextView bodyView = (TextView) root.findViewById(R.id.dialog_body);
        TextView positiveView = (TextView) root.findViewById(R.id.dialog_positive);
        TextView negativeView = (TextView) root.findViewById(R.id.dialog_negative);

        titleView.setText(title);
        if (body == null || body.length() == 0) {
            bodyView.setVisibility(View.GONE);
        } else {
            bodyView.setText(body);
        }

        if (positive == null || positive.length() == 0) {
            positiveView.setVisibility(View.GONE);
        } else {
            positiveView.setText(positive);
            positiveView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    if (onPositive != null) {
                        onPositive.run();
                    }
                }
            });
        }

        if (negative == null || negative.length() == 0) {
            negativeView.setVisibility(View.GONE);
        } else {
            negativeView.setText(negative);
            negativeView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    if (onNegative != null) {
                        onNegative.run();
                    }
                }
            });
            // Dismissing it by tapping outside counts as the same answer, so nothing is skipped.
            dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
                @Override
                public void onCancel(DialogInterface d) {
                    if (onNegative != null) {
                        onNegative.run();
                    }
                }
            });
        }

        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.55f;
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            float density = activity.getResources().getDisplayMetrics().density;
            int width = activity.getResources().getDisplayMetrics().widthPixels
                    - Math.round(48f * density);
            window.setLayout(Math.max(width, 0), WindowManager.LayoutParams.WRAP_CONTENT);
        }
        Glass.glassDialog(dialog);
        dialog.show();
        return dialog;
    }
}
