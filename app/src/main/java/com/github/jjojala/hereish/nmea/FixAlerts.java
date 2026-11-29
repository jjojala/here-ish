// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

/**
 * Decides when to alert about fix degradation or target loss, and repeats an
 * alert while the fix is lost. Recovery is silent.
 */
public final class FixAlerts {
    public enum Alert { NONE, DEGRADED, LOST }

    static final long DEGRADED_MIN_INTERVAL_MS = 5_000;
    static final long LOST_REPEAT_MS = 10_000;

    private int rank = -1; // -1: nothing seen yet
    private long lastDegradedMs = Long.MIN_VALUE / 2;
    private long lastLostMs = Long.MIN_VALUE / 2;
    private boolean lost;
    private FixGoal goal;
    private boolean goalAchieved;

    /** Select a caster goal, resetting its assessment even if the goal is unchanged. */
    public void setGoal(FixGoal goal) {
        this.goal = goal;
        goalAchieved = false;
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
            return Alert.DEGRADED;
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
