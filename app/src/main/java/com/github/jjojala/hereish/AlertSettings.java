// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.content.Context;
import android.content.SharedPreferences;

/** User preference for audio alerts; read when the service starts. */
final class AlertSettings {
    private static final String KEY_AUDIO = "audio_alerts";
    private final SharedPreferences prefs;

    AlertSettings(Context context) {
        prefs = context.getSharedPreferences("alerts", Context.MODE_PRIVATE);
    }

    boolean isAudioEnabled() {
        return prefs.getBoolean(KEY_AUDIO, true);
    }

    void setAudioEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUDIO, enabled).apply();
    }
}
