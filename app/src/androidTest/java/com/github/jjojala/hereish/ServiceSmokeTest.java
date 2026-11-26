// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import androidx.test.rule.ServiceTestRule;

import com.github.jjojala.hereish.nmea.GnssFix;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.net.ServerSocket;
import java.net.Socket;

/** Starts the real service on the simulated receiver and waits for fixes. */
@RunWith(AndroidJUnit4.class)
public class ServiceSmokeTest {
    @Rule
    public final ServiceTestRule service = new ServiceTestRule();

    @Rule
    public final GrantPermissionRule permission =
            GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION);

    @Before
    public void useSimulatedReceiverWithoutNtrip() {
        Context context = ApplicationProvider.getApplicationContext();
        new GnssSettings(context).save(GnssSettings.SIMULATED, "", 10110, "", true);
        new NtripSettings(context).save(false, true,
                new com.github.jjojala.hereish.ntrip.NtripConfig("", 2101, "", "", "", false));
    }

    @Test
    public void serviceDeliversSimulatedFixes() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        IBinder binder = service.bindService(new Intent(context, ForegroundService.class));
        assertNotNull(binder);
        ForegroundService.LocalBinder local = (ForegroundService.LocalBinder) binder;

        CountDownLatch fixes = new CountDownLatch(2);
        AtomicReference<GnssFix> last = new AtomicReference<>();
        local.setFixListener(fix -> {
            last.set(fix);
            fixes.countDown();
        });

        assertTrue("no fixes from the simulated receiver", fixes.await(15, TimeUnit.SECONDS));
        assertEquals(60.17, last.get().latitude, 0.01);
        assertTrue(ForegroundService.isRunning());
        assertTrue(!local.isFixStale());
        local.setFixListener(null);
    }

    @Test
    public void silentTcpFixBecomesStaleAndRecoversAfterReconnect() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        try (ServerSocket server = new ServerSocket(0)) {
            new GnssSettings(context).save(GnssSettings.TCP, "127.0.0.1",
                    server.getLocalPort(), "", true);
            CountDownLatch firstSent = new CountDownLatch(1);
            CountDownLatch allowRecovery = new CountDownLatch(1);
            Thread peer = new Thread(() -> {
                try (Socket first = server.accept()) {
                    first.getOutputStream().write(
                            "$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\r\n"
                                    .getBytes("ISO-8859-1"));
                    firstSent.countDown();
                    allowRecovery.await(20, TimeUnit.SECONDS);
                    try (Socket second = server.accept()) {
                        second.getOutputStream().write(
                                "$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\r\n"
                                        .getBytes("ISO-8859-1"));
                    }
                } catch (Exception ignored) {
                    // Closing the server ends a pending accept.
                }
            });
            peer.start();
            try {
                ForegroundService.LocalBinder local = (ForegroundService.LocalBinder)
                        service.bindService(new Intent(context, ForegroundService.class));
                CountDownLatch fixes = new CountDownLatch(2);
                local.setFixListener(fix -> fixes.countDown());
                assertTrue(firstSent.await(5, TimeUnit.SECONDS));
                long deadline = android.os.SystemClock.elapsedRealtime() + 8_000;
                while (fixes.getCount() == 2 && android.os.SystemClock.elapsedRealtime() < deadline) {
                    Thread.sleep(100);
                }
                assertEquals(1, fixes.getCount());
                while (!local.isFixStale() && android.os.SystemClock.elapsedRealtime() < deadline) {
                    Thread.sleep(100);
                }
                assertTrue("fix should become stale without data", local.isFixStale());
                allowRecovery.countDown();
                assertTrue("receiver did not reconnect", fixes.await(18, TimeUnit.SECONDS));
                assertFalse(local.isFixStale());
                local.setFixListener(null);
            } finally {
                allowRecovery.countDown();
                server.close();
                peer.join(2_000);
            }
        }
    }
}
