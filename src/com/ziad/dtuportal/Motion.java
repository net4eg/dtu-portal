package com.ziad.dtuportal;

import android.app.Activity;
import android.os.Build;
import android.view.Display;
import android.view.WindowManager;

/**
 * How the app asks the phone for the smoothest motion it can give it.
 *
 * <p>A screen only runs at a high refresh rate when the window asks for one, so every screen names
 * the fastest mode the display offers. It is a hint: a 60 Hz panel ignores it, and a phone that
 * caps the rate for an app keeps its own answer. Nothing here changes what the app draws, only how
 * often the display is allowed to draw it.
 */
final class Motion {

    private Motion() {
    }

    static void apply(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 23) {
            return;
        }
        try {
            WindowManager manager = activity.getWindowManager();
            if (manager == null) {
                return;
            }
            Display display = manager.getDefaultDisplay();
            if (display == null) {
                return;
            }
            float best = 0f;
            Display.Mode[] modes = display.getSupportedModes();
            if (modes != null) {
                for (int i = 0; i < modes.length; i++) {
                    if (modes[i] != null && modes[i].getRefreshRate() > best) {
                        best = modes[i].getRefreshRate();
                    }
                }
            }
            if (best <= 0f) {
                best = display.getRefreshRate();
            }
            if (best <= 0f) {
                return;
            }
            WindowManager.LayoutParams params = activity.getWindow().getAttributes();
            params.preferredRefreshRate = best;
            activity.getWindow().setAttributes(params);
        } catch (Throwable ignored) {
            // An older or unusual phone simply keeps the rate it already runs at.
        }
    }
}
