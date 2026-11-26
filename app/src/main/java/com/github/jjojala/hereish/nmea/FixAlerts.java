// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

/**
 * Decides when to alert the user about the fix: a short alert when the fix type
 * degrades (e.g. RTK fixed to float), and a repeating one while the fix is lost.
 * Recovery is silent.
 */
public final class FixAlerts {
    public enum Alert { NONE, DEGRADED, LOST }

    static final long DEGRADED_MIN_INTERVAL_MS = 5_000;
    static final long LOST_REPEAT_MS = 10_000;

    private int rank = -1; // -1: nothing seen yet
    private long lastDegradedMs = Long.MIN_VALUE / 2;
    private long lastLostMs = Long.MIN_VALUE / 2;
    private boolean lost;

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
        int newRank = rank(quality);
        boolean degraded = !lost && rank >= 0 && newRank < rank;
        lost = false;
        rank = newRank;
        if (degraded && nowMs - lastDegradedMs >= DEGRADED_MIN_INTERVAL_MS) {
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
        if (!lost || nowMs - lastLostMs >= LOST_REPEAT_MS) {
            lost = true;
            lastLostMs = nowMs;
            return Alert.LOST;
        }
        return Alert.NONE;
    }
}
