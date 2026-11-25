package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StatusTextTest {
    private static GnssFix fix(int quality, double hAcc, double hdop) {
        return new GnssFix(60, 25, 10, 0, 0, hdop, quality, 24, "120000",
                Double.NaN, Double.NaN, hAcc, 0.02, Double.NaN);
    }

    @Test
    public void summaryPrefersReceiverAccuracyOverHdop() {
        assertEquals("RTK fixed · ±0.014 m · 24 satellites in fix", StatusText.summary(fix(4, 0.014, 0.6)));
        assertEquals("GNSS · HDOP 1.2 · 24 satellites in fix", StatusText.summary(fix(1, Double.NaN, 1.2)));
    }

    @Test
    public void detailsListNtripAndHandleMissingValues() {
        String d = StatusText.details(fix(5, Double.NaN, Double.NaN), "NTRIP: CONNECTED, 5 bytes");
        assertTrue(d, d.contains("hAcc -, vAcc 0.020, HDOP -"));
        assertTrue(d, d.endsWith("NTRIP: CONNECTED, 5 bytes"));
        assertTrue(StatusText.details(fix(1, 1, 1), null).endsWith("NTRIP off"));
    }

    @Test
    public void iconLevels() {
        assertEquals(3, StatusText.iconLevel(4));
        assertEquals(2, StatusText.iconLevel(5));
        assertEquals(2, StatusText.iconLevel(2));
        assertEquals(1, StatusText.iconLevel(1));
    }
}
