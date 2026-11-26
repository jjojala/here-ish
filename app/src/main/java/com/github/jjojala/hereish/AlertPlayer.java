// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.media.AudioManager;
import android.media.ToneGenerator;

import com.github.jjojala.hereish.nmea.FixAlerts;

/** Plays the alert tones. Lost uses the alarm stream so it is heard even with media muted. */
final class AlertPlayer {
    private ToneGenerator soft;
    private ToneGenerator loud;

    void play(FixAlerts.Alert alert) {
        try {
            switch (alert) {
                case DEGRADED:
                    if (soft == null) {
                        soft = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
                    }
                    soft.startTone(ToneGenerator.TONE_PROP_PROMPT, 400);
                    break;
                case LOST:
                    if (loud == null) {
                        loud = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
                    }
                    loud.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 2000);
                    break;
                default:
                    break;
            }
        } catch (RuntimeException e) {
            // tone generator unavailable (audio resources busy); the visual warning remains
        }
    }

    void release() {
        if (soft != null) {
            soft.release();
            soft = null;
        }
        if (loud != null) {
            loud.release();
            loud = null;
        }
    }
}
