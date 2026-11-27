// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.util.function.LongSupplier;

/** Tracks when something last happened and whether that is too long ago. */
public final class Freshness {
    private final LongSupplier clockMs;
    private final long timeoutMs;
    private volatile long lastMs;
    private volatile boolean seen;

    /** @param clockMs monotonic milliseconds, e.g. SystemClock::elapsedRealtime */
    public Freshness(LongSupplier clockMs, long timeoutMs) {
        this.clockMs = clockMs;
        this.timeoutMs = timeoutMs;
    }

    public void touch() {
        touchAt(clockMs.getAsLong());
    }

    /** Records an event at its actual monotonic receipt time. */
    public void touchAt(long timeMs) {
        lastMs = timeMs;
        seen = true;
    }

    public void reset() {
        seen = false;
    }

    /** Milliseconds since the last touch, or -1 if there has been none. */
    public long ageMs() {
        return seen ? clockMs.getAsLong() - lastMs : -1;
    }

    /** True if never touched, or the last touch is older than the timeout. */
    public boolean isStale() {
        return isStale(ageMs());
    }

    /** Tests a previously sampled age against the same freshness timeout. */
    public boolean isStale(long ageMs) {
        return ageMs < 0 || ageMs > timeoutMs;
    }
}
