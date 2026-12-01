// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.github.jjojala.hereish.nmea.StatusText;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AppearanceTest {
    @Test
    public void systemNightConfigurationSelectsReadableThemes() {
        Context light = themedContext(Configuration.UI_MODE_NIGHT_NO);
        Context dark = themedContext(Configuration.UI_MODE_NIGHT_YES);
        int lightBackground = themeColor(light, android.R.attr.colorBackground);
        int darkBackground = themeColor(dark, android.R.attr.colorBackground);
        assertTrue(luminance(lightBackground) > luminance(darkBackground));
        for (Context context : new Context[] {light, dark}) {
            int background = themeColor(context, android.R.attr.colorBackground);
            View content = LayoutInflater.from(context).inflate(R.layout.activity_main, null);
            TextView fix = content.findViewById(R.id.fix);
            TextView warning = content.findViewById(R.id.fix_age);
            assertTrue(contrast(fix.getCurrentTextColor(), background) >= 4.5);
            assertTrue(contrast(warning.getCurrentTextColor(), background) >= 4.5);
            assertTrue(contrast(context.getColor(R.color.status_ok), background) >= 4.5);
            assertTrue(contrast(context.getColor(R.color.status_waiting), background) >= 4.5);
            assertTrue(contrast(context.getColor(R.color.fix_warning), background) >= 4.5);
            View settings = LayoutInflater.from(context).inflate(R.layout.activity_settings, null);
            TextView input = settings.findViewById(R.id.tcp_host);
            assertTrue(contrast(input.getCurrentTextColor(), background) >= 4.5);
        }
    }

    @Test
    public void signalLevelsUseStatusSymbolsAndColors() {
        assertEquals(MainActivity.Status.WAITING, MainActivity.signalStatus(0));
        assertEquals(MainActivity.Status.ERROR, MainActivity.signalStatus(1));
        assertEquals(MainActivity.Status.WAITING, MainActivity.signalStatus(2));
        assertEquals(MainActivity.Status.WAITING, MainActivity.signalStatus(3));
        assertEquals(MainActivity.Status.OK, MainActivity.signalStatus(4));
        assertEquals(MainActivity.Status.OK, MainActivity.signalStatus(5));
        assertEquals("✓", MainActivity.Status.OK.symbol);
        assertEquals("…", MainActivity.Status.WAITING.symbol);
        assertEquals("✕", MainActivity.Status.ERROR.symbol);
        assertEquals("–", MainActivity.Status.NEUTRAL.symbol);
        assertEquals(R.color.status_ok, MainActivity.Status.OK.color);
        assertEquals(R.color.status_waiting, MainActivity.Status.WAITING.color);
        assertEquals(R.color.fix_warning, MainActivity.Status.ERROR.color);
    }

    @Test
    public void correctionSourceDisplaysActivePrimaryAndFallbackEndpoints() {
        Context context = themedContext(Configuration.UI_MODE_NIGHT_NO);
        String primary = MainActivity.correctionSourceLabel(context,
                context.getString(R.string.correction_primary), "rtk2go.com/PRK_BASE");
        String fallback = MainActivity.correctionSourceLabel(context,
                context.getString(R.string.correction_fallback), "opencaster.nls.fi/OTHER");
        assertEquals("Corrections: Primary rtk2go.com/PRK_BASE · receiving data · RTK goal reached",
                context.getString(R.string.correction_ready, primary, "RTK"));
        assertEquals("Corrections: Fallback opencaster.nls.fi/OTHER · connecting",
                context.getString(R.string.correction_connecting, fallback));
        assertEquals("Primary", MainActivity.correctionSourceLabel(context, "Primary", null));
    }

    @Test
    public void fixAgeIndicatorsRespectThresholdsAndDisplayedSeconds() {
        assertEquals(MainActivity.Status.WAITING, MainActivity.fixAgeStatus(-1, true));
        assertEquals(MainActivity.Status.OK, MainActivity.fixAgeStatus(0, false));
        assertEquals(MainActivity.Status.OK, MainActivity.fixAgeStatus(2_999, false));
        assertEquals(MainActivity.Status.WAITING, MainActivity.fixAgeStatus(3_000, false));
        assertEquals(MainActivity.Status.WAITING, MainActivity.fixAgeStatus(5_000, false));
        assertEquals(MainActivity.Status.ERROR, MainActivity.fixAgeStatus(5_001, true));
        assertEquals(2, MainActivity.displayedFixAgeSeconds(2_999, false));
        assertEquals(5, MainActivity.displayedFixAgeSeconds(5_000, false));
        assertEquals(6, MainActivity.displayedFixAgeSeconds(5_001, true));
        assertEquals(6, MainActivity.displayedFixAgeSeconds(6_000, true));
    }

    @Test
    public void mockAndBatterySettingsRemainActionable() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                TextView mock = activity.findViewById(R.id.mock_status);
                assertTrue(mock.hasOnClickListeners());
                activity.updateMockStatus(false, false);
                assertEquals("✕  " + activity.getString(R.string.mock_inactive), mock.getText().toString());
                assertTrue(mock.isClickable());
                activity.updateMockStatus(true, false);
                assertEquals("✕  " + activity.getString(R.string.mock_unavailable), mock.getText().toString());
                assertTrue(mock.isClickable());
                activity.updateMockStatus(true, true);
                assertEquals("✓  " + activity.getString(R.string.mock_active), mock.getText().toString());
                assertTrue(mock.isClickable());
                TextView battery = activity.findViewById(R.id.battery_status);
                assertTrue(battery.isClickable());
                assertTrue(battery.hasOnClickListeners());
                assertTrue(battery.getText().toString().startsWith(
                        KeepAlive.isBatteryExempt(activity) ? "✓  " : "✕  "));
                assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                        activity.batterySettingsIntent(true).getAction());
                assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        activity.batterySettingsIntent(false).getAction());
                assertEquals("package:" + activity.getPackageName(),
                        activity.batterySettingsIntent(false).getData().toString());
            });
        }
    }

    @Test
    public void mainViewShowsFixDetailsThenStatusIndicatorsInOrder() {
        Context context = themedContext(Configuration.UI_MODE_NIGHT_NO);
        View content = LayoutInflater.from(context).inflate(R.layout.activity_main, null);
        View fix = content.findViewById(R.id.fix);
        ViewGroup rows = (ViewGroup) fix.getParent();
        assertEquals(0, rows.indexOfChild(fix));
        assertEquals(1, rows.indexOfChild(content.findViewById(R.id.satellite_summary)));
        assertEquals(2, rows.indexOfChild((View) content.findViewById(R.id.receiver_status).getParent()));
        assertEquals(3, rows.indexOfChild((View) content.findViewById(R.id.fix_age).getParent()));
        assertEquals(4, rows.indexOfChild(content.findViewById(R.id.signal_status)));
        assertEquals(5, rows.indexOfChild((View) content.findViewById(R.id.ntrip_status).getParent()));
        assertEquals(6, rows.indexOfChild(content.findViewById(R.id.mock_status)));
        assertEquals(7, rows.indexOfChild(content.findViewById(R.id.battery_status)));
    }

    @Test
    public void mainHeaderIsCenteredAndSurvivesRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> assertHeader(activity, R.string.app_name, false));
            scenario.recreate();
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> assertHeader(activity, R.string.app_name, false));
        }
    }

    @Test
    public void settingsHeaderPreservesUpNavigation() {
        try (ActivityScenario<SettingsActivity> scenario =
                     ActivityScenario.launch(SettingsActivity.class)) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> assertHeader(activity, R.string.settings, true));
        }
    }

    private static void assertHeader(Activity activity, int titleResource, boolean upEnabled) {
        ActionBar bar = activity.getActionBar();
        assertNotNull(bar);
        View header = bar.getCustomView();
        assertNotNull(header);
        View icon = header.findViewById(R.id.action_bar_icon);
        TextView title = header.findViewById(R.id.action_bar_title);
        TextView version = header.findViewById(R.id.action_bar_version);
        assertEquals(activity.getString(titleResource), title.getText().toString());
        assertEquals(StatusText.appVersion(BuildConfig.VERSION_NAME), version.getText().toString());
        assertEquals(upEnabled, (bar.getDisplayOptions() & ActionBar.DISPLAY_HOME_AS_UP) != 0);
        assertEquals(0, bar.getDisplayOptions() & ActionBar.DISPLAY_SHOW_HOME);
        assertTrue(header.getHeight() > 0);
        assertEquals(bar.getHeight(), header.getHeight());
        assertEquals(header.getHeight() / 2.0, icon.getTop() + icon.getHeight() / 2.0, 1.0);
        assertTrue(version.getBottom() <= title.getTop());
    }

    private static Context themedContext(int nightMode) {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Configuration configuration = new Configuration(app.getResources().getConfiguration());
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightMode;
        return new ContextThemeWrapper(app.createConfigurationContext(configuration), R.style.AppTheme);
    }

    private static int themeColor(Context context, int attribute) {
        TypedValue value = new TypedValue();
        assertTrue(context.getTheme().resolveAttribute(attribute, value, true));
        return value.data;
    }

    private static double contrast(int foreground, int background) {
        double first = luminance(foreground);
        double second = luminance(background);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * linear(Color.red(color)) + 0.7152 * linear(Color.green(color))
                + 0.0722 * linear(Color.blue(color));
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
