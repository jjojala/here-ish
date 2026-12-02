// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.github.jjojala.hereish.nmea.FixAlerts;

/**
 * Plays the alert tones. Each alert has its own tone: below the primary goal is a soft double
 * beep, below the fallback goal a firmer alarm-stream alert, lost corrections a descending
 * error tone and lost fix the long emergency tone. Everything but the soft alerts uses the
 * alarm stream so it is heard even with media muted.
 */
final class AlertPlayer {
    private ToneGenerator soft;
    private ToneGenerator loud;

    static void playEvaluation(EvaluationAudio.Signal signal) {
        int duration = signal == EvaluationAudio.Signal.COMPLETE ? 1200 : 350;
        int tone = signal == EvaluationAudio.Signal.COMPLETE
                ? ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD : ToneGenerator.TONE_PROP_BEEP;
        ToneGenerator generator = null;
        try {
            generator = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
            if (!generator.startTone(tone, duration)) {
                Log.w("AlertPlayer", "Could not start evaluation tone");
                generator.release();
                return;
            }
            ToneGenerator playing = generator;
            new Handler(Looper.getMainLooper()).postDelayed(playing::release, duration + 200);
        } catch (RuntimeException e) {
            if (generator != null) generator.release();
            Log.w("AlertPlayer", "Could not play evaluation tone", e);
        }
    }

    void play(FixAlerts.Alert alert) {
        try {
            switch (alert) {
                case DEGRADED:
                    if (soft == null) {
                        soft = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
                    }
                    soft.startTone(ToneGenerator.TONE_PROP_PROMPT, 400);
                    break;
                case BELOW_PRIMARY:
                    if (soft == null) {
                        soft = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
                    }
                    soft.startTone(ToneGenerator.TONE_PROP_BEEP2, 600);
                    break;
                case BELOW_FALLBACK:
                    loud().startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 1000);
                    break;
                case CORRECTIONS_LOST:
                    loud().startTone(ToneGenerator.TONE_SUP_ERROR, 1500);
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

    private ToneGenerator loud() {
        if (loud == null) {
            loud = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        }
        return loud;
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
