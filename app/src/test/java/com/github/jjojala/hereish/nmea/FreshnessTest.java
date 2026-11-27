// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FreshnessTest {
    private long now;

    @Test
    public void staleUntilTouchedThenAgesOut() {
        Freshness f = new Freshness(() -> now, 5_000);
        assertTrue(f.isStale());
        assertEquals(-1, f.ageMs());

        now = 1_000;
        f.touch();
        now = 6_000;
        assertEquals(5_000, f.ageMs());
        assertFalse(f.isStale());
        assertFalse(f.isStale(5_000));
        assertTrue(f.isStale(5_001));
        now = 6_001;
        assertTrue(f.isStale());

        f.touch();
        assertFalse(f.isStale());
        f.reset();
        assertTrue(f.isStale());
    }

    @Test
    public void delayedEventsKeepTheirOriginalReceiptTime() {
        Freshness f = new Freshness(() -> now, 5_000);
        now = 6_001;
        f.touchAt(1_000);
        assertEquals(5_001, f.ageMs());
        assertTrue(f.isStale());
    }
}
