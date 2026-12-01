// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.content.Context;
import android.content.SharedPreferences;

import com.github.jjojala.hereish.ntrip.NtripConfig;
import com.github.jjojala.hereish.ntrip.MountpointHealth;
import com.github.jjojala.hereish.nmea.FixGoal;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** NTRIP settings in app-private preferences, with Keystore-encrypted credentials. */
final class NtripSettings {
    private static final String FILE = "ntrip";

    private final SharedPreferences prefs;
    private final CredentialStore credentials;

    NtripSettings(Context context) {
        prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        credentials = new CredentialStore(prefs);
    }

    boolean isEnabled() {
        return prefs.getBoolean("enabled", false);
    }

    boolean sendsPosition() {
        return prefs.getBoolean("send_gga", true);
    }

    NtripConfig load() {
        String[] secret = credentials.load("");
        return new NtripConfig(
                prefs.getString("host", ""),
                prefs.getInt("port", 2101),
                prefs.getString("mountpoint", ""),
                secret[0],
                secret[1],
                prefs.getBoolean("tls", false));
    }

    void save(boolean enabled, boolean sendPosition, NtripConfig c) {
        save(enabled, sendPosition, c, c.mountpoint.isEmpty()
                ? Collections.emptyList() : Collections.singletonList(c.mountpoint));
    }

    void save(boolean enabled, boolean sendPosition, NtripConfig c, List<String> mountpoints) {
        credentials.save("", c.user, c.password, prefs.edit()
                .putBoolean("enabled", enabled)
                .putBoolean("send_gga", sendPosition)
                .putString("host", c.host)
                .putInt("port", c.port)
                .putString("mountpoint", mountpoints.isEmpty() ? "" : mountpoints.get(0))
                .putString("mountpoint_list", new JSONArray(mountpoints).toString())
                .putBoolean("tls", c.tls));
    }

    boolean isFallbackEnabled() {
        return prefs.getBoolean("fallback_enabled", false);
    }

    NtripConfig loadFallback() {
        String[] secret = credentials.load("fallback_");
        return new NtripConfig(
                prefs.getString("fallback_host", ""),
                prefs.getInt("fallback_port", 2101),
                prefs.getString("fallback_mountpoint", ""),
                secret[0],
                secret[1],
                prefs.getBoolean("fallback_tls", false));
    }

    boolean fallbackSendsPosition() {
        return prefs.getBoolean("fallback_send_gga", true);
    }

    FixGoal fixGoal(boolean fallback) {
        String key = fallback ? "fallback_fix_goal" : "fix_goal";
        String defaultValue = (fallback ? FixGoal.DGNSS : FixGoal.RTK_FLOAT).name();
        try {
            return FixGoal.valueOf(prefs.getString(key, defaultValue));
        } catch (IllegalArgumentException e) {
            android.util.Log.w("NtripSettings", "Unknown fix goal for " + key, e);
            return fallback ? FixGoal.DGNSS : FixGoal.RTK_FLOAT;
        }
    }

    void saveFixGoals(FixGoal primary, FixGoal fallback) {
        prefs.edit().putString("fix_goal", primary.name())
                .putString("fallback_fix_goal", fallback.name()).apply();
    }

    long poorFixTimeoutMs() {
        return prefs.getLong("poor_fix_timeout_ms", 60_000);
    }

    long recoveryStableMs() {
        return prefs.getLong("recovery_stable_ms", 120_000);
    }

    void saveFailover(long poorFixTimeoutMs, long recoveryStableMs) {
        prefs.edit()
                .putLong("poor_fix_timeout_ms", poorFixTimeoutMs)
                .putLong("recovery_stable_ms", recoveryStableMs)
                .apply();
    }

    void saveFallback(boolean enabled, boolean sendPosition, NtripConfig c) {
        saveFallback(enabled, sendPosition, c, c.mountpoint.isEmpty()
                ? Collections.emptyList() : Collections.singletonList(c.mountpoint));
    }

