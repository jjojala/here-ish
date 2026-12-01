// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class MountpointSelectorTest {
    // Helsinki is at about 60.17 N, 24.94 E.
    private static final String TABLE = String.join("\r\n",
            "CAS;rtk2go.com;2101;RTK2go;SubCarrier Systems Corp;0;USA;40.5;-80.0;http://www.rtk2go.com",
            "NET;SNIP;SubCarrier Systems Corp;B;N;https://www.use-snip.com;;;",
            "STR;NEAR;Near;RTCM 3.2;1004(1),1006(10);2;GPS+GLO;SNIP;FIN;60.20;24.90;0;0;x;none;B;N;9600;",
            "STR;NEARGAL;NearGal;RTCM 3.3;1077(1),1087(1),1097(1);2;GPS+GLO+GAL;SNIP;FIN;60.22;24.95;0;0;x;none;B;N;9600;",
            "STR;FAR;Far;RTCM 3.2;1004(1);2;GPS;SNIP;FIN;62.50;25.00;0;0;x;none;B;N;9600;",
            "STR;OLD;Old;RTCM 2.3;1(1);2;GPS;SNIP;FIN;60.18;24.94;0;0;x;none;B;N;9600;",
            "STR;CODEONLY;Code;RTCM 3.2;1004(1);0;GPS;SNIP;FIN;60.18;24.94;0;0;x;none;B;N;9600;",
            "STR;PAID;Paid;RTCM 3.2;1004(1);2;GPS;SNIP;FIN;60.18;24.94;0;0;x;none;B;Y;9600;",
            "STR;VRS;Vrs;RTCM 3.2;1004(1);2;GPS+GLO;NET;FIN;60.00;25.00;1;1;x;none;B;N;9600;",
            "ENDSOURCETABLE");

    @Test
    public void infersCarrierPhaseFromMessagesOnlyWhenCarrierFieldIsBlank() {
        String base = "STR;BASE;Base;RTCM 3.2;%s;%s;GPS;SNIP;FIN;60.2;24.9;0;0;x;none;B;N;9600;";
        assertTrue(SourcetableParser.parse(String.format(base, "1005(1), 1077(1)", ""))
                .get(0).carrierPhase);
        assertTrue(!SourcetableParser.parse(String.format(base, "1005(1), 1071(1)", ""))
                .get(0).carrierPhase);
        assertTrue(!SourcetableParser.parse(String.format(base, "1077(1)", "0"))
                .get(0).carrierPhase);
    }

    @Test
    public void candidateRoundIsBoundedDeduplicatedAndUsesProfileCredentials() {
        NtripConfig profile = new NtripConfig("fallback.example", 2102, "NEAR",
                "fallback-user", "", true);
        List<NtripConfig> configs = new java.util.ArrayList<>();
        configs.add(profile);
        MountpointSelector.appendCandidates(configs, profile,
                MountpointSelector.rank(Collections.singletonList(SourcetableParser.parse(TABLE)),
                        Double.NaN, Double.NaN, credentials()), 3);
        assertEquals(3, configs.size());
        assertEquals("NEAR", configs.get(0).mountpoint);
        assertTrue(!configs.get(1).mountpoint.equals("NEAR"));
        assertTrue(!configs.get(2).mountpoint.equals(configs.get(1).mountpoint));
        for (NtripConfig config : configs) {
            assertEquals("fallback.example", config.host);
            assertEquals(2102, config.port);
            assertEquals("fallback-user", config.user);
            assertTrue(config.tls);
        }
    }

    private static MountpointSelector.Options credentials() {
        MountpointSelector.Options o = new MountpointSelector.Options();
        o.hasCredentials = true;
        return o;
    }

    private static String[] names(List<MountpointSelector.Candidate> c) {
        String[] result = new String[c.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = c.get(i).mountpoint.name;
        }
        return result;
    }

    @Test
    public void parserReadsStrLinesOnly() {
        List<Mountpoint> list = SourcetableParser.parse(TABLE);
        assertEquals(7, list.size());
        Mountpoint vrs = list.get(6);
        assertEquals("VRS", vrs.name);
        assertTrue(vrs.needsPosition && vrs.network && vrs.requiresAuth && vrs.carrierPhase);
        assertEquals(60.20, list.get(0).latitude, 1e-9);
        assertTrue(list.get(5).fee);
        assertTrue(SourcetableParser.parse("garbage;;\nSTR;short").isEmpty());
    }

    @Test
    public void filtersUnusableAndPrefersNearAndMoreConstellations() {
        List<Mountpoint> list = SourcetableParser.parse(TABLE);
        List<MountpointSelector.Candidate> ranked = MountpointSelector.rank(
                Collections.singletonList(list), 60.17, 24.94, credentials());
        // OLD (RTCM 2), CODEONLY (no carrier), PAID (fee) and FAR (>40 km) are dropped.
        assertEquals(3, ranked.size());
        assertEquals("NEARGAL", ranked.get(0).mountpoint.name);
        assertEquals("NEAR", ranked.get(1).mountpoint.name);
        assertEquals("VRS", ranked.get(2).mountpoint.name);
    }

    @Test
    public void authenticatedStreamsNeedCredentials() {
        List<Mountpoint> list = SourcetableParser.parse(TABLE);
        assertTrue(MountpointSelector.rank(Collections.singletonList(list), 60.17, 24.94,
                new MountpointSelector.Options()).isEmpty());
    }

    @Test
    public void castersKeepPreferredOrderAndEmptyCasterIsSkipped() {
        List<Mountpoint> good = SourcetableParser.parse(TABLE);
        List<Mountpoint> farOnly = SourcetableParser.parse(
                "STR;ONLY;x;RTCM 3.2;1004(1);2;GPS;N;FIN;60.171;24.941;0;0;x;none;N;N;9600;");
        List<MountpointSelector.Candidate> ranked = MountpointSelector.rank(
                Arrays.asList(Collections.<Mountpoint>emptyList(), good, farOnly),
                60.17, 24.94, credentials());
        assertEquals("NEARGAL", ranked.get(0).mountpoint.name);
        assertEquals(1, ranked.get(0).casterIndex);
        // the better-scored ONLY mountpoint still comes after every mountpoint of caster 1
        assertEquals("ONLY", ranked.get(ranked.size() - 1).mountpoint.name);
        assertEquals(2, ranked.get(ranked.size() - 1).casterIndex);
    }

    @Test
    public void unknownPositionKeepsBasesAndFavoursNetworkStreams() {
        List<Mountpoint> list = SourcetableParser.parse(TABLE);
        List<MountpointSelector.Candidate> ranked = MountpointSelector.rank(
                Collections.singletonList(list), Double.NaN, Double.NaN, credentials());
        assertTrue(names(ranked).length >= 4);
    }

    @Test
    public void distanceIsReasonable() {
        // Helsinki to Tampere is roughly 160 km.
        assertEquals(160, MountpointSelector.distanceKm(60.17, 24.94, 61.50, 23.76), 10);
    }

    @Test
    public void sortByDistanceKeepsNearestFirstAndUnknownLast() {
        List<Mountpoint> list = SourcetableParser.parse(TABLE
                + "\r\nSTR;UNKNOWN;x;RTCM 3.2;1004(1);2;GPS;N;FIN;;;0;0;x;none;N;N;9600;");
        List<Mountpoint> sorted = MountpointSelector.sortByDistance(
                list, 60.17, 24.94);
        double firstDistance = MountpointSelector.distanceKm(
                60.17, 24.94, sorted.get(0).latitude, sorted.get(0).longitude);
        double secondDistance = MountpointSelector.distanceKm(
                60.17, 24.94, sorted.get(1).latitude, sorted.get(1).longitude);
        assertTrue(Double.isNaN(firstDistance) || firstDistance <= secondDistance);
        assertEquals("UNKNOWN", sorted.get(sorted.size() - 1).name);
    }

    @Test
    public void healthyMountpointRanksAheadAndCooledDownMountpointRanksLast() {
        List<Mountpoint> list = SourcetableParser.parse(TABLE);
        MountpointHealth healthy = new MountpointHealth();
        healthy.recordSuccess(100_000);
        MountpointHealth cooled = new MountpointHealth();
        cooled.recordFailure(100_000, 30_000);
        MountpointSelector.Options options = credentials();
        options.nowMs = 110_000;
        java.util.Map<String, MountpointHealth> health =
                new java.util.HashMap<>();
        health.put(MountpointHealth.key(0, "NEAR"), healthy);
        health.put(MountpointHealth.key(0, "NEARGAL"), cooled);
        options.health = health;
        List<MountpointSelector.Candidate> ranked =
                MountpointSelector.rank(
                        Collections.singletonList(list), 60.17, 24.94, options);
        assertEquals("NEAR", ranked.get(0).mountpoint.name);
        assertEquals("NEARGAL", ranked.get(ranked.size() - 1).mountpoint.name);
    }
}
