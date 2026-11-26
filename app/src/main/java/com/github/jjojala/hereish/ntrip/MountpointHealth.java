// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

/** Observed health of one caster/mountpoint pair. */
public final class MountpointHealth {
    private int successfulSessions;
    private int failures;
    private long cooldownUntilMs;
    private long lastSuccessMs;

    public MountpointHealth() {
    }

    public MountpointHealth(int successfulSessions, int failures,
                            long cooldownUntilMs, long lastSuccessMs) {
        this.successfulSessions = successfulSessions;
        this.failures = failures;
        this.cooldownUntilMs = cooldownUntilMs;
        this.lastSuccessMs = lastSuccessMs;
    }

    public int successfulSessions() {
        return successfulSessions;
    }

    public int failures() {
        return failures;
    }

    public long cooldownUntilMs() {
        return cooldownUntilMs;
    }

    public long lastSuccessMs() {
        return lastSuccessMs;
    }

    public boolean isCooledDown(long nowMs) {
        return cooldownUntilMs > nowMs;
    }

    public void recordSuccess(long nowMs) {
        successfulSessions++;
        failures = Math.max(0, failures - 1);
        cooldownUntilMs = 0;
        lastSuccessMs = nowMs;
    }

    public void recordFailure(long nowMs, long cooldownMs) {
        failures++;
        cooldownUntilMs = nowMs + cooldownMs * (1L << Math.min(failures - 1, 3));
    }

    /** Lower is better. Health changes a mountpoint ranking without hiding it. */
    public double rankingPenalty(long nowMs) {
        if (isCooledDown(nowMs)) {
            return 1000 + Math.min(failures, 10) * 100;
        }
        if (successfulSessions > failures) {
            return -Math.min(successfulSessions - failures, 10) * 2.0;
        }
        return Math.min(failures - successfulSessions, 10) * 5.0;
    }

    public static String key(int casterIndex, String mountpointName) {
        return casterIndex + "|" + mountpointName;
    }
}
