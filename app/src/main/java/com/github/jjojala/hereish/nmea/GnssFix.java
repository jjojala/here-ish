// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.util.Locale;

/** Immutable snapshot of the latest position. Unknown values are NaN (or -1 for ints). */
public final class GnssFix {
    public final double latitude;
    public final double longitude;
    public final double altitudeMeters;
    public final double speedMetersPerSecond;
    public final double courseDegrees;
    public final double hdop;
    /** GGA fix quality: 0 = invalid, 1 = GPS, 2 = DGPS, 4 = RTK fixed, 5 = RTK float. */
    public final int quality;
    public final int satellites;
    /** UTC time of day as HH:MM:SS, or null when unknown. */
    public final String utcTime;
    public final double pdop;
    public final double vdop;
    /** Receiver's horizontal accuracy estimate (1 sigma, metres) from GST or PUBX,00; else NaN. */
    public final double hAccMeters;
    /** Receiver's vertical accuracy estimate (1 sigma, metres) from GST or PUBX,00; else NaN. */
    public final double vAccMeters;
    /** Age of the differential corrections in seconds; NaN if unknown. */
    public final double diffAgeSeconds;
    /** Satellites in view (empty if the receiver sends no GSV), sorted by constellation and id. */
    public final java.util.List<Satellite> satellitesInView;

    public GnssFix(double latitude, double longitude, double altitudeMeters,
                   double speedMetersPerSecond, double courseDegrees, double hdop,
                   int quality, int satellites, String utcTime) {
        this(latitude, longitude, altitudeMeters, speedMetersPerSecond, courseDegrees, hdop,
                quality, satellites, utcTime, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN);
    }

    public GnssFix(double latitude, double longitude, double altitudeMeters,
                   double speedMetersPerSecond, double courseDegrees, double hdop,
                   int quality, int satellites, String utcTime, double pdop, double vdop,
                   double hAccMeters, double vAccMeters, double diffAgeSeconds) {
        this(latitude, longitude, altitudeMeters, speedMetersPerSecond, courseDegrees, hdop,
                quality, satellites, utcTime, pdop, vdop, hAccMeters, vAccMeters,
                diffAgeSeconds, java.util.Collections.<Satellite>emptyList());
    }

    public GnssFix(double latitude, double longitude, double altitudeMeters,
                   double speedMetersPerSecond, double courseDegrees, double hdop,
                   int quality, int satellites, String utcTime, double pdop, double vdop,
                   double hAccMeters, double vAccMeters, double diffAgeSeconds,
                   java.util.List<Satellite> satellitesInView) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitudeMeters = altitudeMeters;
        this.speedMetersPerSecond = speedMetersPerSecond;
        this.courseDegrees = courseDegrees;
        this.hdop = hdop;
        this.quality = quality;
        this.satellites = satellites;
        this.utcTime = utcTime;
        this.pdop = pdop;
        this.vdop = vdop;
        this.hAccMeters = hAccMeters;
        this.vAccMeters = vAccMeters;
        this.diffAgeSeconds = diffAgeSeconds;
        this.satellitesInView = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(satellitesInView));
    }

    /** Short name of the GGA fix quality. */
    public String qualityName() {
        switch (quality) {
            case 0: return "No fix";
            case 1: return "GNSS";
            case 2: return "DGNSS";
            case 4: return "RTK fixed";
            case 5: return "RTK float";
            case 6: return "Dead reckoning";
            default: return "Quality " + quality;
        }
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%.6f, %.6f (q=%d, sats=%d, hdop=%.1f, %s)",
                latitude, longitude, quality, satellites, hdop, utcTime);
    }
}
