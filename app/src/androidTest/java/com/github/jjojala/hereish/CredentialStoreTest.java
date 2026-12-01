// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.DialogInterface;
import android.os.Build;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.ActivityTestRule;
import androidx.test.rule.GrantPermissionRule;
import androidx.test.platform.app.InstrumentationRegistry;

import com.github.jjojala.hereish.ntrip.NtripConfig;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;

@RunWith(AndroidJUnit4.class)
public class CredentialStoreTest {
    @Rule
    public final ActivityTestRule<SettingsActivity> activity =
            new ActivityTestRule<>(SettingsActivity.class, false, false);

    @Rule
    public final TestRule bluetoothPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ? GrantPermissionRule.grant(Manifest.permission.BLUETOOTH_CONNECT)
            : new ExternalResource() { };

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

    @Test
    public void mountpointListsMigrateAndRemainSeparateAndOrdered() {
        prefs.edit().putString("mountpoint", "legacy")
                .putString("fallback_mountpoint", "legacy-backup").commit();
        assertEquals(Collections.singletonList("legacy"), settings.loadMountpoints(false));
        assertEquals(Collections.singletonList("legacy-backup"), settings.loadMountpoints(true));

        NtripConfig primary = new NtripConfig("host", 2101, "b", "", "", false);
        NtripConfig fallback = new NtripConfig("backup", 2101, "z", "", "", false);
        settings.save(true, true, primary, Arrays.asList("b", "a", "c"));
        settings.saveFallback(true, true, fallback, Arrays.asList("z", "x"));
        assertEquals(Arrays.asList("b", "a", "c"), settings.loadMountpoints(false));
        assertEquals(Arrays.asList("z", "x"), settings.loadMountpoints(true));
        settings.save(true, true, primary, Arrays.asList("c", "b"));
        assertEquals(Arrays.asList("c", "b"), settings.loadMountpoints(false));
        assertEquals("c", settings.load().mountpoint);
        assertEquals(Arrays.asList("z", "x"), settings.loadMountpoints(true));
        settings.saveFallback(false, true, fallback, Collections.emptyList());
        assertTrue(settings.loadMountpoints(true).isEmpty());
    }

    @Test
    public void settingsReordersAndRemovesIndependently() {
        settings.save(true, true, new NtripConfig("host", 2101, "a", "", "", false),
                Arrays.asList("a", "b", "c"));
        settings.saveFallback(true, true,
                new NtripConfig("backup", 2101, "x", "", "", false), Arrays.asList("x", "y"));
        SettingsActivity screen = activity.launchActivity(null);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout primary = screen.findViewById(R.id.ntrip_selected_mountpoints);
            LinearLayout fallback = screen.findViewById(R.id.ntrip_fallback_selected_mountpoints);
            LinearLayout secondPrimary = (LinearLayout) primary.getChildAt(1);
            ((LinearLayout) secondPrimary.getChildAt(1)).getChildAt(0).performClick();
            LinearLayout firstFallback = (LinearLayout) fallback.getChildAt(0);
            ((LinearLayout) firstFallback.getChildAt(1)).getChildAt(2).performClick();
            screen.save(null);
        });
        assertEquals(Arrays.asList("b", "a", "c"), settings.loadMountpoints(false));
        assertEquals(Collections.singletonList("y"), settings.loadMountpoints(true));
        assertEquals("b", settings.load().mountpoint);
        assertEquals("y", settings.loadFallback().mountpoint);
    }

    @Test
    public void settingsAddsSelectedSourcetableEntries() {
        settings.save(true, true, new NtripConfig("host", 2101, "legacy", "", "", false));
        settings.saveSourcetable("ntrip://host:2101",
                "STR;new-a;id;RTCM 3;1004;1;GPS;NET;FIN;60;24;0;0;GEN;NONE;N;N\n"
                + "STR;new-b;id;RTCM 3;1004;1;GPS;NET;FIN;60;24;0;0;GEN;NONE;N;N\n");
        SettingsActivity screen = activity.launchActivity(null);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            AlertDialog dialog = screen.showMountpointSelection(false);
            assertEquals(2, dialog.getListView().getCount());
            dialog.getListView().performItemClick(dialog.getListView().getChildAt(1), 1, 1);
            assertTrue(dialog.getListView().isItemChecked(1));
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> screen.save(null));
        assertEquals(Arrays.asList("legacy", "new-b"), settings.loadMountpoints(false));
    }

    @Test
    public void unsavedOrderSurvivesActivityRecreation() {
        settings.save(true, true, new NtripConfig("host", 2101, "a", "", "", false),
                Arrays.asList("a", "b"));
        SettingsActivity screen = activity.launchActivity(null);
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                SettingsActivity.class.getName(), null, false);
        instrumentation.runOnMainSync(() -> {
            LinearLayout rows = screen.findViewById(R.id.ntrip_selected_mountpoints);
            LinearLayout second = (LinearLayout) rows.getChildAt(1);
            ((LinearLayout) second.getChildAt(1)).getChildAt(0).performClick();
            screen.recreate();
        });
        SettingsActivity recreated = (SettingsActivity)
                instrumentation.waitForMonitorWithTimeout(monitor, 15_000);
        assertTrue(recreated != null && recreated != screen);
        instrumentation.runOnMainSync(() -> recreated.save(null));
        assertEquals(Arrays.asList("b", "a"), settings.loadMountpoints(false));
        instrumentation.removeMonitor(monitor);
    }
}
