package com.github.jjojala.hereish.ntrip;

/** Stateless decision helper for switching between primary and fallback NTRIP casters. */
public final class NtripFailoverPolicy {
    public enum Source { PRIMARY, FALLBACK }
    public enum Action { NONE, USE_FALLBACK, USE_PRIMARY }

    private final boolean fallbackAvailable;
    private final long poorTimeoutMs;
    private final long recoveryStableMs;
    private final int minimumQuality;

    private Source source = Source.PRIMARY;
    private long poorSinceMs;
    private long recoverySinceMs;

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

    /** Observe a GGA fix; quality 0 means no fix or stale/missing fix. */
    public Action observeFix(int quality, long nowMs) {
        if (quality >= minimumQuality) {
            poorSinceMs = 0;
            if (source == Source.FALLBACK) {
                if (recoverySinceMs == 0) {
                    recoverySinceMs = nowMs;
                } else if (nowMs - recoverySinceMs >= recoveryStableMs) {
                    source = Source.PRIMARY;
                    recoverySinceMs = 0;
                    return Action.USE_PRIMARY;
                }
            }
            return Action.NONE;
        }

        recoverySinceMs = 0;
        if (source == Source.FALLBACK) {
            return Action.NONE;
        }
        if (!fallbackAvailable) {
            return Action.NONE;
        }
        if (poorSinceMs == 0) {
            poorSinceMs = nowMs;
        } else if (nowMs - poorSinceMs >= poorTimeoutMs) {
            source = Source.FALLBACK;
            poorSinceMs = 0;
            return Action.USE_FALLBACK;
        }
        return Action.NONE;
    }

    public Action connectionFailed(long nowMs) {
        if (source == Source.PRIMARY && fallbackAvailable) {
            source = Source.FALLBACK;
            poorSinceMs = 0;
            return Action.USE_FALLBACK;
        }
        return Action.NONE;
    }

    public void useFallback() {
        source = Source.FALLBACK;
        poorSinceMs = 0;
        recoverySinceMs = 0;
    }

    public void reset() {
        source = Source.PRIMARY;
        poorSinceMs = 0;
        recoverySinceMs = 0;
    }

    public static int qualityRank(int quality) {
        switch (quality) {
            case 4:
                return 4;
            case 5:
                return 3;
            case 2:
                return 2;
            case 1:
                return 1;
            default:
                return 0;
        }
    }
}
