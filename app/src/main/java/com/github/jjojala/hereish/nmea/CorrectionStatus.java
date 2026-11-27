// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

/** Presentation state for the active correction stream and its expected fix. */
public final class CorrectionStatus {
    public enum State { OFF, CONNECTING, AWAITING_DATA, INTERRUPTED, FAILED, WAITING_FIX, READY, STALE }

    private CorrectionStatus() { }

    public static boolean dataFresh(long lastDataMs, long nowMs, long timeoutMs) {
        return lastDataMs >= 0 && nowMs - lastDataMs <= timeoutMs;
    }

    public static boolean dataInterrupted(long connectedMs, long lastDataMs,
                                          long nowMs, long timeoutMs) {
        return connectedMs >= 0 && !dataFresh(lastDataMs, nowMs, timeoutMs)
                && nowMs - connectedMs > timeoutMs;
    }

    public static State classify(boolean enabled, boolean connecting, boolean connected,
                                 boolean failed, boolean receivedData, boolean stale,
                                 boolean hasFix, int quality, FixGoal goal) {
        if (!enabled) return State.OFF;
        if (failed) return State.FAILED;
        if (connecting) return State.CONNECTING;
        if (!connected) return State.INTERRUPTED;
        if (!receivedData) return State.AWAITING_DATA;
        if (stale && hasFix) return State.STALE;
        if (!hasFix || stale || !goal.meets(quality)) return State.WAITING_FIX;
        return State.READY;
    }
}
