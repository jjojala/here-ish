package com.github.jjojala.hereish.nmea;

/**
 * Stateful NMEA 0183 parser. Merges GGA (position, quality, altitude) and RMC
 * (position, speed, course) sentences from any talker into one {@link GnssFix}.
 */
public final class NmeaParser {
    private static final double KNOTS_TO_MPS = 0.514444;

    private double latitude = Double.NaN;
    private double longitude = Double.NaN;
    private double altitude = Double.NaN;
    private double speed = Double.NaN;
    private double course = Double.NaN;
    private double hdop = Double.NaN;
    private int quality;
    private int satellites = -1;
    private String utcTime;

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
        if (f[0].length() != 5) {
            return null;
        }
        boolean updated;
        switch (f[0].substring(2)) {
            case "GGA":
                updated = gga(f);
                break;
            case "RMC":
                updated = rmc(f);
                break;
            default:
                return null;
        }
        if (!updated) {
            return null;
        }
        return new GnssFix(latitude, longitude, altitude, speed, course, hdop,
                quality, satellites, utcTime);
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
        return quality != 0 && position(f[2], f[3], f[4], f[5]);
    }

    // $--RMC,time,status,lat,N/S,lon,E/W,speed(kn),course,date,...
    private boolean rmc(String[] f) {
        if (f.length < 9 || !f[2].equals("A")) {
            return false;
        }
        utcTime = time(f[1]);
        speed = number(f[7], Double.NaN) * KNOTS_TO_MPS;
        course = number(f[8], Double.NaN);
        return position(f[3], f[4], f[5], f[6]);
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
