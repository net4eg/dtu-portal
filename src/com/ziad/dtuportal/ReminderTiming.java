package com.ziad.dtuportal;

/** Local reminder timing, independent of Android services. */
final class ReminderTiming {
    private static final long MINUTE_MS = 60_000L;
    private static final long FALLBACK_MS = 10 * MINUTE_MS;

    private ReminderTiming() {}

    static long trigger(long eventAt, int leadMinutes, long now) {
        if (eventAt <= now) {
            return 0L;
        }
        long preferred = eventAt - Math.max(0, leadMinutes) * MINUTE_MS;
        if (preferred > now) {
            return preferred;
        }
        // The chosen lead was missed. Use a ten-minute lead or the earliest possible wake.
        return Math.max(now + 1, eventAt - FALLBACK_MS);
    }

    static boolean shouldDeliver(long eventAt, int leadMinutes, long now) {
        // An at-time alarm may land just after the minute rolls over. Do not post stale alerts.
        return eventAt > 0L && (leadMinutes == 0
                ? now - eventAt < MINUTE_MS : now < eventAt);
    }
}
