// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Evaluates one stationary receiver against a known WGS 84-compatible antenna position. */
public final class MountpointEvaluation {
    public static final long ACQUISITION_MS = 120_000;
    public static final long SETTLING_MS = 30_000;
    public static final long MEASUREMENT_MS = 180_000;
    private static final long FIX_FRESH_MS = 5_000;
    private static final long DATA_FRESH_MS = 10_000;
    private static final long SAMPLE_MS = 1_000;
    private static final int MIN_SAMPLES = 60;

    public static final class Result {
        public final String mountpoint;
        public final boolean reliable;
        public final double percentile95Meters;
        public final double reliableFraction;
        public final int samples;
        public final String detail;
        public final long measurementMs;
        public final boolean endedEarly;
        public final boolean skipped;

        Result(String mountpoint, boolean reliable, double percentile95Meters,
               double reliableFraction, int samples, String detail, long measurementMs,
               boolean endedEarly, boolean skipped) {
            this.mountpoint = mountpoint;
            this.reliable = reliable;
            this.percentile95Meters = percentile95Meters;
            this.reliableFraction = reliableFraction;
            this.samples = samples;
            this.detail = detail;
            this.measurementMs = measurementMs;
            this.endedEarly = endedEarly;
            this.skipped = skipped;
        }
    }

    public static final class Progress {
        public final boolean measuring;
        public final long remainingSeconds;
        public final int samples;
        public final double percentile95Meters;
        public final double reliableFraction;
        public final boolean canFinishEarly;

        private Progress(boolean measuring, long remainingSeconds, int samples,
                         double percentile95Meters, double reliableFraction, boolean canFinishEarly) {
            this.measuring = measuring;
            this.remainingSeconds = remainingSeconds;
            this.samples = samples;
            this.percentile95Meters = percentile95Meters;
            this.reliableFraction = reliableFraction;
            this.canFinishEarly = canFinishEarly;
        }
    }

    private final double referenceLat;
    private final double referenceLon;
    private final int minimumQuality;
    private final List<String> names;
    private final List<Result> results = new ArrayList<>();
    private final List<Double> errors = new ArrayList<>();
    private int index;
    private long started;
    private long measurementStart = -1;
    private long lastTick;
    private long lastFix = -1;
    private long lastData = -1;
    private long firstData = -1;
    private long fixSequence;
    private long sampledSequence = -1;
    private int quality;
    private double latitude;
    private double longitude;
    private long reliableMs;
    private String detail;

    public MountpointEvaluation(List<String> names, double latitude, double longitude,
                                int minimumQuality, long now) {
        if (names.isEmpty() || !Double.isFinite(latitude) || Math.abs(latitude) > 90
                || !Double.isFinite(longitude) || Math.abs(longitude) > 180) {
            throw new IllegalArgumentException("Invalid evaluation input");
        }
        this.names = new ArrayList<>(names);
        referenceLat = latitude;
        referenceLon = longitude;
        this.minimumQuality = minimumQuality;
        started = now;
        lastTick = now;
    }

    public String currentMountpoint() { return names.get(index); }
    public int currentIndex() { return index; }
    public int count() { return names.size(); }
    public boolean measuring() { return measurementStart >= 0; }
    public boolean complete() { return results.size() == names.size(); }

    public Progress progress(long now) {
        boolean measuring = measuring();
        long start = measuring ? measurementStart : started;
        long duration = measuring ? MEASUREMENT_MS : ACQUISITION_MS;
        long elapsed = Math.min(duration, Math.max(0, now - start));
        long remaining = duration - elapsed;
        double fraction = measuring && elapsed > 0 ? (double) reliableMs / elapsed : 0;
        return new Progress(measuring, (remaining + 999) / 1_000, errors.size(),
                percentile95(), fraction, measuring && elapsed > 0
                        && errors.size() >= MIN_SAMPLES && reliableMs * 10 >= elapsed * 9);
    }

    public void data(long now) {
        if (firstData < 0) firstData = now;
        lastData = now;
    }

    public void disconnected(String message) {
        lastData = -1;
        if (message != null) detail = message;
    }

    public void fix(double lat, double lon, int quality, long receivedAt) {
        this.quality = quality;
        latitude = lat;
        longitude = lon;
        lastFix = receivedAt;
        fixSequence++;
    }

    public void receiverDisconnected() {
        lastFix = -1;
        quality = 0;
    }

