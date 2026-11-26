// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AppInfoTest {
    @Test
    public void addsVersionAndLicenseToDescription() {
        assertEquals("About Here-ish\n\nVersion 0.5.2\n\nGPL-3.0-or-later",
                AppInfo.descriptionWithVersion("About Here-ish", "0.5.2", "GPL-3.0-or-later"));
    }
}
