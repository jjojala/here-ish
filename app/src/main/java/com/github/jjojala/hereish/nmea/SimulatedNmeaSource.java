// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Emits a u-blox style set of sentences once per second for a receiver walking
 * north-east at a constant speed, starting near Helsinki. The fix type cycles
 * GNSS, DGNSS, RTK float, RTK fixed with matching accuracies, DOPs and used
 * satellites; satellites in view are reported for GPS, GLONASS, Galileo and BeiDou.
 * Signal strength cycles independently through poor to excellent and back.
 * Short no-fix periods leave the receiver connected while the last fix ages.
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

    /** Seconds each fix type lasts; the cycle is GNSS, DGNSS, RTK float, RTK fixed. */
    static final int PHASE_SECONDS = 30;
    private static final int[] QUALITIES = {1, 2, 5, 4};
    private static final double[] H_ACC = {2.5, 0.8, 0.3, 0.014};
    private static final double[] V_ACC = {4.0, 1.4, 0.5, 0.022};
    private static final double[] HDOP = {1.2, 0.9, 0.8, 0.6};
    private static final String[] TALKERS = {"GP", "GL", "GA", "GB"};
    private static final String[] GSA_SYSTEM_IDS = {"1", "2", "3", "4"};
    static final int SIGNAL_PHASE_SECONDS = 10;
    private static final int[] SIGNAL_OFFSETS = {-18, -10, -4, 2, 8, 2, -4, -10};
    static final int FIX_GAP_INTERVAL_SECONDS = 40;
    static final int FIX_GAP_START_SECOND = 20;
    static final int FIX_GAP_SECONDS = 7;

    // {constellation index, id, elevation, azimuth}
    private static final int[][] SATELLITES = {
        {0, 2, 62, 40}, {0, 5, 35, 110}, {0, 13, 20, 200}, {0, 15, 55, 280},
        {0, 20, 12, 320}, {0, 29, 70, 60},
        {1, 65, 45, 90}, {1, 66, 30, 150}, {1, 75, 15, 240}, {1, 81, 60, 330},
        {2, 4, 50, 20}, {2, 11, 25, 130}, {2, 19, 38, 220}, {2, 24, 8, 300},
        {3, 6, 65, 350}, {3, 9, 33, 70}, {3, 23, 22, 180}, {3, 28, 5, 260},
    };

    /** GGA fix quality simulated at the given second. */
    static int quality(int second) {
        int cycleSecond = second % FIX_GAP_INTERVAL_SECONDS;
        if (cycleSecond >= FIX_GAP_START_SECOND
                && cycleSecond < FIX_GAP_START_SECOND + FIX_GAP_SECONDS) {
            return 0;
        }
        return QUALITIES[(second / PHASE_SECONDS) % QUALITIES.length];
    }

    /**
     * The sentences of one epoch for the given second since the simulation start:
     * PUBX,00, GST, GSV (per constellation), GSA (per constellation), GGA and RMC.
     */
    static String[] sentences(int second) {
        double meters = SPEED_KNOTS * KNOTS_TO_MPS * second;
        double north = meters * Math.cos(Math.toRadians(COURSE_DEGREES));
        double east = meters * Math.sin(Math.toRadians(COURSE_DEGREES));
        double lat = START_LAT + north / 111_320.0;
        double lon = START_LON + east / (111_320.0 * Math.cos(Math.toRadians(START_LAT)));

        int phase = (second / PHASE_SECONDS) % QUALITIES.length;
        int quality = quality(second);
        boolean hasFix = quality != 0;
        boolean differential = hasFix && quality != 1;
        double wobble = 1.0 + 0.1 * Math.sin(second / 3.0);
        double hAcc = H_ACC[phase] * wobble;
        double vAcc = V_ACC[phase] * wobble;
        double hdop = HDOP[phase];
        double vdop = hdop * 1.4;
        double pdop = Math.hypot(hdop, vdop);
        String age = differential ? String.format(Locale.ROOT, "%.1f", 0.5 + (second % 4) * 0.5)
                : "";

        String time = String.format(Locale.ROOT, "12%02d%02d.00", (second / 60) % 60, second % 60);
        String la = nmeaCoordinate(lat, 2);
        String lo = nmeaCoordinate(lon, 3);

        // Higher fix types also use more constellations.
        int constellations = quality == 1 ? 2 : quality == 2 ? 3 : 4;
        int signalOffset = SIGNAL_OFFSETS[(second / SIGNAL_PHASE_SECONDS) % SIGNAL_OFFSETS.length];
        int used = 0;
        int[][] state = new int[SATELLITES.length][];
        for (int i = 0; i < SATELLITES.length; i++) {
            int[] sat = SATELLITES[i];
            int elevation = Math.max(0, Math.min(90,
                    sat[2] + (int) Math.round(10 * Math.sin(second / 100.0 + sat[1]))));
            int azimuth = (sat[3] + second / 10) % 360;
            int snr = elevation < 5 ? -1 : Math.max(1, Math.min(55,
                    22 + elevation * 2 / 5 + (sat[1] % 5) + signalOffset));
            boolean inUse = hasFix && snr >= 0 && elevation >= 10 && sat[0] < constellations;
            if (inUse) {
                used++;
            }
            state[i] = new int[] {elevation, azimuth, snr, inUse ? 1 : 0};
        }

        java.util.List<String> out = new java.util.ArrayList<>();
        if (hasFix) {
            out.add(wrap(String.format(Locale.ROOT,
                    "PUBX,00,%s,%s,N,%s,E,12.3,%s,%.3f,%.3f,%.1f,%.1f,0.0,%s,%.1f,%.1f,1.0,%d,0,0",
                    time, la, lo, differential ? "D3" : "G3", hAcc, vAcc,
                    SPEED_KNOTS * 1.852, COURSE_DEGREES, age, hdop, vdop, used)));
            double stdLatLon = hAcc / Math.sqrt(2);
            out.add(wrap(String.format(Locale.ROOT, "GNGST,%s,1.0,%.3f,%.3f,45.0,%.3f,%.3f,%.3f",
                    time, hAcc, hAcc / 2, stdLatLon, stdLatLon, vAcc)));
        }
        for (int c = 0; c < TALKERS.length; c++) {
            addGsv(out, c, state);
        }
        // Constellations not in use get an empty GSA, as real receivers send.
        for (int c = 0; c < TALKERS.length; c++) {
            addGsa(out, c, state, quality, pdop, hdop, vdop);
        }

        if (hasFix) {
            out.add(wrap(String.format(Locale.ROOT,
                    "GNGGA,%s,%s,N,%s,E,%d,%02d,%.1f,12.3,M,19.0,M,%s,%s", time, la, lo, quality,
                    used, hdop, age, differential ? "0000" : "")));
            out.add(wrap(String.format(Locale.ROOT,
                    "GNRMC,%s,A,%s,N,%s,E,%.1f,%.1f,010125,,,A", time, la, lo,
                    SPEED_KNOTS, COURSE_DEGREES)));
        } else {
            out.add(wrap(String.format(Locale.ROOT, "GNGGA,%s,,,,,0,00,,,,,,,,", time)));
            out.add(wrap(String.format(Locale.ROOT, "GNRMC,%s,V,,,,,,,010125,,,N", time)));
        }
        return out.toArray(new String[0]);
    }

    private static void addGsv(java.util.List<String> out, int constellation, int[][] state) {
        java.util.List<String> fields = new java.util.ArrayList<>();
        for (int i = 0; i < SATELLITES.length; i++) {
            if (SATELLITES[i][0] == constellation) {
                fields.add(String.format(Locale.ROOT, "%02d,%02d,%03d,%s", SATELLITES[i][1],
                        state[i][0], state[i][1], state[i][2] < 0 ? "" : "" + state[i][2]));
            }
        }
        int messages = (fields.size() + 3) / 4;
        for (int m = 0; m < messages; m++) {
            StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%sGSV,%d,%d,%02d",
                    TALKERS[constellation], messages, m + 1, fields.size()));
            for (int k = m * 4; k < Math.min(fields.size(), m * 4 + 4); k++) {
                sb.append(',').append(fields.get(k));
            }
            out.add(wrap(sb.toString()));
        }
    }

    private static void addGsa(java.util.List<String> out, int constellation, int[][] state,
                               int quality, double pdop, double hdop, double vdop) {
        StringBuilder sb = new StringBuilder(quality == 0 ? "GNGSA,A,1" : "GNGSA,A,3");
        int slots = 0;
        for (int i = 0; i < SATELLITES.length && slots < 12; i++) {
            if (SATELLITES[i][0] == constellation && state[i][3] == 1) {
                sb.append(String.format(Locale.ROOT, ",%02d", SATELLITES[i][1]));
                slots++;
            }
        }
        for (; slots < 12; slots++) {
            sb.append(',');
        }
        sb.append(String.format(Locale.ROOT, ",%.1f,%.1f,%.1f,%s", pdop, hdop, vdop,
                GSA_SYSTEM_IDS[constellation]));
        out.add(wrap(sb.toString()));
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
