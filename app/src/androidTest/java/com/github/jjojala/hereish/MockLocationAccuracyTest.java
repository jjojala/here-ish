// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.location.Location;
import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.github.jjojala.hereish.nmea.GnssFix;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MockLocationAccuracyTest {
    private static GnssFix fix(int quality, double hAcc, double vAcc, double hdop) {
        return new GnssFix(60, 25, 10, 0, 0, hdop, quality, 10, "120000",
                Double.NaN, Double.NaN, hAcc, vAcc, Double.NaN);
    }

    @Test
    public void androidLocationContainsReceiverAccuracyForEachFixType() {
        for (int quality : new int[] {1, 2, 4, 5}) {
            Location location = MockLocationPublisher.locationFor(fix(quality, 0.02, 0.04, 1));
            assertTrue(location.hasAccuracy());
            assertEquals(0.02f, location.getAccuracy(), 0f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                assertTrue(location.hasVerticalAccuracy());
                assertEquals(0.04f, location.getVerticalAccuracyMeters(), 0f);
            }
        }
    }

    @Test
    public void invalidVerticalAccuracyIsOmittedAndHdopIsBounded() {
        Location location = MockLocationPublisher.locationFor(
                fix(1, Double.NaN, Double.POSITIVE_INFINITY, 1000));
        assertEquals(100f, location.getAccuracy(), 0f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertFalse(location.hasVerticalAccuracy());
        }
    }
}
