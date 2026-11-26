// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MountpointHealthTest {
    @Test
    public void failureAppliesCooldownAndBackoff() {
        MountpointHealth health = new MountpointHealth();
        health.recordFailure(10_000, 30_000);
        assertTrue(health.isCooledDown(39_999));
        assertFalse(health.isCooledDown(40_001));
        health.recordFailure(40_001, 30_000);
        assertTrue(health.cooldownUntilMs() >= 100_001);
    }

    @Test
    public void successClearsCooldownAndImprovesRank() {
        MountpointHealth health = new MountpointHealth();
        health.recordFailure(10_000, 30_000);
        assertTrue(health.rankingPenalty(20_000) > 0);
        health.recordSuccess(50_000);
        assertFalse(health.isCooledDown(50_000));
        assertTrue(health.rankingPenalty(50_000) < 0);
    }

    @Test
    public void repeatedFailureBackoffIsCapped() {
        MountpointHealth health = new MountpointHealth();
        for (int i = 0; i < 10; i++) {
            health.recordFailure(100_000 * i, 30_000);
        }
        assertTrue(health.cooldownUntilMs() > 900_000);
    }
}
