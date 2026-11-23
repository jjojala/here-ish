package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SimulatedNmeaSourceTest {
    @Test
    public void sentencesParseAndMoveNorthEast() {
        NmeaParser parser = new NmeaParser();
        GnssFix first = null;
        GnssFix last = null;
        for (int second : new int[] {0, 60}) {
            for (String s : SimulatedNmeaSource.sentences(second)) {
                last = parser.feed(s);
                assertNotNull(s, last);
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
}
