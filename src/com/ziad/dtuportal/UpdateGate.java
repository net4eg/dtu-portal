package com.ziad.dtuportal;

import android.app.Activity;

/**
 * One rule for every screen: when a working update check has seen a published build whose
 * versionCode is above the one installed, the app cannot be used until it is updated.
 *
 * A check that failed proves nothing, so it never blocks: the app keeps working and the
 * normal retry brings the gate back when the network does.
 */
public final class UpdateGate {

    private UpdateGate() {
    }

    /**
     * Called from every screen's onResume, and from the splash before it opens the app.
     * Returns true when the blocking screen is now in front, so the caller can stop
     * showing anything else.
     */
    public static boolean enforce(Activity activity) {
        if (activity == null || activity instanceof ForceUpdateActivity) {
            return false;
        }
        if (UpdateChecker.forcedUpdateRequired(activity)) {
            ForceUpdateActivity.show(activity);
            return true;
        }
        // Same 20-minute rule the app already had; a check that finds a newer build
        // puts the blocking screen in front by itself.
        UpdateChecker.checkOnLaunch(activity);
        return false;
    }
}
