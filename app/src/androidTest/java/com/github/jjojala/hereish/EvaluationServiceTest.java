// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.GrantPermissionRule;

import com.github.jjojala.hereish.ntrip.NtripConfig;
import com.github.jjojala.hereish.ntrip.MountpointEvaluation;
import com.github.jjojala.hereish.nmea.NmeaParser;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class EvaluationServiceTest {
    @Rule public final TestRule location = GrantPermissionRule.grant(
            Manifest.permission.ACCESS_FINE_LOCATION);
    @Rule public final TestRule bluetooth = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ? GrantPermissionRule.grant(Manifest.permission.BLUETOOTH_CONNECT)
            : new ExternalResource() { };

    @Test public void leavingSettingsStopsTemporaryService() {
        Context context = ApplicationProvider.getApplicationContext();
        new GnssSettings(context).save(GnssSettings.TCP, "127.0.0.1", 10110, "", true);
        new NtripSettings(context).save(true, false,
                new NtripConfig("127.0.0.1", 2101, "test", "", "", false));
        try (ActivityScenario<SettingsActivity> scenario =
                     ActivityScenario.launch(SettingsActivity.class)) {
            scenario.onActivity(screen -> screen.startEvaluation(false, 60, 24));
            long deadline = SystemClock.elapsedRealtime() + 10_000;
            while (!EvaluationService.isRunning() && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50);
            }
            assertTrue(EvaluationService.isRunning());
            assertFalse(ForegroundService.isRunning());
            scenario.moveToState(Lifecycle.State.CREATED);
            deadline = SystemClock.elapsedRealtime() + 10_000;
            while (EvaluationService.isRunning() && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50);
            }
            assertFalse(EvaluationService.isRunning());
            assertFalse(ForegroundService.isRunning());
        } finally {
            context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void skippingAdvancesAndKeepsSkippedResultsUnsuccessful() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        new GnssSettings(context).save(GnssSettings.TCP, "127.0.0.1", 10110, "", true);
        new NtripSettings(context).save(true, false,
                new NtripConfig("127.0.0.1", 2101, "first", "", "", false),
                Arrays.asList("first", "second"));
        CountDownLatch bound = new CountDownLatch(1);
        CountDownLatch ready = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<EvaluationService.LocalBinder> binder = new AtomicReference<>();
        AtomicReference<List<MountpointEvaluation.Result>> results = new AtomicReference<>();
        AtomicReference<String> error = new AtomicReference<>();
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                EvaluationService.LocalBinder local = (EvaluationService.LocalBinder) service;
                binder.set(local);
                local.setListener(new EvaluationService.Listener() {
                    @Override public void onProgress(int index, int count, String mountpoint,
                                                     MountpointEvaluation.Progress progress) {
                        if (index == 1) ready.countDown();
                    }
                    @Override public void onComplete(List<MountpointEvaluation.Result> value) {
                        results.set(value);
                        completed.countDown();
                    }
                    @Override public void onError(String message) {
                        error.set(message);
                        completed.countDown();
                    }
                });
                bound.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name) { }
        };
        Intent intent = new Intent(context, EvaluationService.class)
                .putExtra(EvaluationService.EXTRA_LATITUDE, 60.0)
                .putExtra(EvaluationService.EXTRA_LONGITUDE, 24.0);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent);
            else context.startService(intent);
            assertTrue(context.bindService(intent, connection, 0));
            try {
                assertTrue(bound.await(10, TimeUnit.SECONDS));
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                    assertFalse(binder.get().finishEarly(0));
                    binder.get().skip(0);
                    binder.get().skip(0); // A stale action must not skip the next mountpoint.
                    binder.get().skip(1);
                });
                assertTrue(completed.await(10, TimeUnit.SECONDS));
                assertNull(error.get());
                assertEquals(2, results.get().size());
                assertEquals("first", results.get().get(0).mountpoint);
                assertEquals("second", results.get().get(1).mountpoint);
                assertTrue(results.get().get(0).skipped);
                assertTrue(results.get().get(1).skipped);
                assertFalse(results.get().get(0).reliable);
                assertFalse(results.get().get(1).reliable);
            } finally {
                context.unbindService(connection);
                context.stopService(intent);
            }
        } finally {
            context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void evaluatesLiveReceiverAndCaster() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        try (ServerSocket receiverServer = new ServerSocket(0);
             ServerSocket casterServer = new ServerSocket(0)) {
            AtomicReference<Exception> receiverError = new AtomicReference<>();
            AtomicReference<Exception> casterError = new AtomicReference<>();
            Thread receiverThread = new Thread(() -> {
                try (Socket socket = receiverServer.accept()) {
                    OutputStream out = socket.getOutputStream();
                    for (int i = 0; i < 260; i++) {
                        String body = String.format(Locale.ROOT,
                                "GPGGA,12%02d%02d.00,6000.0000,N,02400.0000,E,5,12,0.8,100.0,M,20.0,M,,",
                                (i / 60) % 60, i % 60);
                        String sentence = String.format(Locale.ROOT, "$%s*%02X\r\n",
                                body, NmeaParser.checksum(body));
                        out.write(sentence.getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        Thread.sleep(1000);
                    }
                } catch (Exception e) {
                    receiverError.set(e);
                }
            });
            Thread casterThread = new Thread(() -> {
                try (Socket socket = casterServer.accept()) {
                    OutputStream out = socket.getOutputStream();
                    out.write("ICY 200 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    for (int i = 0; i < 520; i++) {
                        out.write(new byte[]{(byte) 0xd3, 0, 0});
                        out.flush();
                        Thread.sleep(500);
                    }
                } catch (Exception e) {
                    casterError.set(e);
                }
            });
            receiverThread.setDaemon(true);
            casterThread.setDaemon(true);
            receiverThread.start();
            casterThread.start();
            new GnssSettings(context).save(GnssSettings.TCP, "127.0.0.1",
                    receiverServer.getLocalPort(), "", true);
            new NtripSettings(context).save(true, false,
                    new NtripConfig("127.0.0.1", casterServer.getLocalPort(),
                            "test", "", "", false));
            CountDownLatch completed = new CountDownLatch(1);
            AtomicReference<List<MountpointEvaluation.Result>> results = new AtomicReference<>();
            AtomicReference<String> error = new AtomicReference<>();
            ServiceConnection connection = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder service) {
                    ((EvaluationService.LocalBinder) service).setListener(
                            new EvaluationService.Listener() {
                                @Override public void onProgress(int index, int count,
                                        String mountpoint, MountpointEvaluation.Progress progress) { }
                                @Override public void onComplete(List<MountpointEvaluation.Result> value) {
                                    results.set(value);
                                    completed.countDown();
                                }
                                @Override public void onError(String message) {
                                    error.set(message);
                                    completed.countDown();
                                }
                            });
                }
                @Override public void onServiceDisconnected(ComponentName name) {
                    error.set("Evaluation service disconnected");
                    completed.countDown();
                }
            };
            try (ActivityScenario<SettingsActivity> scenario =
                         ActivityScenario.launch(SettingsActivity.class)) {
                scenario.onActivity(screen -> screen.startEvaluation(false, 60, 24));
                long deadline = SystemClock.elapsedRealtime() + 10_000;
                while (!EvaluationService.isRunning() && SystemClock.elapsedRealtime() < deadline) {
                    SystemClock.sleep(50);
                }
                assertTrue(EvaluationService.isRunning());
                SystemClock.sleep(2_000);
                assertTrue(context.bindService(new Intent(context, EvaluationService.class),
                        connection, 0));
                try {
                    assertTrue("Evaluation did not complete", completed.await(260, TimeUnit.SECONDS));
                    assertNull(error.get());
                    assertNull(receiverError.get());
                    assertNull(casterError.get());
                    assertTrue(results.get().get(0).reliable);
                    assertTrue(results.get().get(0).samples >= 60);
                    assertEquals(0, results.get().get(0).percentile95Meters, 0.00001);
                    assertFalse(ForegroundService.isRunning());
                } finally {
                    context.unbindService(connection);
                }
            }
        } finally {
            context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }
}