    void saveFallback(boolean enabled, boolean sendPosition, NtripConfig c,
                      List<String> mountpoints) {
        credentials.save("fallback_", c.user, c.password, prefs.edit()
                .putBoolean("fallback_enabled", enabled)
                .putBoolean("fallback_send_gga", sendPosition)
                .putString("fallback_host", c.host)
                .putInt("fallback_port", c.port)
                .putString("fallback_mountpoint", mountpoints.isEmpty() ? "" : mountpoints.get(0))
                .putString("fallback_mountpoint_list", new JSONArray(mountpoints).toString())
                .putBoolean("fallback_tls", c.tls));
    }

    List<String> loadMountpoints(boolean fallback) {
        String prefix = fallback ? "fallback_" : "";
        String key = prefix + "mountpoint_list";
        if (!prefs.contains(key)) {
            String legacy = prefs.getString(prefix + "mountpoint", "");
            return legacy.isEmpty() ? new ArrayList<>()
                    : new ArrayList<>(Collections.singletonList(legacy));
        }
        try {
            JSONArray array = new JSONArray(prefs.getString(key, "[]"));
            List<String> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                String name = array.getString(i);
                if (name.isEmpty() || result.contains(name)) {
                    throw new JSONException("Invalid or duplicate mountpoint");
                }
                result.add(name);
            }
            return result;
        } catch (JSONException e) {
            throw new IllegalStateException("Invalid saved mountpoint list for " + prefix, e);
        }
    }

    void saveSourcetable(String casterKey, String sourcetable) {
        prefs.edit()
                .putString("sourcetable_key", casterKey)
                .putString("sourcetable", sourcetable)
                .putLong("sourcetable_time", System.currentTimeMillis())
                .apply();
    }

    String loadSourcetable(String casterKey) {
        if (!casterKey.equals(prefs.getString("sourcetable_key", ""))) {
            return "";
        }
        return prefs.getString("sourcetable", "");
    }

    void saveFallbackSourcetable(String casterKey, String sourcetable) {
        prefs.edit()
                .putString("fallback_sourcetable_key", casterKey)
                .putString("fallback_sourcetable", sourcetable)
                .putLong("fallback_sourcetable_time", System.currentTimeMillis())
                .apply();
    }

    String loadFallbackSourcetable(String casterKey) {
        if (!casterKey.equals(prefs.getString("fallback_sourcetable_key", ""))) {
            return "";
        }
        return prefs.getString("fallback_sourcetable", "");
    }

    void saveReferencePosition(double latitude, double longitude) {
        prefs.edit()
                .putFloat("reference_latitude", (float) latitude)
                .putFloat("reference_longitude", (float) longitude)
                .putLong("reference_time", System.currentTimeMillis())
                .apply();
    }

    double[] loadReferencePosition() {
        if (!prefs.contains("reference_latitude")
                || !prefs.contains("reference_longitude")) {
            return new double[]{Double.NaN, Double.NaN};
        }
        return new double[]{
                prefs.getFloat("reference_latitude", Float.NaN),
                prefs.getFloat("reference_longitude", Float.NaN)};
    }

    void saveMountpointHealth(String casterKey, String mountpointName,
                              MountpointHealth health) {
        String key = "health|" + casterKey + "|" + mountpointName;
        prefs.edit()
                .putInt(key + "|success", health.successfulSessions())
                .putInt(key + "|failures", health.failures())
                .putLong(key + "|cooldown", health.cooldownUntilMs())
                .putLong(key + "|last_success", health.lastSuccessMs())
                .apply();
    }

    MountpointHealth loadMountpointHealth(String casterKey, String mountpointName) {
        String key = "health|" + casterKey + "|" + mountpointName;
        if (!prefs.contains(key + "|success")
                && !prefs.contains(key + "|failures")) {
            return new MountpointHealth();
        }
        return new MountpointHealth(
                prefs.getInt(key + "|success", 0),
                prefs.getInt(key + "|failures", 0),
                prefs.getLong(key + "|cooldown", 0),
                prefs.getLong(key + "|last_success", 0));
    }
}
