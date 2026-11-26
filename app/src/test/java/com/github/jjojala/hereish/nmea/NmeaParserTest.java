// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NmeaParserTest {
    private static final String GGA =
            "$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47";
    private static final String RMC =
            "$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A";

    @Test
    public void checksumIsValidatedAndRejected() {
        assertTrue(NmeaParser.isValid(GGA));
        assertFalse(NmeaParser.isValid(GGA.replace("*47", "*48")));
        assertFalse(NmeaParser.isValid("GPGGA,1*00"));
        assertFalse(NmeaParser.isValid(null));
        assertNull(new NmeaParser().feed(GGA.replace("4807", "4808")));
    }

    @Test
    public void parsesGga() {
        GnssFix fix = new NmeaParser().feed(GGA);
        assertNotNull(fix);
        assertEquals(48.1173, fix.latitude, 1e-6);
        assertEquals(11.516667, fix.longitude, 1e-6);
        assertEquals(545.4, fix.altitudeMeters, 1e-9);
        assertEquals(8, fix.satellites);
        assertEquals(1, fix.quality);
        assertEquals("12:35:19", fix.utcTime);
        assertTrue(Double.isNaN(fix.speedMetersPerSecond));
    }

    @Test
    public void rmcAddsSpeedAndCourseToGga() {
        NmeaParser parser = new NmeaParser();
        parser.feed(GGA);
        GnssFix fix = parser.feed(RMC);
        assertNotNull(fix);
        assertEquals(22.4 * 0.514444, fix.speedMetersPerSecond, 1e-6);
        assertEquals(84.4, fix.courseDegrees, 1e-9);
        assertEquals(545.4, fix.altitudeMeters, 1e-9);
    }

    @Test
    public void handlesSouthWestAndInvalidFixes() {
        String body = "GNGGA,010203,3352.000,S,15112.000,W,1,10,1.0,5.0,M,,M,,";
        String sentence = "$" + body + String.format("*%02X", NmeaParser.checksum(body));
        GnssFix fix = new NmeaParser().feed(sentence);
        assertEquals(-33.866667, fix.latitude, 1e-6);
        assertEquals(-151.2, fix.longitude, 1e-6);

        String noFix = "GPGGA,010203,,,,,0,00,,,M,,M,,";
        assertNull(new NmeaParser().feed(
                "$" + noFix + String.format("*%02X", NmeaParser.checksum(noFix))));
    }

    private static String s(String body) {
        return "$" + body + String.format("*%02X", NmeaParser.checksum(body));
    }

    @Test
    public void gstGivesAccuracyForTheSameEpoch() {
        NmeaParser p = new NmeaParser();
        assertNull(p.feed(s("GNGST,123519.00,1.2,0.5,0.4,90,0.03,0.04,0.08")));
        GnssFix fix = p.feed(GGA);
        assertEquals(0.05, fix.hAccMeters, 1e-9);
        assertEquals(0.08, fix.vAccMeters, 1e-9);
    }

    @Test
    public void staleAccuracyIsIgnored() {
        NmeaParser p = new NmeaParser();
        p.feed(s("GNGST,123400.00,1.2,0.5,0.4,90,0.03,0.04,0.08"));
        GnssFix fix = p.feed(GGA);
        assertTrue(Double.isNaN(fix.hAccMeters));
        assertTrue(Double.isNaN(fix.vAccMeters));
    }

    @Test
    public void pubx00GivesAccuracyAndDops() {
        NmeaParser p = new NmeaParser();
        assertNull(p.feed(s("PUBX,00,123519.00,4807.038,N,01131.000,E,545.4,G3,0.012,0.020,"
                + "0.1,84.4,0.0,1.0,0.8,1.1,0.9,18,0,0")));
        GnssFix fix = p.feed(GGA);
        assertEquals(0.012, fix.hAccMeters, 1e-9);
        assertEquals(0.020, fix.vAccMeters, 1e-9);
        assertEquals(1.1, fix.vdop, 1e-9);
        assertEquals(1.0, fix.diffAgeSeconds, 1e-9);
    }

    @Test
    public void invalidAccuracyAndTimesAreNotUsed() {
        NmeaParser p = new NmeaParser();
        p.feed(s("GNGST,123519,1,1,1,0,-0.03,0.04,-0.08"));
        GnssFix fix = p.feed(GGA);
        assertTrue(Double.isNaN(fix.hAccMeters));
        assertTrue(Double.isNaN(fix.vAccMeters));
        p.feed(s("PUBX,00,123519,0,N,0,E,0,G3,Infinity,-1,0,0,0,0,0,0,0,0"));
        fix = p.feed(GGA);
        assertTrue(Double.isNaN(fix.hAccMeters));
        assertTrue(Double.isNaN(fix.vAccMeters));
        p.feed(s("GNGST,999999,1,1,1,0,0.03,0.04,0.08"));
        assertTrue(Double.isNaN(p.feed(GGA).hAccMeters));
    }

    @Test
    public void accuracyAndHdopExpireByEpochAndReceiptTime() {
        long[] now = {1};
        NmeaParser p = new NmeaParser(() -> now[0]);
        p.feed(s("GNGST,235959,1,1,1,0,0.03,0.04,0.08"));
        GnssFix fix = p.feed(s("GPGGA,000001,4807.038,N,01131.000,E,1,08,0.9,545.4,M,,,,"));
        assertEquals(0.05, fix.hAccMeters, 1e-9);
        now[0] += 3_000_000_001L;
        fix = p.feed(s("GPRMC,000001,A,4807.038,N,01131.000,E,0,0,230394"));
        assertTrue(Double.isNaN(fix.hAccMeters));
        assertTrue(Double.isNaN(fix.hdop));
        p.feed(s("GNGST,000001,1,1,1,0,0.03,0.04,0.08"));
        fix = p.feed(s("GPRMC,000005,A,4807.038,N,01131.000,E,0,0,230394"));
        assertTrue(Double.isNaN(fix.hAccMeters));
    }

    @Test
    public void noFixAndQualityChangesDoNotReuseOldAccuracy() {
        NmeaParser p = new NmeaParser();
        p.feed(s("GNGST,123519,1,1,1,0,0.03,0.04,0.08"));
        p.feed(s("GPGGA,123519,4807.038,N,01131.000,E,4,08,0.9,545.4,M,,,,"));
        GnssFix degraded = p.feed(s("GPGGA,123520,4807.038,N,01131.000,E,5,08,0.9,545.4,M,,,,"));
        assertTrue(Double.isNaN(degraded.hAccMeters));
        assertNull(p.feed(s("GPGGA,123521,,,,,0,00,,,M,,,,")));
        assertNull(p.feed(s("GPRMC,123521,A,4807.038,N,01131.000,E,0,0,230394")));
        GnssFix recovered = p.feed(s("GPGGA,123522,4807.038,N,01131.000,E,1,08,1.0,545.4,M,,,,"));
        assertTrue(Double.isNaN(recovered.hAccMeters));
    }

    @Test
    public void rmcOnlyReceiverPublishesAndRecoversAfterVoid() {
        NmeaParser p = new NmeaParser();
        GnssFix fix = p.feed(RMC);
        assertEquals(1, fix.quality);
        assertNull(p.feed(s("GPRMC,123520,V,,,,,,,230394")));
        assertNull(p.feed(s("GPRMC,123520,A,4807.038,N,01131.000,E,0,0,230394")));
        fix = p.feed(s("GPRMC,123521,A,4807.038,N,01131.000,E,0,0,230394"));
        assertEquals(1, fix.quality);
        assertTrue(Double.isNaN(fix.hdop));
        assertTrue(Double.isNaN(fix.hAccMeters));
    }

    @Test
    public void gsaReplacesExpiredGgaHdop() {
        long[] now = {1};
        NmeaParser p = new NmeaParser(() -> now[0]);
        p.feed(GGA);
        now[0] += 3_000_000_001L;
        p.feed(s("GNGSA,A,3,01,02,03,04,05,06,07,08,,,,,1.8,1.0,1.5,1"));
        GnssFix fix = p.feed(s("GPRMC,123520,A,4807.038,N,01131.000,E,0,0,230394"));
        assertEquals(1.0, fix.hdop, 1e-9);
    }

    @Test
    public void gsaGivesDops() {
        NmeaParser p = new NmeaParser();
        assertNull(p.feed(s("GNGSA,A,3,01,02,03,04,05,06,07,08,,,,,1.8,1.0,1.5,1")));
        GnssFix fix = p.feed(GGA);
        assertEquals(1.8, fix.pdop, 1e-9);
        assertEquals(1.5, fix.vdop, 1e-9);
        assertEquals(0.9, fix.hdop, 1e-9);
    }

    @Test
    public void gsvAndGsaGiveSatellitesInViewAndInUse() {
        NmeaParser p = new NmeaParser();
        p.feed(s("GPGSV,2,1,05,02,62,040,44,05,35,110,38,13,20,200,,15,55,280,41"));
        p.feed(s("GPGSV,2,2,05,20,12,320,30"));
        p.feed(s("GAGSV,1,1,01,04,50,020,36"));
        p.feed(s("GNGSA,A,3,02,05,15,,,,,,,,,,1.8,1.0,1.5,1"));
        p.feed(s("GNGSA,A,3,04,,,,,,,,,,,,1.8,1.0,1.5,3"));
        GnssFix fix = p.feed(GGA);
        assertEquals(6, fix.satellitesInView.size());
        assertEquals("GPS 3/5, Galileo 1/1", Satellite.summary(fix.satellitesInView));
        Satellite untracked = null;
        for (Satellite sat : fix.satellitesInView) {
            if (sat.id == 13) {
                untracked = sat;
            }
        }
        assertEquals(-1, untracked.snr);
        assertFalse(untracked.used);
    }

    @Test
    public void multiSignalGsvKeepsStrongestPerSatellite() {
        NmeaParser p = new NmeaParser();
        p.feed(s("GPGSV,1,1,01,02,62,040,30,1"));
        p.feed(s("GPGSV,1,1,01,02,62,040,44,6"));
        assertEquals(1, p.feed(GGA).satellitesInView.size());
        assertEquals(44, p.feed(GGA).satellitesInView.get(0).snr);
    }

    @Test
    public void signalLevelSummarisesUsedSatellites() {
        java.util.List<Satellite> none = java.util.Collections.emptyList();
        assertEquals(0, Satellite.signalLevel(none));
        assertEquals(1, Satellite.signalLevel(java.util.Arrays.asList(
                new Satellite("GPS", 1, 50, 10, 20, true),
                new Satellite("GPS", 2, 50, 10, 50, false)))); // unused are ignored
        assertEquals(5, Satellite.signalLevel(java.util.Arrays.asList(
                new Satellite("GPS", 1, 50, 10, 45, true),
                new Satellite("GPS", 2, 50, 10, 47, true))));
        assertEquals(36.0, Satellite.averageUsedSnr(java.util.Arrays.asList(
                new Satellite("GPS", 1, 50, 10, 30, true),
                new Satellite("GPS", 2, 50, 10, 42, true))), 1e-9);
    }
}
