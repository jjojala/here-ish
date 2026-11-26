// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.util.Locale;

/** Compact fix descriptions for the status notification. */
public final class StatusText {
    private StatusText() { }

    /** E.g. "RTK fixed · ±0.014 m · 24 satellites in fix". */
    public static String summary(GnssFix fix) {
        StringBuilder sb = new StringBuilder(fix.qualityName());
        if (!Double.isNaN(fix.hAccMeters)) {
            sb.append(String.format(Locale.ROOT, " · ±%.3f m", fix.hAccMeters));
        } else if (!Double.isNaN(fix.hdop)) {
            sb.append(String.format(Locale.ROOT, " · HDOP %.1f", fix.hdop));
        }
        sb.append(" · ").append(fix.satellites).append(" satellites in fix");
        return sb.toString();
    }

    public static String summary(GnssFix fix, long ageSeconds, boolean stale) {
        return (fix == null ? "No fix" : summary(fix)) + " · " + fixAge(ageSeconds, stale);
    }

    public static String fixAge(long ageSeconds, boolean stale) {
        if (ageSeconds < 0) {
            return "No fix yet";
        }
        return stale ? "STALE — last fix " + ageSeconds + " s ago"
                : "Fix age " + ageSeconds + " s";
    }

    public static String receiverStatus(String transport, String state) {
        return "GNSS transport: " + transport + " · " + state;
    }

    public static String ntripStatus(String tier, String caster, int port, String mountpoint,
                                     String state, long bytes) {
        return String.format(Locale.ROOT, "NTRIP: %s · %s:%d/%s · %s · %d bytes received",
                tier, caster, port, mountpoint, state, bytes);
    }

    public static String appVersion(String version) {
        return "Version " + version;
    }

    /** Multi-line detail; ntrip may be null when NTRIP is off. */
    public static String details(GnssFix fix, String ntrip) {
        StringBuilder sb = new StringBuilder(summary(fix));
        sb.append('\n').append(String.format(Locale.ROOT, "hAcc %s, vAcc %s, HDOP %s",
                metres(fix.hAccMeters), metres(fix.vAccMeters), metres(fix.hdop)));
        if (!fix.satellitesInView.isEmpty()) {
            int level = Satellite.signalLevel(fix.satellitesInView);
            sb.append('\n').append(Satellite.summary(fix.satellitesInView))
                    .append(" · signal ").append(level).append("/5");
        }
        sb.append('\n').append(ntrip == null ? "NTRIP off" : ntrip);
        return sb.toString();
    }

    public static String diagnostics(GnssFix fix, long ageSeconds, boolean stale,
                                     String receiver, String ntrip, String version) {
        StringBuilder sb = new StringBuilder(summary(fix, ageSeconds, stale));
        if (fix != null) {
            sb.append('\n').append(String.format(Locale.ROOT, "hAcc %s, vAcc %s, HDOP %s",
                    metres(fix.hAccMeters), metres(fix.vAccMeters), metres(fix.hdop)));
            if (!fix.satellitesInView.isEmpty()) {
                int level = Satellite.signalLevel(fix.satellitesInView);
                sb.append('\n').append(Satellite.summary(fix.satellitesInView))
                        .append(" · signal ").append(level).append("/5");
            }
        }
        sb.append('\n').append(receiver)
                .append('\n').append(ntrip == null ? "NTRIP off" : ntrip)
                .append('\n').append(appVersion(version));
        return sb.toString();
    }

    /** 0 lost/none, 1 GNSS/other, 2 DGNSS/float, 3 RTK fixed. */
    public static int iconLevel(int quality) {
        switch (quality) {
            case 4: return 3;
            case 5:
            case 2: return 2;
            default: return 1;
        }
    }

    private static String metres(double v) {
        return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.3f", v);
    }
}
