package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NtripFailoverPolicyTest {
    @Test
    public void poorFixSwitchesToFallbackAfterTimeout() {
        NtripFailoverPolicy policy =
                new NtripFailoverPolicy(true, 60_000, 120_000, 2);
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(0, 10_000));
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(0, 69_999));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.observeFix(0, 70_000));
        assertEquals(NtripFailoverPolicy.Source.FALLBACK, policy.source());
    }

    @Test
    public void fallbackReturnsToPrimaryAfterStableAcceptableFix() {
        NtripFailoverPolicy policy =
                new NtripFailoverPolicy(true, 60_000, 120_000, 2);
        policy.connectionFailed(0);
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(2, 10_000));
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(5, 129_999));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY,
                policy.observeFix(4, 130_000));
    }

    @Test
    public void connectionFailureImmediatelyUsesFallback() {
        NtripFailoverPolicy policy =
                new NtripFailoverPolicy(true, 60_000, 120_000, 2);
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.connectionFailed(5_000));
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.connectionFailed(6_000));
    }

    @Test
    public void noFallbackKeepsPrimary() {
        NtripFailoverPolicy policy =
                new NtripFailoverPolicy(false, 60_000, 120_000, 2);
        policy.observeFix(0, 0);
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(0, 120_000));
        assertEquals(NtripFailoverPolicy.Source.PRIMARY, policy.source());
    }

    @Test
    public void explicitFallbackActivationMarksSource() {
        NtripFailoverPolicy policy =
                new NtripFailoverPolicy(true, 60_000, 120_000, 2);
        policy.useFallback();
        assertEquals(NtripFailoverPolicy.Source.FALLBACK, policy.source());
    }
}
