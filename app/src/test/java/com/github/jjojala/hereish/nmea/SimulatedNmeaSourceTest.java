// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SimulatedNmeaSourceTest {
    @Test
    public void fixGapsKeepNmeaFlowingAndAgePastStaleThresholdBeforeRecovery() {
        long[] now = {0};
        NmeaParser parser = new NmeaParser();
        Freshness freshness = new Freshness(() -> now[0], 5_000);
        int start = SimulatedNmeaSource.FIX_GAP_START_SECOND;
        for (int second = start - 1; second <= start + SimulatedNmeaSource.FIX_GAP_SECONDS; second++) {
            now[0] = second * 1000L;
            GnssFix fix = null;
            String[] sentences = SimulatedNmeaSource.sentences(second);
            assertTrue(sentences.length > 2);
            for (String sentence : sentences) {
                assertTrue(sentence, NmeaParser.isValid(sentence));
                GnssFix parsed = parser.feed(sentence);
                if (parsed != null) fix = parsed;
            }
            if (second >= start && second < start + SimulatedNmeaSource.FIX_GAP_SECONDS) {
                org.junit.Assert.assertNull(fix);
                assertEquals(0, SimulatedNmeaSource.quality(second));
                if (second == start + 2) assertEquals(3_000, freshness.ageMs());
                if (second == start + 5) assertTrue(freshness.isStale());
            } else {
                assertNotNull(fix);
                freshness.touch();
                assertFalse(freshness.isStale());
            }
        }
    }

    @Test
    public void sentencesParseAndMoveNorthEast() {
        NmeaParser parser = new NmeaParser();
        GnssFix first = null;
        GnssFix last = null;
        for (int second : new int[] {0, 67}) {
            for (String s : SimulatedNmeaSource.sentences(second)) {
                assertTrue(s, NmeaParser.isValid(s));
                GnssFix f = parser.feed(s);
                if (f != null) {
                    last = f;
                }
            }
            if (second == 0) {
                first = last;
            }
        }
        assertEquals(60.1699, first.latitude, 1e-4);
        assertEquals(24.9384, first.longitude, 1e-4);
        assertTrue(last.latitude > first.latitude);
        assertTrue(last.longitude > first.longitude);
        assertEquals(3.0 * 0.514444, last.speedMetersPerSecond, 0.01);
        assertEquals(45.0, last.courseDegrees, 1e-9);
    }

    @Test
    public void fixTypeAndAccuracyFollowTheCycle() {
        int[] expectedQuality = {1, 2, 5, 4};
        double previousHAcc = Double.MAX_VALUE;
        for (int phase = 0; phase < 4; phase++) {
            int second = phase * SimulatedNmeaSource.PHASE_SECONDS + 8;
            NmeaParser parser = new NmeaParser();
            GnssFix fix = null;
            for (String s : SimulatedNmeaSource.sentences(second)) {
                GnssFix f = parser.feed(s);
                if (f != null) {
                    fix = f;
                }
            }
            assertEquals(expectedQuality[phase], fix.quality);
            assertEquals(expectedQuality[phase], SimulatedNmeaSource.quality(second));
            assertTrue(fix.hAccMeters < previousHAcc);
            assertTrue(fix.vAccMeters > fix.hAccMeters);
            assertTrue(fix.satellites >= 8);
            assertEquals(18, fix.satellitesInView.size());
            int used = 0;
            for (Satellite sat : fix.satellitesInView) {
                used += sat.used ? 1 : 0;
            }
            assertEquals(fix.satellites, used);
            previousHAcc = fix.hAccMeters;
        }
    }
}
