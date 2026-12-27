package com.ziad.dtuportal;

/**
 * The 24 hours a mandatory release is allowed before the app locks.
 *
 * <p>The clock belongs to the first mandatory release this phone was behind on, not to the newest
 * one: a second release while he is still counting must not buy him another day. It starts once,
 * keeps counting through later releases, and only starts again after he has installed a build that
 * satisfies it.
 *
 * <p>Kept as plain arithmetic with no Android in it, so the rules can be run and checked on their
 * own instead of only being reasoned about.
 */
final class MandatoryGrace {

    /** How long a phone keeps working after it first sees a mandatory release. */
    static final long WINDOW_MS = 24L * 60L * 60L * 1000L;

    /** What the phone should remember after a check. */
    static final class State {
        /** The build the running countdown belongs to, or 0 when no countdown is running. */
        final int build;
        /** When that countdown started, or 0. The deadline is this plus the window. */
        final long firstSeenMs;
        /** True only on the check that started the countdown. */
        final boolean startsNow;
        /** True while the update must be treated as mandatory, running countdown or not. */
        final boolean forced;

        State(int build, long firstSeenMs, boolean startsNow, boolean forced) {
            this.build = build;
            this.firstSeenMs = firstSeenMs;
            this.startsNow = startsNow;
            this.forced = forced;
        }
    }

    private MandatoryGrace() {
    }

    /**
     * The new state of the countdown.
     *
     * @param installedBuild what this phone is running
     * @param remoteBuild    the build the check just found
     * @param remoteMandatory whether that release asks to be installed
     * @param pendingBuild   the build the stored countdown belongs to, or 0
     * @param pendingFirstSeen when the stored countdown started, or 0
     * @param now            the current time
     */
    static State after(int installedBuild, int remoteBuild, boolean remoteMandatory,
                       int pendingBuild, long pendingFirstSeen, long now) {
        int build = pendingBuild;
        long firstSeen = pendingFirstSeen;
        // He installed a build that satisfies the countdown, or the stored one belongs to a build
        // older than the one he runs: either way it is over.
        if (build > 0 && (installedBuild >= build || build < installedBuild)) {
            build = 0;
            firstSeen = 0L;
        }
        if (firstSeen <= 0L) {
            build = 0;
        }
        boolean ahead = remoteBuild > installedBuild;
        boolean startsNow = false;
        if (build == 0 && remoteMandatory && ahead) {
            // The first mandatory release he is behind on starts the clock, and only this one.
            build = remoteBuild;
            firstSeen = now;
            startsNow = true;
        }
        // A running countdown keeps the update mandatory even if a later release is not marked so:
        // he is still behind the release that asked for it.
        boolean forced = build > 0 || (remoteMandatory && ahead);
        return new State(build, firstSeen, startsNow, forced);
    }

    /** True while the window has not run out yet. */
    static boolean active(long firstSeenMs, long now) {
        return firstSeenMs > 0L && now < firstSeenMs + WINDOW_MS;
    }

    /** When the app locks, or 0 when no countdown is running. */
    static long deadline(long firstSeenMs) {
        return firstSeenMs > 0L ? firstSeenMs + WINDOW_MS : 0L;
    }

    /** How much of the window is left, never negative. */
    static long remaining(long firstSeenMs, long now) {
        if (firstSeenMs <= 0L) {
            return 0L;
        }
        long left = firstSeenMs + WINDOW_MS - now;
        return left > 0L ? left : 0L;
    }
}
