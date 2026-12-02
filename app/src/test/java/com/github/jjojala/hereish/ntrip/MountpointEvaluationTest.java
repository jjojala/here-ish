// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class MountpointEvaluationTest {
    private static MountpointEvaluation evaluation(String... names) {
        return new MountpointEvaluation(Arrays.asList(names), 60, 24, 3, 0);
    }

    @Test public void requiresBytesAndPostSettlingFreshGoalFix() {
        MountpointEvaluation e = evaluation("a");
        e.fix(60, 24, 5, 29_000);
        e.data(29_000);
        assertFalse(e.tick(30_000));
        assertFalse(e.measuring());
        e.fix(60, 24, 5, 30_000);
        assertFalse(e.tick(30_000));
        assertTrue(e.measuring());
    }

    @Test public void timeoutIncludesConnectionAndSettling() {
        MountpointEvaluation e = evaluation("a");
        e.fix(60, 24, 5, 60_000);
        assertFalse(e.tick(119_999));
        assertTrue(e.tick(120_000));
        assertTrue(e.complete());
        assertFalse(e.results().get(0).reliable);
    }

    @Test public void progressCountsDownAndResetsForEachPhaseAndMountpoint() {
        MountpointEvaluation e = evaluation("a", "b");
        MountpointEvaluation.Progress initial = e.progress(0);
        assertFalse(initial.measuring);
        assertEquals(120, initial.remainingSeconds);
        assertEquals(120, e.progress(1).remainingSeconds);
        assertEquals(1, e.progress(119_999).remainingSeconds);
        assertEquals(0, e.progress(120_000).remainingSeconds);

        e.data(30_000);
        e.fix(60, 24, 5, 30_000);
        e.tick(30_000);
        MountpointEvaluation.Progress start = e.progress(30_000);
        assertTrue(start.measuring);
        assertEquals(180, start.remainingSeconds);
        assertEquals(0, start.samples);
        assertTrue(Double.isNaN(start.percentile95Meters));
        assertEquals(0, start.reliableFraction, 0);

        e.data(31_000);
        e.fix(60, 24.00001, 5, 31_000);
        e.tick(31_000);
        MountpointEvaluation.Progress first = e.progress(31_000);
        assertEquals(179, first.remainingSeconds);
        assertEquals(1, first.samples);
        assertEquals(1, first.reliableFraction, 0);
        assertEquals(MountpointEvaluation.horizontalDistanceMeters(60, 24, 60, 24.00001),
                first.percentile95Meters, 0.000001);
        e.disconnected("interrupted");
        e.tick(32_000);
        MountpointEvaluation.Progress interrupted = e.progress(32_000);
        assertEquals(0.5, interrupted.reliableFraction, 0);
        assertEquals(1, interrupted.samples);
        assertEquals(0, e.progress(210_000).remainingSeconds);
        assertTrue(e.tick(210_000));
        e.beginNext(210_000);
        MountpointEvaluation.Progress next = e.progress(210_000);
        assertFalse(next.measuring);
        assertEquals(120, next.remainingSeconds);
        assertEquals(0, next.samples);
        assertTrue(Double.isNaN(next.percentile95Meters));
    }

    @Test public void livePercentileDoesNotChangeMeasurementResult() {
        MountpointEvaluation e = evaluation("a");
        e.data(30_000);
        e.fix(60, 24, 5, 30_000);
        e.tick(30_000);
        for (int i = 1; i <= 180; i++) {
            long now = 30_000 + i * 1_000;
            e.data(now);
            e.fix(60, 24 + (i % 2 == 0 ? 0.0001 : 0.00001), 5, now);
            e.tick(now);
            if (i < 180) e.progress(now);
        }
        MountpointEvaluation.Result result = e.results().get(0);
        assertEquals(179, result.samples);
        assertEquals(1, result.reliableFraction, 0);
        assertEquals(MountpointEvaluation.horizontalDistanceMeters(60, 24, 60, 24.0001),
                result.percentile95Meters, 0.000001);
        assertTrue(result.reliable);
    }

    private static void measureSeconds(MountpointEvaluation e, int seconds, int unavailable) {
        e.data(30_000);
        e.fix(60, 24, 5, 30_000);
        e.tick(30_000);
        for (int i = 1; i <= seconds; i++) {
            long now = 30_000 + i * 1_000;
            if (i <= unavailable) {
                e.disconnected(null);
            } else {
                e.data(now);
                e.fix(60, 24.00001, 5, now);
            }
            assertFalse(e.tick(now));
        }
    }

    @Test public void earlyFinishRequiresSixtySamplesAndNinetyPercentOfActualTime() {
        MountpointEvaluation insufficient = evaluation("a");
        measureSeconds(insufficient, 59, 0);
        assertFalse(insufficient.progress(89_000).canFinishEarly);
        assertFalse(insufficient.finishEarly(89_000));
        assertFalse(insufficient.complete());
        insufficient.data(90_000);
        insufficient.fix(60, 24, 5, 90_000);
        insufficient.tick(90_000);
        assertTrue(insufficient.progress(90_000).canFinishEarly);
        assertTrue(insufficient.finishEarly(90_000));
        MountpointEvaluation.Result result = insufficient.results().get(0);
        assertTrue(result.reliable);
        assertTrue(result.endedEarly);
        assertFalse(result.skipped);
        assertEquals(60_000, result.measurementMs);
        assertEquals(60, result.samples);
        assertEquals(1, result.reliableFraction, 0);

        MountpointEvaluation boundary = evaluation("b");
        measureSeconds(boundary, 70, 7);
        assertTrue(boundary.progress(100_000).canFinishEarly);
        assertTrue(boundary.finishEarly(100_000));
        assertEquals(0.9, boundary.results().get(0).reliableFraction, 0.000001);
        MountpointEvaluation below = evaluation("c");
        measureSeconds(below, 70, 8);
        assertFalse(below.progress(100_000).canFinishEarly);
        assertFalse(below.finishEarly(100_000));
        assertFalse(below.complete());

        MountpointEvaluation partial = evaluation("d");
        measureSeconds(partial, 60, 0);
        assertTrue(partial.finishEarly(90_500));
        assertEquals(60_500, partial.results().get(0).measurementMs);
        assertEquals(60_000.0 / 60_500, partial.results().get(0).reliableFraction, 0.000001);
    }

    @Test public void skippedMountpointsAreUnsuccessfulAndKeepTheirOrder() {
        MountpointEvaluation e = evaluation("acquiring", "measuring", "success");
        e.skip(10_000);
        e.beginNext(10_000);
        e.data(40_000);
        e.fix(60, 24, 5, 40_000);
        e.tick(40_000);
        e.skip(45_000);
        e.beginNext(45_000);
        runMeasurement(e, 45_000, 0, 0, true);
        List<MountpointEvaluation.Result> results = e.results();
        assertEquals("success", results.get(0).mountpoint);
        assertEquals("acquiring", results.get(1).mountpoint);
        assertEquals("measuring", results.get(2).mountpoint);
        assertTrue(results.get(1).skipped);
        assertTrue(results.get(2).skipped);
        assertFalse(results.get(2).reliable);
        assertEquals(0, results.get(1).measurementMs);
        assertEquals(5_000, results.get(2).measurementMs);
        assertThrows(IllegalStateException.class, () -> e.skip(300_000));
    }

    private static void runMeasurement(MountpointEvaluation e, long start, double longitudeOffset,
                                       int unavailableSeconds, boolean distinct) {
        e.data(start + 30_000);
        e.fix(60, 24 + longitudeOffset, 5, start + 30_000);
        e.tick(start + 30_000);
        for (int i = 1; i <= 180; i++) {
            long now = start + 30_000 + i * 1_000;
            if (i <= unavailableSeconds) {
                e.disconnected("connection interrupted");
            } else {
                e.data(now);
                if (distinct || i == unavailableSeconds + 1) {
                    e.fix(60, 24 + longitudeOffset, 5, now);
                }
            }
            boolean done = e.tick(now);
            assertEquals(i == 180, done);
        }
    }

    @Test public void ranksReliableByPercentileAndKeepsFailuresStable() {
        MountpointEvaluation e = evaluation("far", "failed-a", "near", "failed-b");
        runMeasurement(e, 0, 0.0001, 0, true);
        e.beginNext(210_000);
        assertTrue(e.tick(330_000));
        e.beginNext(330_000);
        runMeasurement(e, 330_000, 0.00001, 0, true);
        e.beginNext(540_000);
        assertTrue(e.tick(660_000));
        List<MountpointEvaluation.Result> results = e.results();
        assertEquals("near", results.get(0).mountpoint);
        assertEquals("far", results.get(1).mountpoint);
        assertTrue(results.get(0).reliable);
        assertTrue(results.get(0).percentile95Meters < results.get(1).percentile95Meters);
        assertEquals("failed-a", results.get(2).mountpoint);
        assertEquals("failed-b", results.get(3).mountpoint);
    }

    @Test public void reliabilityThresholdIsInclusiveAndRequiresDistinctSamples() {
        MountpointEvaluation pass = evaluation("a");
        runMeasurement(pass, 0, 0, 18, true);
        assertTrue(pass.results().get(0).reliable);
        assertEquals(0.9, pass.results().get(0).reliableFraction, 0.00001);
        MountpointEvaluation fail = evaluation("a");
        runMeasurement(fail, 0, 0, 19, true);
        assertFalse(fail.results().get(0).reliable);
        MountpointEvaluation noSamples = evaluation("a");
        runMeasurement(noSamples, 0, 0, 0, false);
        assertFalse(noSamples.results().get(0).reliable);
    }

    @Test public void callbacksDelayedByMultipleSecondsDoNotFabricateReliableTime() {
        MountpointEvaluation e = evaluation("a");
        e.data(30_000);
        e.fix(60, 24, 5, 30_000);
        e.tick(30_000);
        e.data(210_000);
        e.fix(60, 24, 5, 210_000);
        assertTrue(e.tick(210_000));
        assertEquals(0, e.results().get(0).reliableFraction, 0);
    }

    @Test public void reliabilityAloneDoesNotReplaceSixtyDistinctSamples() {
        MountpointEvaluation e = evaluation("a");
        e.data(30_000);
        e.fix(60, 24, 5, 30_000);
        e.tick(30_000);
        for (int i = 1; i <= 180; i++) {
            long now = 30_000 + i * 1_000;
            e.data(now);
            if (i % 3 == 0) e.fix(60, 24, 5, now);
            e.tick(now);
        }
        MountpointEvaluation.Result result = e.results().get(0);
        assertEquals(1.0, result.reliableFraction, 0.00001);
        assertEquals(60, result.samples);
        assertTrue(result.reliable);
        MountpointEvaluation sparse = evaluation("b");
        sparse.data(30_000);
        sparse.fix(60, 24, 5, 30_000);
        sparse.tick(30_000);
        for (int i = 1; i <= 180; i++) {
            long now = 30_000 + i * 1_000;
            sparse.data(now);
            if (i % 4 == 0) sparse.fix(60, 24, 5, now);
            sparse.tick(now);
        }
        assertEquals(1.0, sparse.results().get(0).reliableFraction, 0.00001);
        assertEquals(45, sparse.results().get(0).samples);
        assertFalse(sparse.results().get(0).reliable);
    }

    @Test public void newMountpointMustSupplyFreshDataAndFix() {
        MountpointEvaluation e = evaluation("a", "b");
        e.tick(120_000);
        e.beginNext(120_000);
        e.fix(60, 24, 5, 151_000);
        e.tick(151_000);
        assertFalse(e.measuring());
        e.data(152_000);
        e.tick(152_000);
        assertFalse(e.measuring());
        e.fix(60, 24, 5, 153_000);
        e.tick(153_000);
        assertTrue(e.measuring());
    }

    @Test public void percentileUsesNearestRankAndCountsDistinctPositions() {
        MountpointEvaluation e = evaluation("a");
        e.data(30_000);
        e.fix(60, 24, 5, 30_000);
        e.tick(30_000);
        for (int i = 1; i <= 180; i++) {
            long now = 30_000 + i * 1_000;
            e.data(now);
            e.fix(60, 24 + (i > 171 ? 0.001 : 0.00001), 5, now);
            e.tick(now);
        }
        MountpointEvaluation.Result result = e.results().get(0);
        assertEquals(179, result.samples);
        assertTrue(result.reliable);
        assertEquals(MountpointEvaluation.horizontalDistanceMeters(60, 24, 60, 24.00001),
                result.percentile95Meters, 0.000001);
    }

    @Test public void rejectsInvalidInputAndHandlesLongitudeWrap() {
        assertThrows(IllegalArgumentException.class,
                () -> new MountpointEvaluation(Collections.emptyList(), 0, 0, 2, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new MountpointEvaluation(Collections.singletonList("a"), 91, 0, 2, 0));
        assertEquals(0, MountpointEvaluation.horizontalDistanceMeters(60, 24, 60, 24), 0);
        assertEquals(222.6, MountpointEvaluation.horizontalDistanceMeters(0, 179.999,
                0, -179.999), 1);
    }
}