    /** Returns true when the current mountpoint finished and the caller must switch. */
    public boolean tick(long now) {
        if (complete()) return false;
        boolean valid = lastFix >= started && firstData >= 0 && lastFix >= firstData
                && now >= lastFix && now - lastFix <= FIX_FRESH_MS
                && lastData >= started && now >= lastData && now - lastData <= DATA_FRESH_MS
                && NtripFailoverPolicy.qualityRank(quality) >= minimumQuality
                && Double.isFinite(latitude) && Math.abs(latitude) <= 90
                && Double.isFinite(longitude) && Math.abs(longitude) <= 180;
        if (measurementStart < 0) {
            if (now - started >= ACQUISITION_MS) {
                finish(false, Double.NaN, 0, "Fix goal not reached within timeout"
                        + (detail == null ? "" : " · " + detail), 0, false, false);
                return true;
            }
            if (now - started >= SETTLING_MS && valid && lastFix >= started + SETTLING_MS) {
                measurementStart = now;
                lastTick = now;
            }
            return false;
        }

        long end = Math.min(now, measurementStart + MEASUREMENT_MS);
        long elapsed = Math.max(0, end - lastTick);
        // A delayed callback must not assume that an unobserved interval was reliable.
        if (valid && elapsed <= SAMPLE_MS + 250) reliableMs += elapsed;
        if (valid && fixSequence != sampledSequence && now < measurementStart + MEASUREMENT_MS) {
            errors.add(horizontalDistanceMeters(referenceLat, referenceLon, latitude, longitude));
            sampledSequence = fixSequence;
        }
        lastTick = end;
        if (now - measurementStart < MEASUREMENT_MS) return false;
        double p95 = percentile95();
        double fraction = (double) reliableMs / MEASUREMENT_MS;
        finish(reliableMs >= MEASUREMENT_MS * 9 / 10 && errors.size() >= MIN_SAMPLES,
                p95, fraction, detail, MEASUREMENT_MS, false, false);
        return true;
    }

    /** Finish using the already observed samples; unobserved time is not counted as reliable. */
    public boolean finishEarly(long now) {
        if (complete() || !measuring() || now - measurementStart >= MEASUREMENT_MS
                || !progress(now).canFinishEarly) return false;
        long elapsed = now - measurementStart;
        finish(true, percentile95(), (double) reliableMs / elapsed, detail, elapsed, true, false);
        return true;
    }

    public void skip(long now) {
        if (complete()) throw new IllegalStateException("Evaluation is complete");
        long elapsed = measuring() ? Math.min(MEASUREMENT_MS, Math.max(0, now - measurementStart)) : 0;
        double fraction = elapsed > 0 ? (double) reliableMs / elapsed : 0;
        finish(false, percentile95(), fraction, detail, elapsed, false, true);
    }

    private double percentile95() {
        if (errors.isEmpty()) return Double.NaN;
        List<Double> sorted = new ArrayList<>(errors);
        Collections.sort(sorted);
        return sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1);
    }

    private void finish(boolean reliable, double p95, double fraction, String reason,
                        long measurementMs, boolean endedEarly, boolean skipped) {
        results.add(new Result(names.get(index), reliable, p95, fraction, errors.size(), reason,
                measurementMs, endedEarly, skipped));
        if (results.size() < names.size()) index++;
    }

    public void beginNext(long now) {
        if (complete()) throw new IllegalStateException("Evaluation is complete");
        started = now;
        measurementStart = -1;
        lastTick = now;
        lastFix = lastData = firstData = -1;
        quality = 0;
        reliableMs = 0;
        sampledSequence = -1;
        errors.clear();
        detail = null;
    }

    public List<Result> results() {
        if (!complete()) throw new IllegalStateException("Evaluation is incomplete");
        List<Result> sorted = new ArrayList<>(results);
        Collections.sort(sorted, (a, b) -> {
            if (a.reliable != b.reliable) return a.reliable ? -1 : 1;
            return a.reliable ? Double.compare(a.percentile95Meters, b.percentile95Meters) : 0;
        });
        return sorted;
    }

    /** WGS 84 local meridian/prime-vertical approximation in metres. */
    static double horizontalDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double lat = Math.toRadians((lat1 + lat2) / 2);
        double sin = Math.sin(lat);
        double w = Math.sqrt(1 - 0.00669437999014 * sin * sin);
        double meridian = 6378137.0 * (1 - 0.00669437999014) / (w * w * w);
        double primeVertical = 6378137.0 / w;
        double dLon = Math.toRadians(lon2 - lon1);
        dLon = Math.atan2(Math.sin(dLon), Math.cos(dLon));
        return Math.hypot(Math.toRadians(lat2 - lat1) * meridian,
                dLon * primeVertical * Math.cos(lat));
    }
}
