// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.util.ArrayList;
import java.util.List;

/** Parses the STR lines of an NTRIP sourcetable; other record types are ignored. */
public final class SourcetableParser {
    private SourcetableParser() {
    }

    public static List<Mountpoint> parse(String sourcetable) {
        List<Mountpoint> result = new ArrayList<>();
        for (String line : sourcetable.split("\\r?\\n")) {
            Mountpoint m = parseLine(line.trim());
            if (m != null) {
                result.add(m);
            }
        }
        return result;
    }

    /** Returns null for non-STR lines and for malformed STR lines. */
    static Mountpoint parseLine(String line) {
        if (!line.startsWith("STR;")) {
            return null;
        }
        String[] f = line.split(";", -1);
        if (f.length < 16 || f[1].isEmpty()) {
            return null;
        }
        return new Mountpoint(f[1], f[3], !f[5].isEmpty() && !f[5].equals("0"), f[6],
                number(f[9]), number(f[10]), f[11].equals("1"), f[12].equals("1"),
                f[15].equals("B") || f[15].equals("D"),
                f.length > 16 && f[16].equals("Y"));
    }

    private static double number(String value) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
