// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

/** Decision helper for switching between primary and fallback NTRIP casters. */
public final class NtripFailoverPolicy {
    public enum Source { PRIMARY, FALLBACK }
    public enum Action { NONE, USE_FALLBACK, USE_PRIMARY }

    private static final long MIN_RETRY_MS = 120_000;
    private static final long MAX_RETRY_MS = 900_000;
    private static final int TRANSIENT_FAILURE_LIMIT = 3;

    private final boolean fallbackAvailable;
    private final long poorTimeoutMs;
    private final long recoveryStableMs;
    private final int minimumQuality;
    private Source source = Source.PRIMARY;
    private long poorSinceMs = -1;
    private long recoverySinceMs = -1;
    private long retryAtMs;
    private long retryDelayMs = MIN_RETRY_MS;
    private int transientFailures;
    private int fallbackFailures;
    private boolean streamAvailable;
    private long streamSinceMs = -1;
    private boolean fallbackFailed;
    private boolean primaryTrial;

    public NtripFailoverPolicy(boolean fallbackAvailable, long poorTimeoutMs,
                               long recoveryStableMs, int minimumQuality) {
        this.fallbackAvailable = fallbackAvailable;
        this.poorTimeoutMs = poorTimeoutMs;
        this.recoveryStableMs = recoveryStableMs;
        this.minimumQuality = minimumQuality;
    }

    public Source source() {
        return source;
    }

    /** Observe a GGA quality; 0 means no fix or a stale/missing fix. */
    public Action observeFix(int quality, long nowMs) {
        boolean acceptable = qualityRank(quality) >= minimumQuality && streamAvailable;
        if (source == Source.FALLBACK) {
            if (acceptable) {
                if (recoverySinceMs < 0) recoverySinceMs = nowMs;
            } else {
                recoverySinceMs = -1;
            }
            if (nowMs >= retryAtMs && (fallbackFailed
                    || (recoverySinceMs >= 0
                    && nowMs - recoverySinceMs >= recoveryStableMs))) {
                source = Source.PRIMARY;
                primaryTrial = true;
                streamAvailable = false;
                poorSinceMs = nowMs;
                recoverySinceMs = -1;
                transientFailures = 0;
                return Action.USE_PRIMARY;
            }
            return Action.NONE;
        }

        if (acceptable) {
            poorSinceMs = -1;
            if (primaryTrial) {
                if (recoverySinceMs < 0) recoverySinceMs = nowMs;
                if (nowMs - recoverySinceMs >= recoveryStableMs) {
                    primaryTrial = false;
                    retryDelayMs = MIN_RETRY_MS;
                }
            }
        } else {
            recoverySinceMs = -1;
            if (poorSinceMs < 0) poorSinceMs = nowMs;
            if (fallbackAvailable && nowMs - poorSinceMs >= poorTimeoutMs) {
                return switchToFallback(nowMs);
            }
        }
        return Action.NONE;
    }

    /** Called after receiving actual stream bytes, not just HTTP headers. */
    public void streamReceived(long nowMs) {
        if (!streamAvailable) streamSinceMs = nowMs;
        streamAvailable = true;
        if (nowMs - streamSinceMs >= 60_000) transientFailures = 0;
        if (nowMs - streamSinceMs >= 60_000) fallbackFailures = 0;
        fallbackFailed = false;
    }

    public Action connectionFailed(boolean fatal, long nowMs) {
        streamUnavailable();
        if (source == Source.FALLBACK) {
            if (fatal || ++fallbackFailures >= TRANSIENT_FAILURE_LIMIT) fallbackFailed = true;
            return Action.NONE;
        }
        if (fallbackAvailable && (fatal || ++transientFailures >= TRANSIENT_FAILURE_LIMIT)) {
            return switchToFallback(nowMs);
        }
        return Action.NONE;
    }

    /** Move to another candidate first; fail over when the primary candidates are exhausted. */
    public Action mountpointUnavailable(boolean hasNext, boolean fatal, long nowMs) {
        if (hasNext) {
            streamUnavailable();
            return Action.NONE;
        }
        return connectionFailed(fatal || source == Source.PRIMARY, nowMs);
    }

    /** Clear stream health when moving to another candidate without counting a caster failure. */
    public void streamUnavailable() {
        streamAvailable = false;
        streamSinceMs = -1;
        recoverySinceMs = -1;
    }

    private Action switchToFallback(long nowMs) {
        source = Source.FALLBACK;
        streamAvailable = false;
        fallbackFailed = false;
        fallbackFailures = 0;
        primaryTrial = false;
        poorSinceMs = -1;
        recoverySinceMs = -1;
        retryAtMs = nowMs + retryDelayMs;
        retryDelayMs = Math.min(retryDelayMs * 2, MAX_RETRY_MS);
        return Action.USE_FALLBACK;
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
