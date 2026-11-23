package com.github.jjojala.hereish.nmea;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Emits a GGA and an RMC sentence once per second for a receiver walking
 * north-east at a constant speed, starting near Helsinki.
 */
public final class SimulatedNmeaSource implements NmeaSource {
    private static final double START_LAT = 60.1699;
    private static final double START_LON = 24.9384;
    private static final double SPEED_KNOTS = 3.0;
    private static final double COURSE_DEGREES = 45.0;
    private static final double KNOTS_TO_MPS = 0.514444;

    private ScheduledExecutorService executor;

    @Override
    public synchronized void start(Listener listener) {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor();
        int[] second = {0};
        executor.scheduleAtFixedRate(() -> {
            for (String s : sentences(second[0]++)) {
                listener.onSentence(s);
            }
        }, 0, 1, TimeUnit.SECONDS);
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    /** The GGA and RMC sentences for the given second since the simulation start. */
    static String[] sentences(int second) {
        double meters = SPEED_KNOTS * KNOTS_TO_MPS * second;
        double north = meters * Math.cos(Math.toRadians(COURSE_DEGREES));
        double east = meters * Math.sin(Math.toRadians(COURSE_DEGREES));
        double lat = START_LAT + north / 111_320.0;
        double lon = START_LON + east / (111_320.0 * Math.cos(Math.toRadians(START_LAT)));

        String time = String.format(Locale.ROOT, "12%02d%02d.00", (second / 60) % 60, second % 60);
        String la = nmeaCoordinate(lat, 2);
        String lo = nmeaCoordinate(lon, 3);

        String gga = String.format(Locale.ROOT,
                "GPGGA,%s,%s,N,%s,E,1,08,0.9,12.3,M,19.0,M,,", time, la, lo);
        String rmc = String.format(Locale.ROOT,
                "GPRMC,%s,A,%s,N,%s,E,%.1f,%.1f,010125,,,A", time, la, lo,
                SPEED_KNOTS, COURSE_DEGREES);
        return new String[] {wrap(gga), wrap(rmc)};
    }

    private static String nmeaCoordinate(double degrees, int degreeDigits) {
        int deg = (int) degrees;
        double min = (degrees - deg) * 60.0;
        return String.format(Locale.ROOT, "%0" + degreeDigits + "d%07.4f", deg, min);
    }

    private static String wrap(String body) {
        return String.format(Locale.ROOT, "$%s*%02X", body, NmeaParser.checksum(body));
    }
}
