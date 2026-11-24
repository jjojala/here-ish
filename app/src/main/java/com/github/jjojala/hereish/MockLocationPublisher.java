package com.github.jjojala.hereish;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.SystemClock;

import com.github.jjojala.hereish.nmea.GnssFix;

/** Publishes fixes to Android as mock GPS locations. */
final class MockLocationPublisher {
    private static final String PROVIDER = LocationManager.GPS_PROVIDER;
    // Rough conversion from HDOP to meters when the receiver gives no accuracy.
    private static final float METERS_PER_HDOP = 3f;
    private static final float DEFAULT_ACCURACY_METERS = 5f;
    // Android treats 0 as "unknown"; RTK fixed can report sub-centimetre values.
    private static final float MIN_ACCURACY_METERS = 0.001f;

    private final LocationManager manager;
    private boolean active;
    private boolean available = true;

    MockLocationPublisher(Context context) {
        manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    /**
     * Registers the test provider.
     *
     * @return false if the app is not selected as the mock location app
     *         (Developer options) or the provider can't be set up.
     */
    // Criteria.ACCURACY_FINE has the same value as ProviderProperties.ACCURACY_FINE (API 31+)
    @SuppressWarnings("deprecation")
    @SuppressLint("WrongConstant")
    boolean start() {
        try {
            try {
                manager.removeTestProvider(PROVIDER); // leftover from an earlier crash
            } catch (IllegalArgumentException ignored) {
                // no such test provider
            }
            manager.addTestProvider(PROVIDER, false, false, false, false,
                    true, true, true, Criteria.POWER_LOW, Criteria.ACCURACY_FINE);
            manager.setTestProviderEnabled(PROVIDER, true);
            available = true;
            active = true;
        } catch (SecurityException | IllegalArgumentException e) {
            active = false;
        }
        return active;
    }

    boolean isActive() {
        return active;
    }

    /**
     * Marks the provider (un)available. While the fix is stale it is disabled, so
     * apps don't keep trusting the last published position.
     */
    void setAvailable(boolean available) {
        if (!active || available == this.available) {
            return;
        }
        try {
            manager.setTestProviderEnabled(PROVIDER, available);
            this.available = available;
        } catch (SecurityException | IllegalArgumentException e) {
            active = false;
        }
    }

    void publish(GnssFix fix) {
        if (!active) {
            return;
        }
        setAvailable(true);
        Location location = new Location(PROVIDER);
        location.setLatitude(fix.latitude);
        location.setLongitude(fix.longitude);
        if (!Double.isNaN(fix.altitudeMeters)) {
            location.setAltitude(fix.altitudeMeters);
        }
        if (!Double.isNaN(fix.speedMetersPerSecond)) {
            location.setSpeed((float) fix.speedMetersPerSecond);
        }
        if (!Double.isNaN(fix.courseDegrees)) {
            location.setBearing((float) fix.courseDegrees);
        }
        // The receiver's own estimate if it gives one (GST/PUBX), else a rough HDOP guess.
        float accuracy = !Double.isNaN(fix.hAccMeters) ? (float) fix.hAccMeters
                : Double.isNaN(fix.hdop) ? DEFAULT_ACCURACY_METERS
                : (float) (fix.hdop * METERS_PER_HDOP);
        location.setAccuracy(Math.max(accuracy, MIN_ACCURACY_METERS));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !Double.isNaN(fix.vAccMeters)) {
            location.setVerticalAccuracyMeters((float) fix.vAccMeters);
        }
        // Device clock, not NMEA time: consumers reject fixes that look stale.
        location.setTime(System.currentTimeMillis());
        location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        try {
            manager.setTestProviderLocation(PROVIDER, location);
        } catch (SecurityException | IllegalArgumentException e) {
            active = false; // mock app selection was revoked or the provider vanished
        }
    }

    void stop() {
        if (!active) {
            return;
        }
        active = false;
        try {
            manager.removeTestProvider(PROVIDER);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // already gone
        }
    }
}
