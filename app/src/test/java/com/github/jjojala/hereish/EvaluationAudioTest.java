// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class EvaluationAudioTest {
    @Test public void enabledRoutesDistinctTransitionAndCompletionSignals() {
        List<EvaluationAudio.Signal> signals = new ArrayList<>();
        EvaluationAudio audio = new EvaluationAudio(true, signals::add);
        audio.advance(false);
        audio.advance(false);
        audio.advance(true);
        assertEquals(Arrays.asList(EvaluationAudio.Signal.NEXT_MOUNTPOINT,
                EvaluationAudio.Signal.NEXT_MOUNTPOINT, EvaluationAudio.Signal.COMPLETE), signals);
    }

    @Test public void disabledSuppressesBothSignals() {
        List<EvaluationAudio.Signal> signals = new ArrayList<>();
        EvaluationAudio audio = new EvaluationAudio(false, signals::add);
        audio.advance(false);
        audio.advance(true);
        assertTrue(signals.isEmpty());
    }
}
