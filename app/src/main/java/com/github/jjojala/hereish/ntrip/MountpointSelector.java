// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ranks the usable mountpoints of a list of casters. Casters keep their given
 * (preferred) order; within a caster the best mountpoint comes first.
 */
public final class MountpointSelector {
    /** A mountpoint together with the caster that offers it (0 = most preferred). */
    public static final class Candidate {
        public final int casterIndex;
        public final Mountpoint mountpoint;
        /** Lower is better; roughly "effective kilometres from the rover". */
        public final double score;
        public final double distanceKm;

        Candidate(int casterIndex, Mountpoint mountpoint, double score, double distanceKm) {
            this.casterIndex = casterIndex;
            this.mountpoint = mountpoint;
            this.score = score;
            this.distanceKm = distanceKm;
        }
    }

    /** Settings for the ranking. */
    public static final class Options {
        public double maxBaseDistanceKm = 40;
        public boolean hasCredentials;
        public boolean allowFee;
        /** Score given to a network (VRS) stream, comparable with a base this far away. */
        public double networkScoreKm = 10;
        /** Score reduction per supported constellation. */
        public double constellationBonusKm = 2;
        public Map<String, MountpointHealth> health =
                Collections.<String, MountpointHealth>emptyMap();
        public long nowMs = 0;
    }

    private MountpointSelector() {
    }

    /** Returns a copy ordered by distance from the rover; unknown distances are last. */
    public static List<Mountpoint> sortByDistance(List<Mountpoint> mountpoints,
                                                  double latitude, double longitude) {
        List<Mountpoint> sorted = new ArrayList<>(mountpoints);
        if (Double.isNaN(latitude) || Double.isNaN(longitude)) {
            return sorted;
        }
        Collections.sort(sorted, (a, b) -> {
            double da = distanceKm(latitude, longitude, a.latitude, a.longitude);
            double db = distanceKm(latitude, longitude, b.latitude, b.longitude);
            if (Double.isNaN(da)) return Double.isNaN(db) ? 0 : 1;
            if (Double.isNaN(db)) return -1;
            return Double.compare(da, db);
        });
        return sorted;
    }

    /**
     * @param sourcetables parsed sourcetables, in caster preference order; use an
     *                     empty list for a caster that couldn't be reached
     * @param latitude     rover position; NaN if unknown (then only caster order and
     *                     stream quality count, and bases aren't filtered by distance)
     */
    public static List<Candidate> rank(List<List<Mountpoint>> sourcetables,
                                       double latitude, double longitude, Options options) {
        List<Candidate> ranked = new ArrayList<>();
        boolean positionKnown = !Double.isNaN(latitude) && !Double.isNaN(longitude);
        for (int caster = 0; caster < sourcetables.size(); caster++) {
            List<Candidate> forCaster = new ArrayList<>();
            for (Mountpoint m : sourcetables.get(caster)) {
                if (!m.isRtcm3() || !m.carrierPhase || (m.fee && !options.allowFee)
                        || (m.requiresAuth && !options.hasCredentials)) {
                    continue;
                }
                double distance = positionKnown
                        ? distanceKm(latitude, longitude, m.latitude, m.longitude) : Double.NaN;
                double score;
                if (m.network) {
                    score = options.networkScoreKm;
                } else if (positionKnown) {
                    if (Double.isNaN(distance) || distance > options.maxBaseDistanceKm) {
                        continue;
                    }
                    score = distance;
                } else {
                    score = options.networkScoreKm;
                }
                score -= options.constellationBonusKm * (constellations(m.navSystem) - 1);
                MountpointHealth health =
                        options.health.get(MountpointHealth.key(caster, m.name));
                if (health != null) {
                    score += health.rankingPenalty(options.nowMs);
                }
                forCaster.add(new Candidate(caster, m, score, distance));
            }
            Collections.sort(forCaster, (a, b) -> Double.compare(a.score, b.score));
            ranked.addAll(forCaster);
        }
        return ranked;
    }

    /** Append unique ranked mountpoints using the profile's own caster and credentials. */
    public static void appendCandidates(List<NtripConfig> configs, NtripConfig profile,
                                        List<Candidate> ranked, int limit) {
        for (Candidate candidate : ranked) {
            if (configs.size() >= limit) break;
            boolean duplicate = false;
            for (NtripConfig config : configs) {
                if (config.mountpoint.equals(candidate.mountpoint.name)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                configs.add(new NtripConfig(profile.host, profile.port, candidate.mountpoint.name,
                        profile.user, profile.password, profile.tls));
            }
        }
    }

    /** Great-circle distance in kilometres. NaN if any coordinate is NaN. */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    static int constellations(String navSystem) {
        String s = navSystem.toUpperCase(Locale.ROOT);
        String[][] systems = {{"GPS"}, {"GLO"}, {"GAL"}, {"BDS", "BEI"}, {"QZ"}};
        int count = 0;
        for (String[] names : systems) {
            for (String name : names) {
                if (s.contains(name)) {
                    count++;
                    break;
                }
            }
        }
        return Math.max(count, 1);
    }
}
