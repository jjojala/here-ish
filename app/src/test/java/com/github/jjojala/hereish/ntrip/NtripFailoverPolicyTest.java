// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NtripFailoverPolicyTest {
    @Test
    public void poorFixTriesEachMountpointForFullTimeoutBeforeFailover() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 3, 2);
        policy.streamReceived(0);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(2, 0, true, true));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(2, 59_999, true, true));
        assertEquals(NtripFailoverPolicy.Action.USE_NEXT_MOUNTPOINT,
                policy.observeFix(2, 60_000, true, true));
        policy.streamReceived(60_001);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(2, 119_999, false, true));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.observeFix(2, 120_000, false, true));
    }

    @Test
    public void fallbackTriesItsNextMountpointBeforePrimaryTrial() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 3, 2);
        policy.connectionFailed(true, 0);
        policy.streamReceived(1);
        policy.observeFix(1, 1, true, true);
        assertEquals(NtripFailoverPolicy.Action.USE_NEXT_MOUNTPOINT,
                policy.observeFix(1, 120_000, true, true));
        policy.streamReceived(120_001);
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(1, 179_999, false, true));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY,
                policy.observeFix(1, 180_000, false, true));
    }

    @Test
    public void exhaustedCandidatesRetryInOrderWithoutFallbackOrBeforePrimaryRetry() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(false, 60_000, 120_000, 3, 2);
        policy.observeFix(0, 0, false, true);
        assertEquals(NtripFailoverPolicy.Action.RESTART_MOUNTPOINTS,
                policy.observeFix(0, 60_000, false, true));
        assertEquals(NtripFailoverPolicy.Action.NONE,
                policy.observeFix(0, 60_001, true, true));

        NtripFailoverPolicy fallback = new NtripFailoverPolicy(true, 10_000, 120_000, 3, 2);
        fallback.connectionFailed(true, 0);
        fallback.observeFix(0, 1, false, true);
        assertEquals(NtripFailoverPolicy.Action.RESTART_MOUNTPOINTS,
                fallback.observeFix(0, 10_001, false, true));
    }

    @Test
    public void connectionFailuresTryRemainingCandidateFirst() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 3, 2);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(false, 0, true));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(false, 1, true));
        assertEquals(NtripFailoverPolicy.Action.USE_NEXT_MOUNTPOINT,
                policy.connectionFailed(false, 2, true));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.connectionFailed(true, 3, false));
    }

    @Test
    public void failedFallbackRemainsEligibleForPrimaryTrialAfterRestartingCandidates() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 300_000, 120_000, 3, 2);
        policy.connectionFailed(true, 0);
        policy.mountpointUnavailable(false, true, 1);
        policy.restartCandidates(30_001);
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY,
                policy.observeFix(0, 120_000, false, true));
    }

    @Test
    public void poorFixSwitchesAfterTimeoutIncludingTimeZero() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        policy.streamReceived(0);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(1, 0));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(1, 59_999));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK, policy.observeFix(1, 60_000));
    }

    @Test
    public void fallbackFixOnlyStartsTrialAndPrimaryMustSustainItsOwnStreamAndFix() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK, policy.connectionFailed(true, 0));
        policy.streamReceived(1);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(4, 1));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(4, 120_001));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(4, 120_002));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK, policy.observeFix(4, 180_001));
        policy.streamReceived(180_002);
        policy.observeFix(4, 180_002);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(4, 420_000));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(4, 420_001));
        policy.streamReceived(420_002);
        policy.observeFix(2, 420_002);
        policy.observeFix(2, 540_002);
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.connectionFailed(true, 540_003));
        policy.streamReceived(540_004);
        policy.observeFix(4, 540_004);
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(4, 660_004));
    }

    @Test
    public void repeatedTransientFailuresSwitchButSustainedStreamClearsFailures() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(false, 0));
        policy.streamReceived(1);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(false, 2));
        policy.streamReceived(3);
        policy.streamReceived(60_003);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(false, 60_004));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(false, 60_005));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.connectionFailed(false, 60_006));
    }

    @Test
    public void fatalFallbackFailureAllowsTimedPrimaryTrialWithoutFix() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        policy.connectionFailed(true, 0);
        policy.connectionFailed(true, 1);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(0, 119_999));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(0, 120_000));
    }

    @Test
    public void repeatedTransientFallbackFailuresAlsoPermitTimedTrial() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        policy.connectionFailed(true, 0);
        policy.connectionFailed(false, 1);
        policy.connectionFailed(false, 2);
        policy.connectionFailed(false, 3);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(0, 119_999));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(0, 120_000));
    }

    @Test
    public void unavailableMountpointsTryCandidatesBeforeFailoverAndRetryPrimary() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        policy.streamReceived(0);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.mountpointUnavailable(true, false, 1));
        assertEquals(NtripFailoverPolicy.Source.PRIMARY, policy.source());
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                policy.mountpointUnavailable(false, false, 2));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.mountpointUnavailable(true, false, 3));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.mountpointUnavailable(false, false, 4));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.mountpointUnavailable(false, false, 5));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.mountpointUnavailable(false, false, 6));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(0, 120_001));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(0, 120_002));
    }

    @Test
    public void unavailablePrimaryWithoutFallbackRemainsRetryable() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(false, 60_000, 120_000, 2, 2);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.mountpointUnavailable(false, false, 0));
        assertEquals(NtripFailoverPolicy.Source.PRIMARY, policy.source());
    }

    @Test
    public void staleFixInterruptsRecoveryAndRetryDelayIsBounded() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 2, 2);
        policy.connectionFailed(true, 0);
        policy.streamReceived(0);
        policy.observeFix(4, 0);
        policy.observeFix(0, 100_000);
        policy.observeFix(4, 100_001);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(4, 220_000));
        assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(4, 220_001));

        long now = 220_001;
        for (long delay : new long[]{240_000, 480_000, 900_000, 900_000}) {
            assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK,
                    policy.connectionFailed(true, now));
            policy.connectionFailed(true, now);
            assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(0, now + delay - 1));
            now += delay;
            assertEquals(NtripFailoverPolicy.Action.USE_PRIMARY, policy.observeFix(0, now));
        }
    }

    @Test
    public void noFallbackKeepsPrimaryAndQualityIsRankedNotNumeric() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(false, 60_000, 120_000, 2, 2);
        policy.observeFix(0, 0);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(0, 120_000));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.connectionFailed(true, 120_001));
        assertEquals(NtripFailoverPolicy.Source.PRIMARY, policy.source());
        assertEquals(0, NtripFailoverPolicy.qualityRank(9));
        assertEquals(3, NtripFailoverPolicy.qualityRank(5));
    }

    @Test
    public void configuredGoalsDecideWhatIsGoodPerSource() {
        NtripFailoverPolicy policy = new NtripFailoverPolicy(true, 60_000, 120_000, 4, 2);
        policy.streamReceived(0);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(5, 0));
        assertEquals(NtripFailoverPolicy.Action.USE_FALLBACK, policy.observeFix(5, 60_000));
        policy.streamReceived(60_001);
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(2, 60_001));
        assertEquals(NtripFailoverPolicy.Action.NONE, policy.observeFix(2, 120_000));
    }
}
