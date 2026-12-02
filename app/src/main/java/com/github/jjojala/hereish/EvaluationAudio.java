// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

/** Routes evaluation transition signals through the user's audio preference. */
final class EvaluationAudio {
    enum Signal { NEXT_MOUNTPOINT, COMPLETE }

    interface Player {
        void play(Signal signal);
    }

    private final boolean enabled;
    private final Player player;

    EvaluationAudio(boolean enabled, Player player) {
        this.enabled = enabled;
        this.player = player;
    }

    void advance(boolean complete) {
        if (enabled) player.play(complete ? Signal.COMPLETE : Signal.NEXT_MOUNTPOINT);
    }
}
