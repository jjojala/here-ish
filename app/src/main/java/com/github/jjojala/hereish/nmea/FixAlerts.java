// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

/**
 * Decides when to alert about fix degradation, loss of the fix or loss of the
 * corrections. Loss alerts repeat while the condition lasts. Recovery is silent.
 * Dropping below the primary or fallback goal has its own alert type.
 */
public final class FixAlerts {
    public enum Alert { NONE, DEGRADED, BELOW_PRIMARY, BELOW_FALLBACK, CORRECTIONS_LOST, LOST }

    static final long DEGRADED_MIN_INTERVAL_MS = 5_000;
    static final long LOST_REPEAT_MS = 10_000;
    static final long CORRECTIONS_LOST_REPEAT_MS = 30_000;

    private int rank = -1; // -1: nothing seen yet
    private long lastDegradedMs = Long.MIN_VALUE / 2;
    private long lastLostMs = Long.MIN_VALUE / 2;
    private boolean lost;
    private FixGoal goal;
    private boolean goalAchieved;
    private boolean fallbackGoal;
    private boolean correctionsSeen;
    private boolean correctionsLost;
    private long lastCorrectionsLostMs = Long.MIN_VALUE / 2;

    /** Select a caster goal, resetting its assessment even if the goal is unchanged. */
    public void setGoal(FixGoal goal, boolean fallback) {
        this.goal = goal;
        fallbackGoal = fallback;
        goalAchieved = false;
    }

    /**
     * Report the state of the correction stream; call periodically. Alerts only after
     * corrections have flowed, at once on loss and then every 30 s until they return.
     */
    public Alert onCorrections(boolean flowing, boolean lost, long nowMs) {
        if (flowing) {
            correctionsSeen = true;
            correctionsLost = false;
            return Alert.NONE;
        }
        if (!lost || !correctionsSeen) {
            return Alert.NONE;
        }
        if (!correctionsLost || nowMs - lastCorrectionsLostMs >= CORRECTIONS_LOST_REPEAT_MS) {
            correctionsLost = true;
            lastCorrectionsLostMs = nowMs;
            return Alert.CORRECTIONS_LOST;
        }
        return Alert.NONE;
    }

    /** Quality rank of a GGA fix quality: RTK fixed > RTK float > DGNSS > GNSS > others. */
    static int rank(int quality) {
        switch (quality) {
            case 4: return 4;
            case 5: return 3;
            case 2: return 2;
            case 1: return 1;
            default: return 0;
        }
    }

    /** Call for every valid fix. */
    public Alert onFix(int quality, long nowMs) {
        return onFix(quality, nowMs, true);
    }

    /** Only GGA fixes provide a fresh quality observation for a configured goal. */
    public Alert onFix(int quality, long nowMs, boolean gga) {
        int newRank = rank(quality);
        boolean degraded;
        if (goal == null) {
            degraded = !lost && rank >= 0 && newRank < rank;
        } else if (gga) {
            boolean meets = goal.meets(quality);
            degraded = !lost && goalAchieved && !meets;
            goalAchieved = meets;
        } else {
            degraded = false;
        }
        lost = false;
        rank = newRank;
        if (degraded && (goal != null || nowMs - lastDegradedMs >= DEGRADED_MIN_INTERVAL_MS)) {
            lastDegradedMs = nowMs;
            if (goal == null) return Alert.DEGRADED;
            return fallbackGoal ? Alert.BELOW_FALLBACK : Alert.BELOW_PRIMARY;
        }
        return Alert.NONE;
    }

    /** Call periodically while the fix is stale; alerts at once and then every few seconds. */
    public Alert onStale(long nowMs) {
        if (rank < 0) {
            return Alert.NONE; // never had a fix, nothing was lost
        }
        goalAchieved = false;
        if (!lost || nowMs - lastLostMs >= LOST_REPEAT_MS) {
            lost = true;
            lastLostMs = nowMs;
            return Alert.LOST;
        }
        return Alert.NONE;
    }
}
