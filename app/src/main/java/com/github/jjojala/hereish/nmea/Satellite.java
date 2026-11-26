// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.util.List;
import java.util.Locale;

/** One satellite in view, from GSV, with its use in the solution from GSA. */
public final class Satellite {
    public final String constellation;
    public final int id;
    /** Elevation in degrees, or -1 if unknown. */
    public final int elevation;
    /** Azimuth in degrees, or -1 if unknown. */
    public final int azimuth;
    /** Signal strength in dB-Hz, or -1 if not tracked. */
    public final int snr;
    public final boolean used;

    public Satellite(String constellation, int id, int elevation, int azimuth, int snr,
                     boolean used) {
        this.constellation = constellation;
        this.id = id;
        this.elevation = elevation;
        this.azimuth = azimuth;
        this.snr = snr;
        this.used = used;
    }

    /** Constellation name for a NMEA talker id, or null if it is not a single constellation. */
    static String constellationOfTalker(String talker) {
        switch (talker) {
            case "GP": return "GPS";
            case "GL": return "GLONASS";
            case "GA": return "Galileo";
            case "GB":
            case "BD": return "BeiDou";
            case "GQ": return "QZSS";
            default: return null;
        }
    }

    /** NMEA 4.10 GSA system id to constellation name, or null. */
    static String constellationOfSystemId(String systemId) {
        switch (systemId) {
            case "1": return "GPS";
            case "2": return "GLONASS";
            case "3": return "Galileo";
            case "4": return "BeiDou";
            case "5": return "QZSS";
            default: return null;
        }
    }

    /** E.g. "GPS 5/6, GLONASS 3/4" (used/in view), in order of first appearance. */
    public static String summary(List<Satellite> satellites) {
        java.util.Map<String, int[]> counts = new java.util.LinkedHashMap<>();
        for (Satellite s : satellites) {
            int[] c = counts.get(s.constellation);
            if (c == null) {
                c = new int[2];
                counts.put(s.constellation, c);
            }
            c[1]++;
            if (s.used) {
                c[0]++;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, int[]> e : counts.entrySet()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(String.format(Locale.ROOT, "%s %d/%d", e.getKey(), e.getValue()[0],
                    e.getValue()[1]));
        }
        return sb.toString();
    }

    /** Mean SNR (dB-Hz) of the used satellites that are tracked; NaN if there are none. */
    public static double averageUsedSnr(List<Satellite> satellites) {
        double sum = 0;
        int n = 0;
        for (Satellite s : satellites) {
            if (s.used && s.snr > 0) {
                sum += s.snr;
                n++;
            }
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    /** Overall signal quality of the used satellites: 0 (none) to 5 (excellent). */
    public static int signalLevel(List<Satellite> satellites) {
        double avg = averageUsedSnr(satellites);
        if (Double.isNaN(avg)) {
            return 0;
        }
        return avg < 25 ? 1 : avg < 32 ? 2 : avg < 38 ? 3 : avg < 43 ? 4 : 5;
    }
}
