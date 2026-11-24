package com.github.jjojala.hereish.nmea;

/**
 * Stateful NMEA 0183 parser. Merges GGA (position, quality, altitude) and RMC
 * (position, speed, course) sentences from any talker into one {@link GnssFix}.
 */
public final class NmeaParser {
    private static final double KNOTS_TO_MPS = 0.514444;
    // GST/PUBX may arrive just after the GGA/RMC of the same epoch, so accept a small lag.
    private static final double MAX_ACCURACY_AGE_S = 3;

    private double latitude = Double.NaN;
    private double longitude = Double.NaN;
    private double altitude = Double.NaN;
    private double speed = Double.NaN;
    private double course = Double.NaN;
    private double hdop = Double.NaN;
    private int quality;
    private int satellites = -1;
    private String utcTime;
    private double pdop = Double.NaN;
    private double vdop = Double.NaN;
    private double diffAge = Double.NaN;
    // Accuracy estimates (GST, PUBX,00) and the UTC time they belong to.
    private double hAcc = Double.NaN;
    private double vAcc = Double.NaN;
    private double accTime = Double.NaN;
    private double fixTime = Double.NaN;
    // Completed GSV lists per talker and signal id, and ones being received.
    private final java.util.Map<String, java.util.List<Satellite>> viewComplete = new java.util.HashMap<>();
    private final java.util.Map<String, java.util.List<Satellite>> viewPending = new java.util.HashMap<>();
    // Satellites used per constellation ("constellation:id"), from the latest GSA of each.
    private final java.util.Map<String, java.util.Set<Integer>> usedByConstellation = new java.util.HashMap<>();

    /**
     * Feeds one sentence.
     *
     * @return the updated fix, or null if the sentence was invalid, unsupported,
     *         or carried no valid position.
     */
    public GnssFix feed(String sentence) {
        if (!isValid(sentence)) {
            return null;
        }
        String[] f = sentence.substring(1, sentence.lastIndexOf('*')).split(",", -1);
        boolean updated;
        if (f[0].equals("PUBX")) {
            pubx(f);
            return null;
        }
        if (f[0].length() != 5) {
            return null;
        }
        switch (f[0].substring(2)) {
            case "GGA":
                updated = gga(f);
                break;
            case "RMC":
                updated = rmc(f);
                break;
            case "GST":
                gst(f);
                return null;
            case "GSA":
                gsa(f);
                return null;
            case "GSV":
                gsv(f);
                return null;
            default:
                return null;
        }
        if (!updated) {
            return null;
        }
        boolean accFresh = !Double.isNaN(accTime) && !Double.isNaN(fixTime)
                && timeDifference(accTime, fixTime) <= MAX_ACCURACY_AGE_S;
        return new GnssFix(latitude, longitude, altitude, speed, course, hdop,
                quality, satellites, utcTime, pdop, vdop,
                accFresh ? hAcc : Double.NaN, accFresh ? vAcc : Double.NaN, diffAge,
                satellitesInView());
    }

