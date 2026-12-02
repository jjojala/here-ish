// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.*;

import com.github.jjojala.hereish.nmea.FixGoal;
import com.github.jjojala.hereish.ntrip.NtripConfig;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

public class EvaluationConfigTest {
    @Test public void capturesAnIndependentImmutableMountpointList() {
        ArrayList<String> names = new ArrayList<>(Arrays.asList("a", "b"));
        EvaluationConfig config = new EvaluationConfig(GnssSettings.SIMULATED, "", -1, "", true,
                new NtripConfig("caster", 2101, "a", "", "", false), names,
                FixGoal.RTK_FLOAT, true, false);
        names.clear();
        assertTrue(config.isValid());
        assertEquals(Arrays.asList("a", "b"), config.mountpoints);
        assertThrows(UnsupportedOperationException.class, () -> config.mountpoints.clear());
    }

    @Test public void rejectsIncompleteReceiverAndCasterInputs() {
        NtripConfig caster = new NtripConfig("host", 2101, "a", "", "", false);
        assertFalse(new EvaluationConfig(GnssSettings.TCP, "", 10110, "", true, caster,
                Collections.singletonList("a"), FixGoal.GNSS, false, false).isValid());
        assertFalse(new EvaluationConfig(GnssSettings.BLUETOOTH, "", 1, "", true, caster,
                Collections.singletonList("a"), FixGoal.GNSS, false, false).isValid());
        assertFalse(new EvaluationConfig(GnssSettings.TCP, "host", 65536, "", true, caster,
                Collections.singletonList("a"), FixGoal.GNSS, false, false).isValid());
        assertFalse(new EvaluationConfig(GnssSettings.SIMULATED, "", 0, "", true, caster,
                Arrays.asList("a", "a"), FixGoal.GNSS, false, false).isValid());
        assertFalse(new EvaluationConfig(GnssSettings.SIMULATED, "", 0, "", true, caster,
                Collections.singletonList("a"), null, false, false).isValid());
    }
}
