// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

/** One STR entry of a caster's sourcetable. Unknown numeric values are NaN. */
public final class Mountpoint {
    public final String name;
    public final String format;
    public final boolean carrierPhase;
    public final String navSystem;
    public final double latitude;
    public final double longitude;
    /** The stream expects the rover's GGA position (VRS / nearest-base). */
    public final boolean needsPosition;
    /** Data is a network solution (VRS) and not from a single base. */
    public final boolean network;
    public final boolean requiresAuth;
    public final boolean fee;

    public Mountpoint(String name, String format, boolean carrierPhase, String navSystem,
                      double latitude, double longitude, boolean needsPosition,
                      boolean network, boolean requiresAuth, boolean fee) {
        this.name = name;
        this.format = format;
        this.carrierPhase = carrierPhase;
        this.navSystem = navSystem;
        this.latitude = latitude;
        this.longitude = longitude;
        this.needsPosition = needsPosition;
        this.network = network;
        this.requiresAuth = requiresAuth;
        this.fee = fee;
    }

    public boolean isRtcm3() {
        String f = format.toUpperCase(java.util.Locale.ROOT).replace(" ", "");
        return f.startsWith("RTCM3") || f.startsWith("RTCM_3");
    }
}
