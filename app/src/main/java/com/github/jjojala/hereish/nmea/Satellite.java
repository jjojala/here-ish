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
}
