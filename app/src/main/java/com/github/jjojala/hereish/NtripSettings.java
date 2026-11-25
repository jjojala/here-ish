package com.github.jjojala.hereish;

import android.content.Context;
import android.content.SharedPreferences;

import com.github.jjojala.hereish.ntrip.NtripConfig;

/** NTRIP settings in the app's private preferences (not encrypted). */
final class NtripSettings {
    private static final String FILE = "ntrip";

    private final SharedPreferences prefs;

    NtripSettings(Context context) {
        prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    boolean isEnabled() {
        return prefs.getBoolean("enabled", false);
    }

    boolean sendsPosition() {
        return prefs.getBoolean("send_gga", true);
    }

    NtripConfig load() {
        return new NtripConfig(
                prefs.getString("host", ""),
                prefs.getInt("port", 2101),
                prefs.getString("mountpoint", ""),
                prefs.getString("user", ""),
                prefs.getString("password", ""),
                prefs.getBoolean("tls", false));
    }

    void save(boolean enabled, boolean sendPosition, NtripConfig c) {
        prefs.edit()
                .putBoolean("enabled", enabled)
                .putBoolean("send_gga", sendPosition)
                .putString("host", c.host)
                .putInt("port", c.port)
                .putString("mountpoint", c.mountpoint)
                .putString("user", c.user)
                .putString("password", c.password)
                .putBoolean("tls", c.tls)
                .apply();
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
}
