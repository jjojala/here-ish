// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;

/** Holds CPU and Wi-Fi awake while the service runs, so the tablet can't sleep under it. */
final class KeepAlive {
    private static final String TAG = "hereish:keepalive";

    private final PowerManager.WakeLock wakeLock;
    private final WifiManager.WifiLock wifiLock;

    @SuppressWarnings("deprecation")
    KeepAlive(Context context) {
        Context app = context.getApplicationContext();
        PowerManager power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        wakeLock.setReferenceCounted(false);
        WifiManager wifi = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        // FULL_LOW_LATENCY exists from API 29; FULL_HIGH_PERF is its deprecated predecessor.
        int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
        wifiLock = wifi == null ? null : wifi.createWifiLock(mode, TAG);
        if (wifiLock != null) {
            wifiLock.setReferenceCounted(false);
        }
    }

    void acquire() {
        wakeLock.acquire();
        if (wifiLock != null) {
            wifiLock.acquire();
        }
    }

    void release() {
        if (wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
    }

    boolean isHeld() {
        return wakeLock.isHeld();
    }

    static boolean isBatteryExempt(Context context) {
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || power.isIgnoringBatteryOptimizations(context.getPackageName());
    }
}
