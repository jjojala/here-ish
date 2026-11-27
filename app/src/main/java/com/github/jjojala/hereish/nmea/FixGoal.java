// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

/** Expected minimum GGA fix quality for a caster, not an accuracy guarantee. */
public enum FixGoal {
    GNSS("GNSS"),
    DGNSS("DGNSS"),
    RTK_FLOAT("RTK float"),
    RTK_FIXED("RTK fixed");

    public final String label;

    FixGoal(String label) {
        this.label = label;
    }

    public boolean meets(int quality) {
        int rank;
        switch (quality) {
            case 1: rank = 1; break;
            case 2: rank = 2; break;
            case 5: rank = 3; break;
            case 4: rank = 4; break;
            default: rank = 0;
        }
        return rank >= ordinal() + 1;
    }
}
