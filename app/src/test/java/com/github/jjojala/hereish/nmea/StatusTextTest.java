// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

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
    public void diagnosticsIncludeFreshnessSourcesAndVersion() {
        String receiver = StatusText.receiverStatus(
                "TCP receiver", "Retrying (transient failure)");
        String ntrip = StatusText.ntripStatus(
                "Fallback source", "caster.example", 2101, "RTK", "Connected", 125);
        String d = StatusText.diagnostics(
                fix(4, 0.014, 0.6), 2, false, receiver, ntrip, "0.5.0");

        assertTrue(d, d.startsWith(
                "RTK fixed · ±0.014 m · 24 satellites in fix · Fix age 2 s"));
        assertTrue(d, d.contains(receiver));
        assertTrue(d, d.contains(
                "NTRIP: Fallback source · caster.example:2101/RTK · Connected · 125 bytes received"));
        assertTrue(d, d.endsWith("Version 0.5.0"));
    }

    @Test
    public void staleAndMissingFixesAreExplicit() {
        assertEquals("RTK fixed · ±0.014 m · 24 satellites in fix · STALE — last fix 7 s ago",
                StatusText.summary(fix(4, 0.014, 0.6), 7, true));
        assertEquals("No fix · No fix yet", StatusText.summary(null, -1, true));
    }

    @Test
    public void ntripStatusDistinguishesRetryFromFatalFailure() {
        String retry = StatusText.ntripStatus(
                "Primary source", "caster.example", 2101, "RTK",
                "Retrying (transient failure)", 0);
        String fatal = StatusText.ntripStatus(
                "Primary source", "caster.example", 2101, "RTK", "Fatal failure", 0);

        assertTrue(retry, retry.contains("Retrying (transient failure)"));
        assertTrue(fatal, fatal.contains("Fatal failure"));
    }

    @Test
    public void iconLevels() {
        assertEquals(3, StatusText.iconLevel(4));
        assertEquals(2, StatusText.iconLevel(5));
        assertEquals(2, StatusText.iconLevel(2));
        assertEquals(1, StatusText.iconLevel(1));
    }
}
