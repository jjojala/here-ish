// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.github.jjojala.hereish.nmea.GnssFix;

import org.junit.Test;

public class LocationAccuracyTest {
    private static GnssFix fix(int quality, double hAcc, double hdop) {
        return new GnssFix(60, 25, 0, 0, 0, hdop, quality, 10, "120000",
                Double.NaN, Double.NaN, hAcc, Double.NaN, Double.NaN);
    }

    @Test
    public void receiverAccuracyIsPreferredForEveryFixQuality() {
        for (int quality : new int[] {1, 2, 4, 5}) {
            assertEquals(0.02f, LocationAccuracy.horizontal(fix(quality, 0.02, 2)), 0f);
        }
        assertEquals(0.001f, LocationAccuracy.horizontal(fix(4, 0.00001, 2)), 0f);
    }

    @Test
    public void invalidReceiverValuesUseBoundedHdopOrDefault() {
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, -1, 0, Double.MAX_VALUE}) {
            assertFalse(LocationAccuracy.valid(invalid));
            assertEquals(6f, LocationAccuracy.horizontal(fix(1, invalid, 2)), 0f);
            assertEquals(5f, LocationAccuracy.horizontal(fix(1, invalid, invalid)), 0f);
        }
        assertEquals(100f, LocationAccuracy.horizontal(fix(1, Double.NaN, 1000)), 0f);
        assertEquals(0.001f, LocationAccuracy.horizontal(fix(1, Double.NaN, 0.00001)), 0f);
        assertTrue(LocationAccuracy.valid(0.02));
        assertEquals(0.001f, LocationAccuracy.vertical(0.00001), 0f);
    }
}
