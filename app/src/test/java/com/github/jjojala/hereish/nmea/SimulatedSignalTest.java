// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SimulatedSignalTest {
    @Test
    public void simulatedEpochsProduceAllSignalLevelsAndValidSentences() {
        NmeaParser parser = new NmeaParser();
        boolean[] levels = new boolean[6];
        for (int second = 0; second < 160; second++) {
            GnssFix fix = null;
            for (String sentence : SimulatedNmeaSource.sentences(second)) {
                assertTrue(sentence, NmeaParser.isValid(sentence));
                GnssFix parsed = parser.feed(sentence);
                if (parsed != null) fix = parsed;
            }
            if (SimulatedNmeaSource.quality(second) == 0) {
                org.junit.Assert.assertNull(fix);
            } else {
                assertNotNull(fix);
                levels[Satellite.signalLevel(fix.satellitesInView)] = true;
            }
        }
        for (int level = 1; level <= 5; level++) {
            assertTrue("missing simulated signal level " + level, levels[level]);
        }
    }
}
