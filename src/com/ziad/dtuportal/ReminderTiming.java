package com.ziad.dtuportal;

/** Local reminder timing, independent of Android services. */
final class ReminderTiming {
    private static final long MINUTE_MS = 60_000L;
    private static final long FALLBACK_MS = 10 * MINUTE_MS;
    /** An inexact alarm can land well after its minute; an at-deadline reminder stays useful. */
    private static final long LATE_MS = 60 * MINUTE_MS;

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
        // An at-time alarm may land minutes late when Android cannot run it exactly. It is still
        // the deadline he asked to be told about, so it is delivered within the hour instead of
        // being dropped. A lead reminder has nothing left to say once the deadline has passed.
        return eventAt > 0L && (leadMinutes == 0
                ? now - eventAt < LATE_MS : now < eventAt);
    }
}
