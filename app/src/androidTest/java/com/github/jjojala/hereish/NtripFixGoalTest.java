// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.github.jjojala.hereish.nmea.FixGoal;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class NtripFixGoalTest {
    @Test
    public void goalsHaveIndependentDefaultsAndPersist() {
        Context base = ApplicationProvider.getApplicationContext();
        Context isolated = new ContextWrapper(base) {
            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("test_fix_goals", mode);
            }
        };
        SharedPreferences prefs = isolated.getSharedPreferences("ntrip", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        try {
            NtripSettings settings = new NtripSettings(isolated);
            assertEquals(FixGoal.RTK_FLOAT, settings.fixGoal(false));
            assertEquals(FixGoal.DGNSS, settings.fixGoal(true));
            settings.saveFixGoals(FixGoal.RTK_FIXED, FixGoal.GNSS);
            NtripSettings reloaded = new NtripSettings(isolated);
            assertEquals(FixGoal.RTK_FIXED, reloaded.fixGoal(false));
            assertEquals(FixGoal.GNSS, reloaded.fixGoal(true));
        } finally {
            prefs.edit().clear().commit();
        }
    }
}
