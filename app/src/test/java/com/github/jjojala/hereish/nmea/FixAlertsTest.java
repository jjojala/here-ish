// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static com.github.jjojala.hereish.nmea.FixAlerts.Alert.BELOW_FALLBACK;
import static com.github.jjojala.hereish.nmea.FixAlerts.Alert.BELOW_PRIMARY;
import static com.github.jjojala.hereish.nmea.FixAlerts.Alert.CORRECTIONS_LOST;
import static com.github.jjojala.hereish.nmea.FixAlerts.Alert.DEGRADED;
import static com.github.jjojala.hereish.nmea.FixAlerts.Alert.LOST;
import static com.github.jjojala.hereish.nmea.FixAlerts.Alert.NONE;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FixAlertsTest {
    @Test
    public void degradationAlertsButImprovementAndFirstFixDoNot() {
        FixAlerts a = new FixAlerts();
        assertEquals(NONE, a.onFix(1, 0));       // first fix
        assertEquals(NONE, a.onFix(5, 1_000));   // GNSS -> float: better
        assertEquals(NONE, a.onFix(4, 2_000));   // float -> fixed: better
        assertEquals(DEGRADED, a.onFix(5, 3_000)); // fixed -> float
        assertEquals(NONE, a.onFix(5, 4_000));   // unchanged
    }

    @Test
    public void degradationAlertsAreRateLimited() {
        FixAlerts a = new FixAlerts();
        a.onFix(4, 0);
        assertEquals(DEGRADED, a.onFix(5, 1_000));
        a.onFix(4, 1_500);
        assertEquals(NONE, a.onFix(5, 2_000)); // within 5 s of the last alert
        a.onFix(4, 7_000);
        assertEquals(DEGRADED, a.onFix(5, 8_000));
    }

    @Test
    public void lossAlertsRepeatUntilRecoveryWhichIsSilent() {
        FixAlerts a = new FixAlerts();
        assertEquals(NONE, a.onStale(0));        // never had a fix
        a.onFix(4, 1_000);
        assertEquals(LOST, a.onStale(6_000));
        assertEquals(NONE, a.onStale(7_000));
        assertEquals(LOST, a.onStale(16_000));
        assertEquals(NONE, a.onFix(1, 20_000));  // recovered, worse type: not a degradation
        assertEquals(LOST, a.onStale(30_000));   // lost again: alert immediately
    }

    @Test
    public void targetAlertsOnlyOnCrossingBelowAnAchievedGoal() {
        FixAlerts a = new FixAlerts();
        a.setGoal(FixGoal.RTK_FLOAT, false);
        assertEquals(NONE, a.onFix(1, 0));
        assertEquals(NONE, a.onFix(2, 1_000));
        assertEquals(NONE, a.onFix(1, 2_000));
        assertEquals(NONE, a.onFix(5, 3_000));
        assertEquals(NONE, a.onFix(4, 4_000));
        assertEquals(NONE, a.onFix(5, 5_000));
        assertEquals(BELOW_PRIMARY, a.onFix(2, 6_000));
        assertEquals(NONE, a.onFix(1, 7_000));
        assertEquals(NONE, a.onFix(5, 7_500));
        assertEquals(BELOW_PRIMARY, a.onFix(2, 8_000));
    }

    @Test
    public void switchingCasterStartsNewAssessmentEvenForSameGoal() {
        FixAlerts a = new FixAlerts();
        a.setGoal(FixGoal.RTK_FIXED, false);
        a.onFix(4, 0);
        a.setGoal(FixGoal.DGNSS, true);
        assertEquals(NONE, a.onFix(1, 1_000));
        assertEquals(NONE, a.onFix(2, 2_000));
        assertEquals(BELOW_FALLBACK, a.onFix(1, 3_000));
        a.onFix(2, 4_000);
        a.setGoal(FixGoal.DGNSS, true);
        assertEquals(NONE, a.onFix(1, 5_000));
        a.setGoal(FixGoal.RTK_FIXED, false);
        assertEquals(NONE, a.onFix(2, 6_000));
        assertEquals(NONE, a.onFix(4, 7_000));
        assertEquals(BELOW_PRIMARY, a.onFix(5, 8_000));
    }

    @Test
    public void targetUsesFreshGgaNotCachedQualityFromRmc() {
        FixAlerts a = new FixAlerts();
        a.setGoal(FixGoal.RTK_FLOAT, false);
        assertEquals(NONE, a.onFix(4, 0, false));
        assertEquals(NONE, a.onFix(2, 1_000, true));
        assertEquals(NONE, a.onFix(5, 2_000, true));
        assertEquals(NONE, a.onFix(1, 3_000, false));
        assertEquals(BELOW_PRIMARY, a.onFix(1, 4_000, true));
    }

    @Test
    public void targetDoesNotChangeLostFixAlarmOrAlertOnStaleRecovery() {
        FixAlerts a = new FixAlerts();
        a.setGoal(FixGoal.RTK_FIXED, false);
        assertEquals(NONE, a.onStale(0));
        a.onFix(1, 1_000);
        assertEquals(LOST, a.onStale(7_000));
        assertEquals(NONE, a.onStale(8_000));
        assertEquals(LOST, a.onStale(17_000));
        assertEquals(NONE, a.onFix(4, 18_000));
        assertEquals(LOST, a.onStale(24_000));
        assertEquals(NONE, a.onFix(1, 25_000));
        assertEquals(NONE, a.onFix(2, 26_000));
        assertEquals(NONE, a.onFix(1, 27_000));
    }

    @Test
    public void correctionsLossAlertsOnlyAfterTheyHaveFlowedAndRepeats() {
        FixAlerts a = new FixAlerts();
        assertEquals(NONE, a.onCorrections(false, true, 0));       // never flowed
        assertEquals(NONE, a.onCorrections(true, false, 1_000));
        assertEquals(NONE, a.onCorrections(false, false, 2_000));  // connecting
        assertEquals(CORRECTIONS_LOST, a.onCorrections(false, true, 3_000));
        assertEquals(NONE, a.onCorrections(false, true, 32_999));
        assertEquals(CORRECTIONS_LOST, a.onCorrections(false, true, 33_000));
        assertEquals(NONE, a.onCorrections(true, false, 34_000));  // recovery is silent
        assertEquals(CORRECTIONS_LOST, a.onCorrections(false, true, 35_000));
    }
}