    /** Returns true if the sentence has the form $...*HH and the checksum matches. */
    public static boolean isValid(String sentence) {
        if (sentence == null) {
            return false;
        }
        int star = sentence.lastIndexOf('*');
        if (sentence.isEmpty() || sentence.charAt(0) != '$' || star < 0
                || sentence.length() < star + 3) {
            return false;
        }
        try {
            int expected = Integer.parseInt(sentence.substring(star + 1, star + 3), 16);
            return checksum(sentence.substring(1, star)) == expected;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** XOR of all characters of the sentence body (between '$' and '*'). */
    public static int checksum(String body) {
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            sum ^= body.charAt(i);
        }
        return sum;
    }

    // $--GGA,time,lat,N/S,lon,E/W,quality,sats,hdop,alt,M,...
    private boolean gga(String[] f) {
        if (f.length < 10) {
            return false;
        }
        quality = (int) number(f[6], 0);
        satellites = (int) number(f[7], -1);
        hdop = number(f[8], Double.NaN);
        altitude = number(f[9], Double.NaN);
        utcTime = time(f[1]);
        fixTime = seconds(f[1]);
        if (f.length > 13) {
            diffAge = number(f[13], diffAge);
        }
        return quality != 0 && position(f[2], f[3], f[4], f[5]);
    }

    // $--RMC,time,status,lat,N/S,lon,E/W,speed(kn),course,date,...
    private boolean rmc(String[] f) {
        if (f.length < 9 || !f[2].equals("A")) {
            return false;
        }
        utcTime = time(f[1]);
        fixTime = seconds(f[1]);
        speed = number(f[7], Double.NaN) * KNOTS_TO_MPS;
        course = number(f[8], Double.NaN);
        return position(f[3], f[4], f[5], f[6]);
    }

    // $--GST,time,rmsRange,stdMajor,stdMinor,orient,stdLat,stdLon,stdAlt
    private void gst(String[] f) {
        if (f.length < 9) {
            return;
        }
        double lat = number(f[6], Double.NaN);
        double lon = number(f[7], Double.NaN);
        double alt = number(f[8], Double.NaN);
        accTime = seconds(f[1]);
        hAcc = Math.sqrt(lat * lat + lon * lon); // NaN if either is missing
        vAcc = alt;
    }

    // $--GSA,mode,fixType,sv x12,pdop,hdop,vdop[,systemId]
    private void gsa(String[] f) {
        if (f.length < 18) {
            return;
        }
        String constellation = f.length > 18 ? Satellite.constellationOfSystemId(f[18]) : null;
        if (constellation == null) {
            constellation = Satellite.constellationOfTalker(f[0].substring(0, 2));
        }
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (int i = 3; i < 15; i++) {
            int id = (int) number(f[i], -1);
            if (id >= 0) {
                used.add(id);
            }
        }
        // Without a constellation (GN talker, no system id) the ids are matched alone.
        usedByConstellation.put(constellation == null ? "" : constellation, used);
        pdop = number(f[15], Double.NaN);
        vdop = number(f[17], Double.NaN);
        if (Double.isNaN(hdop)) {
            hdop = number(f[16], Double.NaN);
        }
    }

    // $--GSV,total,number,inView,(id,elevation,azimuth,snr)x1-4[,signalId]
    private void gsv(String[] f) {
        String constellation = Satellite.constellationOfTalker(f[0].substring(0, 2));
        if (constellation == null || f.length < 4) {
            return;
        }
        int total = (int) number(f[1], 0);
        int number = (int) number(f[2], 0);
        boolean hasSignal = (f.length - 4) % 4 == 1;
        String key = f[0].substring(0, 2) + "/" + (hasSignal ? f[f.length - 1] : "");
        java.util.List<Satellite> pending = viewPending.get(key);
        if (number == 1 || pending == null) {
            pending = new java.util.ArrayList<>();
            viewPending.put(key, pending);
        }
        for (int i = 4; i + 3 < f.length; i += 4) {
            int id = (int) number(f[i], -1);
            if (id >= 0) {
                pending.add(new Satellite(constellation, id, (int) number(f[i + 1], -1),
                        (int) number(f[i + 2], -1), (int) number(f[i + 3], -1), false));
            }
        }
        if (number == total) {
            viewComplete.put(key, pending);
            viewPending.remove(key);
        }
    }

    private java.util.List<Satellite> satellitesInView() {
        // The same satellite may be reported once per signal band; keep the strongest.
        java.util.Map<String, Satellite> merged = new java.util.TreeMap<>();
        for (java.util.List<Satellite> list : viewComplete.values()) {
            for (Satellite s : list) {
                String key = String.format(java.util.Locale.ROOT, "%s:%03d", s.constellation, s.id);
                Satellite old = merged.get(key);
                if (old == null || s.snr > old.snr) {
                    merged.put(key, s);
                }
            }
        }
        java.util.List<Satellite> result = new java.util.ArrayList<>();
        for (Satellite s : merged.values()) {
            java.util.Set<Integer> used = usedByConstellation.get(s.constellation);
            java.util.Set<Integer> anyUsed = usedByConstellation.get("");
            boolean isUsed = (used != null && used.contains(s.id))
                    || (anyUsed != null && anyUsed.contains(s.id));
            result.add(new Satellite(s.constellation, s.id, s.elevation, s.azimuth, s.snr, isUsed));
        }
        return result;
    }

    // u-blox $PUBX,00,time,lat,NS,lon,EW,altRef,navStat,hAcc,vAcc,SOG,COG,vVel,diffAge,
    //                HDOP,VDOP,TDOP,numSvs,reserved,DR
    private void pubx(String[] f) {
        if (f.length < 18 || !f[1].equals("00")) {
            return;
        }
        accTime = seconds(f[2]);
        hAcc = number(f[9], Double.NaN);
        vAcc = number(f[10], Double.NaN);
        diffAge = number(f[14], diffAge);
        vdop = number(f[16], vdop);
    }

    private boolean position(String lat, String ns, String lon, String ew) {
        double la = degrees(lat, 2);
        double lo = degrees(lon, 3);
        if (Double.isNaN(la) || Double.isNaN(lo)) {
            return false;
        }
        latitude = ns.equals("S") ? -la : la;
        longitude = ew.equals("W") ? -lo : lo;
        return true;
    }

    // ddmm.mmmm / dddmm.mmmm to decimal degrees
    private static double degrees(String value, int degreeDigits) {
        if (value.length() <= degreeDigits) {
            return Double.NaN;
        }
        try {
            double deg = Double.parseDouble(value.substring(0, degreeDigits));
            double min = Double.parseDouble(value.substring(degreeDigits));
            return deg + min / 60.0;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** UTC seconds of the day from hhmmss[.ss]; NaN if unknown. */
    private static double seconds(String value) {
        if (value.length() < 6) {
            return Double.NaN;
        }
        try {
            return Integer.parseInt(value.substring(0, 2)) * 3600
                    + Integer.parseInt(value.substring(2, 4)) * 60
                    + Double.parseDouble(value.substring(4));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static double timeDifference(double a, double b) {
        double d = Math.abs(a - b);
        return Math.min(d, 86400 - d); // across midnight
    }

    private static String time(String value) {
        return value.length() < 6 ? null
                : value.substring(0, 2) + ":" + value.substring(2, 4) + ":" + value.substring(4, 6);
    }

    private static double number(String value, double fallback) {
        try {
            return value.isEmpty() ? fallback : Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
