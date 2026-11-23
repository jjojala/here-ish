package com.github.jjojala.hereish;

import android.content.Context;
import android.content.SharedPreferences;

/** Which receiver link the service reads NMEA from. */
final class GnssSettings {
    static final String SIMULATED = "simulated";
    static final String TCP = "tcp";
    static final String BLUETOOTH = "bluetooth";

    private final SharedPreferences prefs;

    GnssSettings(Context context) {
        prefs = context.getSharedPreferences("gnss", Context.MODE_PRIVATE);
    }

    String source() {
        return prefs.getString("source", SIMULATED);
    }

    String tcpHost() {
        return prefs.getString("tcp_host", "");
    }

    int tcpPort() {
        return prefs.getInt("tcp_port", 10110);
    }

    String bluetoothAddress() {
        return prefs.getString("bt_address", "");
    }

    void save(String source, String tcpHost, int tcpPort, String bluetoothAddress) {
        prefs.edit().putString("source", source).putString("tcp_host", tcpHost)
                .putInt("tcp_port", tcpPort).putString("bt_address", bluetoothAddress).apply();
    }
}
