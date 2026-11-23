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

    public GnssFix(double latitude, double longitude, double altitudeMeters,
                   double speedMetersPerSecond, double courseDegrees, double hdop,
                   int quality, int satellites, String utcTime) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitudeMeters = altitudeMeters;
        this.speedMetersPerSecond = speedMetersPerSecond;
        this.courseDegrees = courseDegrees;
        this.hdop = hdop;
        this.quality = quality;
        this.satellites = satellites;
        this.utcTime = utcTime;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%.6f, %.6f (q=%d, sats=%d, hdop=%.1f, %s)",
                latitude, longitude, quality, satellites, hdop, utcTime);
    }
}
