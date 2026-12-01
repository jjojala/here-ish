// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

/** Decision helper for switching between primary and fallback NTRIP casters. */
public final class NtripFailoverPolicy {
    public enum Source { PRIMARY, FALLBACK }
    public enum Action { NONE, USE_NEXT_MOUNTPOINT, RESTART_MOUNTPOINTS, USE_FALLBACK, USE_PRIMARY }

    private static final long MIN_RETRY_MS = 120_000;
    private static final long MAX_RETRY_MS = 900_000;
    private static final int TRANSIENT_FAILURE_LIMIT = 3;

    private final boolean fallbackAvailable;
    private final long poorTimeoutMs;
    private final long stableMs;
    private final int primaryMinQuality;
    private final int fallbackMinQuality;
    private Source source = Source.PRIMARY;
    private long poorSinceMs = -1;
    private long goodSinceMs = -1;
    // Earliest time the primary caster may be contacted again after leaving it.
    private long primaryRetryAtMs;
    private long retryDelayMs = MIN_RETRY_MS;
    private int failures;
    private boolean streamAvailable;
    private long streamSinceMs = -1;
    private boolean sourceFailed;

    /** Minimum qualities are the configured fix goals of the primary and fallback sources. */
    public NtripFailoverPolicy(boolean fallbackAvailable, long poorTimeoutMs, long stableMs,
                               int primaryMinQuality, int fallbackMinQuality) {
        this.fallbackAvailable = fallbackAvailable;
        this.poorTimeoutMs = poorTimeoutMs;
        this.stableMs = stableMs;
        this.primaryMinQuality = primaryMinQuality;
        this.fallbackMinQuality = fallbackMinQuality;
    }

    public Source source() {
        return source;
    }

    /**
     * Observe a GGA quality; 0 means no fix or a stale/missing fix. Stay on the current source
     * while it meets its goal; leave it when it is poor or failed. Returning to the primary is
     * rate-limited by an exponential delay so that the caster is never hammered.
     */
    public Action observeFix(int quality, long nowMs) {
        return observeFix(quality, nowMs, false);
    }

    public Action observeFix(int quality, long nowMs, boolean hasNextMountpoint) {
        return observeFix(quality, nowMs, hasNextMountpoint, false);
    }

    public Action observeFix(int quality, long nowMs, boolean hasNextMountpoint,
                             boolean hasMultipleMountpoints) {
        int minimum = source == Source.PRIMARY ? primaryMinQuality : fallbackMinQuality;
        boolean good = qualityRank(quality) >= minimum && streamAvailable;
        if (good) {
            poorSinceMs = -1;
            if (goodSinceMs < 0) goodSinceMs = nowMs;
        } else {
            goodSinceMs = -1;
            if (poorSinceMs < 0) poorSinceMs = nowMs;
        }
        boolean goodStable = goodSinceMs >= 0 && nowMs - goodSinceMs >= stableMs;
        boolean poorTimedOut = poorSinceMs >= 0 && nowMs - poorSinceMs >= poorTimeoutMs;

        if (poorTimedOut && hasNextMountpoint) {
            candidateChanged(nowMs);
            return Action.USE_NEXT_MOUNTPOINT;
        }
        if (source == Source.PRIMARY) {
            if (goodStable) retryDelayMs = MIN_RETRY_MS;
            if (fallbackAvailable && poorTimedOut) return switchToFallback(nowMs);
            if (poorTimedOut && hasMultipleMountpoints) {
                candidateChanged(nowMs);
                return Action.RESTART_MOUNTPOINTS;
            }
            return Action.NONE;
        }
        if (nowMs >= primaryRetryAtMs && (sourceFailed || goodStable || poorTimedOut)) {
            return switchToPrimary(nowMs);
        }
        if (poorTimedOut && hasMultipleMountpoints) {
            candidateChanged(nowMs);
            return Action.RESTART_MOUNTPOINTS;
        }
        return Action.NONE;
    }

    /** Called after receiving actual stream bytes, not just HTTP headers. */
    public void streamReceived(long nowMs) {
        if (!streamAvailable) streamSinceMs = nowMs;
        streamAvailable = true;
        if (nowMs - streamSinceMs >= 60_000) failures = 0;
        sourceFailed = false;
    }

    public Action connectionFailed(boolean fatal, long nowMs) {
        return connectionFailed(fatal, nowMs, false);
    }

    public Action connectionFailed(boolean fatal, long nowMs, boolean hasNextMountpoint) {
        streamUnavailable();
        boolean exhausted = fatal || ++failures >= TRANSIENT_FAILURE_LIMIT;
        if (exhausted && hasNextMountpoint) {
            candidateChanged(nowMs);
            return Action.USE_NEXT_MOUNTPOINT;
        }
        if (source == Source.FALLBACK) {
            if (exhausted) sourceFailed = true;
            return Action.NONE;
        }
        return fallbackAvailable && exhausted ? switchToFallback(nowMs) : Action.NONE;
    }

    /** Move to another candidate first; fail over when the primary candidates are exhausted. */
    public Action mountpointUnavailable(boolean hasNext, boolean fatal, long nowMs) {
        if (hasNext) {
            candidateChanged(nowMs);
            return Action.NONE;
        }
        return connectionFailed(fatal || source == Source.PRIMARY, nowMs);
    }

    /** Clear stream health when moving to another candidate without counting a caster failure. */
    public void streamUnavailable() {
        streamAvailable = false;
        streamSinceMs = -1;
        goodSinceMs = -1;
    }

    public void candidateChanged(long nowMs) {
        restartCandidates(nowMs);
        failures = 0;
    }

    public void restartCandidates(long nowMs) {
        streamUnavailable();
        poorSinceMs = nowMs;
    }

    private Action switchToFallback(long nowMs) {
        enter(Source.FALLBACK, nowMs);
        primaryRetryAtMs = nowMs + retryDelayMs;
        retryDelayMs = Math.min(retryDelayMs * 2, MAX_RETRY_MS);
        return Action.USE_FALLBACK;
    }

    private Action switchToPrimary(long nowMs) {
        enter(Source.PRIMARY, nowMs);
        return Action.USE_PRIMARY;
    }

    private void enter(Source next, long nowMs) {
        source = next;
        streamAvailable = false;
        sourceFailed = false;
        failures = 0;
        poorSinceMs = next == Source.PRIMARY ? nowMs : -1;
        goodSinceMs = -1;
    }

    public static int qualityRank(int quality) {
        switch (quality) {
            case 4: return 4;
            case 5: return 3;
            case 2: return 2;
            case 1: return 1;
            default: return 0;
        }
    }
}
