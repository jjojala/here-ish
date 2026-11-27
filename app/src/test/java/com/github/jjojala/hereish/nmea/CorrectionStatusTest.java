// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CorrectionStatusTest {
    @Test
    public void goalsAcceptOnlyKnownQualitiesAtOrAboveTheirThreshold() {
        assertTrue(FixGoal.DGNSS.meets(2));
        assertTrue(FixGoal.DGNSS.meets(5));
        assertTrue(FixGoal.RTK_FLOAT.meets(4));
        assertFalse(FixGoal.RTK_FLOAT.meets(2));
        assertFalse(FixGoal.RTK_FIXED.meets(5));
        assertFalse(FixGoal.GNSS.meets(6));
        assertFalse(FixGoal.GNSS.meets(0));
    }

    @Test
    public void connectionDataFreshnessAndGoalAllAffectReadiness() {
        assertEquals(CorrectionStatus.State.OFF, state(false, false, false, false, false, false, false, 0));
        assertEquals(CorrectionStatus.State.CONNECTING, state(true, true, false, false, false, true, false, 0));
        assertEquals(CorrectionStatus.State.AWAITING_DATA, state(true, false, true, false, false, false, true, 4));
        assertEquals(CorrectionStatus.State.INTERRUPTED, state(true, false, false, false, false, false, true, 4));
        assertEquals(CorrectionStatus.State.FAILED, state(true, false, false, true, false, false, true, 4));
        assertEquals(CorrectionStatus.State.WAITING_FIX, state(true, false, true, false, true, true, false, 0));
        assertEquals(CorrectionStatus.State.STALE, state(true, false, true, false, true, true, true, 4));
        assertEquals(CorrectionStatus.State.WAITING_FIX, state(true, false, true, false, true, false, true, 2));
        assertEquals(CorrectionStatus.State.READY, state(true, false, true, false, true, false, true, 5));
    }

    @Test
    public void dataTimeoutCoversFirstDataAndLaterSilence() {
        assertFalse(CorrectionStatus.dataFresh(-1, 10_000, 10_000));
        assertFalse(CorrectionStatus.dataInterrupted(0, -1, 10_000, 10_000));
        assertTrue(CorrectionStatus.dataInterrupted(0, -1, 10_001, 10_000));
        assertTrue(CorrectionStatus.dataFresh(5_000, 15_000, 10_000));
        assertTrue(CorrectionStatus.dataInterrupted(0, 5_000, 15_001, 10_000));
        assertTrue(CorrectionStatus.dataFresh(15_001, 15_001, 10_000));
        assertTrue(FixGoal.DGNSS.meets(2));
        assertFalse(FixGoal.RTK_FIXED.meets(2));
    }

    private CorrectionStatus.State state(boolean enabled, boolean connecting, boolean connected,
                                         boolean failed, boolean data, boolean stale,
                                         boolean hasFix, int quality) {
        return CorrectionStatus.classify(enabled, connecting, connected, failed, data,
                stale, hasFix, quality, FixGoal.RTK_FLOAT);
    }
}
