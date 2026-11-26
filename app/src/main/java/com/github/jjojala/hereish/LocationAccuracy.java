// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import com.github.jjojala.hereish.nmea.GnssFix;

final class LocationAccuracy {
    private static final float MIN_METERS = 0.001f;
    private static final float MAX_HDOP_METERS = 100f;
    private static final float DEFAULT_METERS = 5f;

    static float horizontal(GnssFix fix) {
        if (valid(fix.hAccMeters)) {
            return (float) Math.max(fix.hAccMeters, MIN_METERS);
        }
        if (valid(fix.hdop)) {
            return (float) Math.max(MIN_METERS, Math.min(MAX_HDOP_METERS, fix.hdop * 3));
        }
        return DEFAULT_METERS;
    }

    static boolean valid(double meters) {
        return Double.isFinite(meters) && meters > 0 && meters <= Float.MAX_VALUE;
    }

    static float vertical(double meters) {
        return (float) Math.max(meters, MIN_METERS);
    }
}
