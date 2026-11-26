// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.WindowManager;
import android.widget.EditText;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.ActivityTestRule;
import androidx.test.platform.app.InstrumentationRegistry;

import com.github.jjojala.hereish.ntrip.NtripConfig;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class CredentialStoreTest {
    @Rule
    public final ActivityTestRule<SettingsActivity> activity =
            new ActivityTestRule<>(SettingsActivity.class, false, false);

    private SharedPreferences prefs;
    private NtripSettings settings;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        prefs = context.getSharedPreferences("ntrip", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        settings = new NtripSettings(context);
    }

    @After
    public void tearDown() {
        prefs.edit().clear().commit();
    }

    @Test
    public void migratesAndSeparatelyUpdatesBothCredentialPairs() {
        prefs.edit().putString("user", "primary-user").putString("password", "primary-secret")
                .putString("fallback_user", "backup-user")
                .putString("fallback_password", "backup-secret").commit();
        assertEquals("primary-secret", settings.load().password);
        assertEquals("backup-secret", settings.loadFallback().password);
        assertFalse(prefs.contains("user"));
        assertFalse(prefs.contains("password"));
        assertFalse(prefs.contains("fallback_user"));
        assertFalse(prefs.contains("fallback_password"));
        assertNotEquals("primary-secret", prefs.getString("password_encrypted", ""));
        assertNotEquals("backup-user", prefs.getString("fallback_user_encrypted", ""));

        settings.save(true, true,
                new NtripConfig("host", 2101, "mount", "new-user", "new-secret", true));
        assertEquals("new-user", settings.load().user);
        assertEquals("new-secret", settings.load().password);
        assertEquals("backup-user", settings.loadFallback().user);
        assertEquals("backup-secret", settings.loadFallback().password);
        settings.saveFallback(true, true,
                new NtripConfig("other", 2101, "mount", "", "", true));
        assertEquals("", settings.loadFallback().password);
        assertEquals("new-secret", settings.load().password);
    }

    @Test
    public void settingsScreenBlocksCaptureAndPasswordStateSaving() {
        SettingsActivity screen = activity.launchActivity(null);
        assertTrue((screen.getWindow().getAttributes().flags
                & WindowManager.LayoutParams.FLAG_SECURE) != 0);
        assertFalse(screen.findViewById(R.id.ntrip_password).isSaveEnabled());
        assertFalse(screen.findViewById(R.id.ntrip_fallback_password).isSaveEnabled());
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ((EditText) screen.findViewById(R.id.ntrip_password)).setText("unsaved-primary");
            ((EditText) screen.findViewById(R.id.ntrip_fallback_password)).setText("unsaved-fallback");
            String[] retained = (String[]) screen.onRetainNonConfigurationInstance();
            assertEquals("unsaved-primary", retained[0]);
            assertEquals("unsaved-fallback", retained[1]);
        });
    }
}
