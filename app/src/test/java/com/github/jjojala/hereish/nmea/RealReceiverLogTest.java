// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Sentences recorded from an ArduSimple simpleRTK2B (ZED-F9P) over Bluetooth. */
public class RealReceiverLogTest {
    private static final String[] AUTONOMOUS_EPOCH = {
        "$GNGST,155757.00,24,4.0,1.7,86,0.71,1.6,1.9*7E",
        "$GNRMC,155758.00,A,6126.7428711,N,02337.1889636,E,0.063,,251126,,,A,V*1A",
        "$GNGGA,155758.00,6126.7428711,N,02337.1889636,E,1,12,0.78,92.186,M,19.138,M,,*70",
        "$GNGSA,A,3,31,26,04,25,,,,,,,,,1.36,0.78,1.11,1*0E",
        "$GNGSA,A,3,88,77,70,78,69,,,,,,,,1.36,0.78,1.11,2*0F",
        "$GNGSA,A,3,32,16,05,03,12,,,,,,,,1.36,0.78,1.11,3*0A",
        "$GNGSA,A,3,26,35,,,,,,,,,,,1.36,0.78,1.11,4*0C",
        "$GPGSV,2,1,08,04,12,354,35,05,05,120,17,06,17,038,18,13,,,31,1*5B",
        "$GPGSV,2,2,08,25,62,149,26,26,16,294,32,31,39,297,43,49,19,201,38,1*64",
        "$GNGST,155758.00,24,4.0,1.7,86,0.71,1.6,1.9*71",
        "$PUBX,00,155758.00,6126.74287,N,02337.18896,E,111.324,G3,1.8,1.9,0.117,0.00,0.027,,0.78,1.11,0.67,16,0,0*52",
    };

    private static final String DGNSS_GGA =
            "$GNGGA,155809.00,6126.7428576,N,02337.1887877,E,2,12,0.71,92.314,M,19.138,M,,0136*7A";
    private static final String DGNSS_RMC =
            "$GNRMC,155809.00,A,6126.7428576,N,02337.1887877,E,0.011,,251126,,,D,V*17";

    @Test
    public void autonomousFixWithAccuracyAndSatellites() {
        NmeaParser parser = new NmeaParser();
        GnssFix last = null;
        // the receiver emits GGA before the epoch's GSV, so satellites show up one epoch later
        for (int epoch = 0; epoch < 2; epoch++) {
            for (String s : AUTONOMOUS_EPOCH) {
                GnssFix f = parser.feed(s);
                if (f != null) {
                    last = f;
                }
            }
        }
        assertNotNull(last);
        assertEquals(61.4457143, last.latitude, 1e-6);
        assertEquals(1, last.quality);
        assertEquals(12, last.satellites);
        assertEquals(0.78, last.hdop, 1e-9);
        assertTrue(last.hAccMeters > 0);
        assertTrue(!last.satellitesInView.isEmpty());
    }

    @Test
    public void differentialFixWithStationIdInDiffAgeField() {
        NmeaParser parser = new NmeaParser();
        parser.feed(DGNSS_RMC);
        GnssFix fix = parser.feed(DGNSS_GGA);
        assertNotNull(fix);
        assertEquals(2, fix.quality);
    }

    @Test
    public void sentenceAfterBinaryGarbageIsRecovered() {
        // UBX bytes from the receiver end up in front of the next sentence on the same line
        String glitched = "Oµb\n(     kž" + AUTONOMOUS_EPOCH[1];
        String line = glitched.substring(glitched.indexOf('\n') + 1);
        assertEquals(AUTONOMOUS_EPOCH[1], StreamNmeaSource.sentenceIn(line));
    }
}
