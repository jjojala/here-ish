// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.Manifest;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.os.Process;
import android.os.ParcelFileDescriptor;
import android.location.Location;
import android.location.LocationManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.ViewGroup;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Spinner;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.GrantPermissionRule;

import com.github.jjojala.hereish.ntrip.NtripConfig;
import com.github.jjojala.hereish.ntrip.MountpointEvaluation;
import com.github.jjojala.hereish.nmea.NmeaParser;
import com.github.jjojala.hereish.nmea.FixGoal;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

import java.io.OutputStream;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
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

    private static Intent evaluationIntent(Context context, double latitude, double longitude) {
        GnssSettings gnss = new GnssSettings(context);
        NtripSettings ntrip = new NtripSettings(context);
        EvaluationConfig config = new EvaluationConfig(gnss.source(), gnss.tcpHost(), gnss.tcpPort(),
                gnss.bluetoothAddress(), gnss.bluetoothSecure(), ntrip.load(),
                ntrip.loadMountpoints(false), ntrip.fixGoal(false), ntrip.sendsPosition(),
                new AlertSettings(context).isAudioEnabled());
        return config.intent(context, latitude, longitude);
    }

    @Test public void referenceCoordinatesAreRememberedOnlyAfterValidConfirmation() {
        Context context = ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("evaluation_reference", Context.MODE_PRIVATE).edit().clear().commit();
        EvaluationConfig config = new EvaluationConfig(GnssSettings.SIMULATED, "", 10110,
                "", true, new NtripConfig("127.0.0.1", 2101, "test", "", "", false),
                Arrays.asList("test"), FixGoal.GNSS, false, false);
        try {
            try (ActivityScenario<SettingsActivity> scenario =
                         ActivityScenario.launch(SettingsActivity.class)) {
                AtomicReference<AlertDialog> currentDialog = new AtomicReference<>();
                scenario.onActivity(screen -> currentDialog.set(screen.showEvaluationInput(false, config)));
                scenario.onActivity(screen -> {
                    AlertDialog dialog = currentDialog.get();
                    LinearLayout form = (LinearLayout) ((ViewGroup)
                            dialog.findViewById(android.R.id.custom)).getChildAt(0);
                    EditText latitude = (EditText) form.getChildAt(2);
                    EditText longitude = (EditText) form.getChildAt(3);
                    CheckBox confirmation = (CheckBox) form.getChildAt(4);
                    assertEquals("", latitude.getText().toString());
                    assertEquals("", longitude.getText().toString());
                    latitude.setText("61.442345395");
                    longitude.setText("23.561839243");
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    assertTrue(dialog.isShowing());
                    assertFalse(context.getSharedPreferences("evaluation_reference", Context.MODE_PRIVATE)
                            .contains("latitude"));
                    confirmation.setChecked(true);
                    latitude.setText("91");
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    assertTrue(dialog.isShowing());
                    assertFalse(context.getSharedPreferences("evaluation_reference", Context.MODE_PRIVATE)
                            .contains("latitude"));
                    latitude.setText("61.442345395");
                    dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                });
                scenario.onActivity(screen -> currentDialog.set(screen.showEvaluationInput(false, config)));
                scenario.onActivity(screen -> {
                    AlertDialog dialog = currentDialog.get();
                    LinearLayout form = (LinearLayout) ((ViewGroup)
                            dialog.findViewById(android.R.id.custom)).getChildAt(0);
                    assertEquals("", ((EditText) form.getChildAt(2)).getText().toString());
                    ((EditText) form.getChildAt(2)).setText("61.442345395");
                    ((EditText) form.getChildAt(3)).setText("23.561839243");
                    ((CheckBox) form.getChildAt(4)).setChecked(true);
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                    assertEquals("61.442345395",
                            context.getSharedPreferences("evaluation_reference", Context.MODE_PRIVATE)
                                    .getString("latitude", ""));
                });
            }
            try (ActivityScenario<SettingsActivity> scenario =
                         ActivityScenario.launch(SettingsActivity.class)) {
                scenario.onActivity(screen -> {
                    AlertDialog dialog = screen.showEvaluationInput(true, config);
                    LinearLayout form = (LinearLayout) ((ViewGroup)
                            dialog.findViewById(android.R.id.custom)).getChildAt(0);
                    assertEquals("61.442345395", ((EditText) form.getChildAt(2)).getText().toString());
                    assertEquals("23.561839243", ((EditText) form.getChildAt(3)).getText().toString());
                    assertFalse(((CheckBox) form.getChildAt(4)).isChecked());
                    ((EditText) form.getChildAt(2)).setText("-45.123456789");
                    dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                    AlertDialog reopened = screen.showEvaluationInput(false, config);
                    LinearLayout reopenedForm = (LinearLayout) ((ViewGroup)
                            reopened.findViewById(android.R.id.custom)).getChildAt(0);
                    assertEquals("61.442345395",
                            ((EditText) reopenedForm.getChildAt(2)).getText().toString());
                    reopened.dismiss();
                });
            }
        } finally {
            context.getSharedPreferences("evaluation_reference", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void evaluationUsesUnsavedFormSnapshotWithoutSaving() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        try (ServerSocket caster = new ServerSocket(0)) {
            NtripSettings settings = new NtripSettings(context);
            GnssSettings gnss = new GnssSettings(context);
            gnss.save(GnssSettings.TCP, "saved-receiver", 10110, "", true);
            settings.save(true, false,
                    new NtripConfig("127.0.0.1", caster.getLocalPort(), "saved", "old", "oldpass", false));
            settings.saveSourcetable("ntrip://127.0.0.1:" + caster.getLocalPort(),
                    "STR;new;id;RTCM 3;1004;1;GPS;NET;FIN;60;24;0;0;GEN;NONE;N;N\n");
            new AlertSettings(context).setAudioEnabled(true);
            CountDownLatch requestReceived = new CountDownLatch(1);
            AtomicReference<String> request = new AtomicReference<>();
            Thread server = new Thread(() -> {
                try (Socket socket = caster.accept()) {
                    socket.setSoTimeout(10_000);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    int b;
                    while ((b = socket.getInputStream().read()) >= 0) {
                        bytes.write(b);
                        String text = bytes.toString("ISO-8859-1");
                        if (text.endsWith("\r\n\r\n")) { request.set(text); break; }
                    }
                    socket.getOutputStream().write("ICY 200 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                } catch (Exception e) {
                    android.util.Log.e("EvaluationServiceTest", "Caster failed", e);
                } finally {
                    requestReceived.countDown();
                }
            });
            server.setDaemon(true);
            server.start();
            try (ActivityScenario<SettingsActivity> scenario =
                         ActivityScenario.launch(SettingsActivity.class)) {
                AtomicReference<AlertDialog> selection = new AtomicReference<>();
                scenario.onActivity(screen -> {
                    ((RadioButton) screen.findViewById(R.id.source_simulated)).setChecked(true);
                    ((EditText) screen.findViewById(R.id.ntrip_user)).setText("newuser");
                    ((EditText) screen.findViewById(R.id.ntrip_password)).setText("newpass");
                    ((CheckBox) screen.findViewById(R.id.ntrip_send_gga)).setChecked(true);
                    ((CheckBox) screen.findViewById(R.id.audio_alerts)).setChecked(false);
                    ((Spinner) screen.findViewById(R.id.ntrip_fix_goal)).setSelection(FixGoal.GNSS.ordinal());
                    selection.set(screen.showMountpointSelection(false));
                });
                scenario.onActivity(screen -> {
                    AlertDialog dialog = selection.get();
                    dialog.getListView().performItemClick(dialog.getListView().getChildAt(0), 0, 0);
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                });
                scenario.onActivity(screen -> {
                    LinearLayout rows = screen.findViewById(R.id.ntrip_selected_mountpoints);
                    LinearLayout second = (LinearLayout) rows.getChildAt(1);
                    ((LinearLayout) second.getChildAt(1)).getChildAt(0).performClick();
                    EvaluationConfig snapshot = screen.currentEvaluationConfig(false);
                    assertEquals(GnssSettings.SIMULATED, snapshot.source);
                    assertEquals(Arrays.asList("new", "saved"), snapshot.mountpoints);
                    assertEquals(FixGoal.GNSS, snapshot.goal);
                    assertTrue(snapshot.sendPosition);
                    assertFalse(snapshot.audioEnabled);
                    EvaluationConfig decoded = EvaluationConfig.fromIntent(snapshot.intent(screen, 60, 24));
                    assertEquals(snapshot.mountpoints, decoded.mountpoints);
                    assertEquals(snapshot.goal, decoded.goal);
                    assertTrue(decoded.sendPosition);
                    assertFalse(decoded.audioEnabled);
                    assertEquals("newpass", decoded.profile.password);
                    screen.evaluatePrimary(null);
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                AccessibilityNodeInfo root = InstrumentationRegistry.getInstrumentation()
                        .getUiAutomation().getRootInActiveWindow();
                assertTrue(root != null);
                assertFalse(root.findAccessibilityNodeInfosByText(
                        context.getString(R.string.evaluation_confirm_simulated)).isEmpty());
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                scenario.onActivity(screen -> {
                    screen.startEvaluation(false, 60, 24);
                });
                assertTrue(requestReceived.await(15, TimeUnit.SECONDS));
                assertTrue(request.get().contains("GET /new "));
                assertTrue(request.get().contains("Authorization: Basic bmV3dXNlcjpuZXdwYXNz"));
                assertEquals(GnssSettings.TCP, gnss.source());
                assertEquals("old", settings.load().user);
                assertEquals("oldpass", settings.load().password);
                assertEquals(Arrays.asList("saved"), settings.loadMountpoints(false));
                assertFalse(settings.sendsPosition());
                assertTrue(new AlertSettings(context).isAudioEnabled());
            }
        } finally {
            context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("alerts", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void fallbackSnapshotUsesUnsavedFallbackAndReceiverSettings() {
        Context context = ApplicationProvider.getApplicationContext();
        GnssSettings gnss = new GnssSettings(context);
        NtripSettings settings = new NtripSettings(context);
        gnss.save(GnssSettings.SIMULATED, "", 10110, "", true);
        settings.saveFallback(true, false,
                new NtripConfig("fallback", 2101, "fallback-a", "saved", "secret", false));
        try (ActivityScenario<SettingsActivity> scenario =
                     ActivityScenario.launch(SettingsActivity.class)) {
            scenario.onActivity(screen -> {
                ((RadioButton) screen.findViewById(R.id.source_tcp)).setChecked(true);
                ((EditText) screen.findViewById(R.id.tcp_host)).setText("receiver");
                ((EditText) screen.findViewById(R.id.tcp_port)).setText("1234");
                ((EditText) screen.findViewById(R.id.ntrip_fallback_user)).setText("edited");
                ((EditText) screen.findViewById(R.id.ntrip_fallback_password)).setText("editedpass");
                ((CheckBox) screen.findViewById(R.id.ntrip_fallback_send_gga)).setChecked(true);
                ((CheckBox) screen.findViewById(R.id.ntrip_fallback_tls)).setChecked(true);
                ((Spinner) screen.findViewById(R.id.ntrip_fallback_fix_goal))
                        .setSelection(FixGoal.RTK_FIXED.ordinal());
                EvaluationConfig snapshot = screen.currentEvaluationConfig(true);
                assertEquals(GnssSettings.TCP, snapshot.source);
                assertEquals("receiver", snapshot.receiverHost);
                assertEquals(1234, snapshot.receiverPort);
                assertEquals("edited", snapshot.profile.user);
                assertEquals("editedpass", snapshot.profile.password);
                assertEquals(FixGoal.RTK_FIXED, snapshot.goal);
                assertTrue(snapshot.sendPosition);
                assertTrue(snapshot.profile.tls);
                assertEquals(Arrays.asList("fallback-a"), snapshot.mountpoints);
                assertEquals(GnssSettings.SIMULATED, gnss.source());
                assertEquals("saved", settings.loadFallback().user);
                assertFalse(settings.fallbackSendsPosition());
            });
        } finally {
            context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void backgroundingSettingsKeepsEvaluationRunningUntilDestroyed() {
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
            assertTrue(EvaluationService.isRunning());
            scenario.recreate();
            assertTrue(EvaluationService.isRunning());
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertFalse(ForegroundService.isRunning());
            scenario.onActivity(screen -> screen.finish());
            deadline = SystemClock.elapsedRealtime() + 10_000;
            while (EvaluationService.isRunning() && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50);
            }
            assertFalse(EvaluationService.isRunning());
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
                                                     MountpointEvaluation.Progress progress,
                                                     boolean mockRegistered, boolean mockActive) {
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
        Intent intent = evaluationIntent(context, 60.0, 24.0);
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

    @Test public void simulatedReceiverProducesMeasurementSamplesWithRealCasterStream() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        try (ServerSocket caster = new ServerSocket(0)) {
            CountDownLatch stop = new CountDownLatch(1);
            AtomicReference<Exception> casterError = new AtomicReference<>();
            Thread casterThread = new Thread(() -> {
                try (Socket socket = caster.accept()) {
                    OutputStream out = socket.getOutputStream();
                    out.write("ICY 200 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    while (!stop.await(500, TimeUnit.MILLISECONDS)) {
                        out.write(new byte[]{(byte) 0xd3, 0, 0});
                        out.flush();
                    }
                } catch (Exception e) {
                    if (stop.getCount() != 0) casterError.set(e);
                }
            });
            casterThread.setDaemon(true);
            casterThread.start();
            new GnssSettings(context).save(GnssSettings.SIMULATED, "", 10110, "", true);
            new NtripSettings(context).save(true, false,
                    new NtripConfig("127.0.0.1", caster.getLocalPort(), "test", "", "", false));
            CountDownLatch samples = new CountDownLatch(1);
            AtomicReference<String> error = new AtomicReference<>();
            ServiceConnection connection = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder service) {
                    ((EvaluationService.LocalBinder) service).setListener(new EvaluationService.Listener() {
                        @Override public void onProgress(int index, int count, String mountpoint,
                                MountpointEvaluation.Progress progress, boolean registered, boolean active) {
                            if (progress.measuring && progress.samples > 0) samples.countDown();
                        }
                        @Override public void onComplete(List<MountpointEvaluation.Result> results) { }
                        @Override public void onError(String message) { error.set(message); }
                    });
                }
                @Override public void onServiceDisconnected(ComponentName name) { }
            };
            Intent intent = evaluationIntent(context, 60.1699, 24.9384);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent);
                else context.startService(intent);
                assertTrue(context.bindService(intent, connection, 0));
                try {
                    assertTrue("No simulated measurement samples", samples.await(90, TimeUnit.SECONDS));
                    assertNull(error.get());
                    assertNull(casterError.get());
                } finally {
                    context.unbindService(connection);
                    context.stopService(intent);
                    stop.countDown();
                }
            } finally {
                context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
                context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
            }
        }
    }

    @Test public void settingsAllowsSimulatedEvaluationAndShowsWarning() {
        Context context = ApplicationProvider.getApplicationContext();
        new GnssSettings(context).save(GnssSettings.SIMULATED, "", 10110, "", true);
        new NtripSettings(context).save(true, false,
                new NtripConfig("127.0.0.1", 2101, "test", "", "", false));
        try (ActivityScenario<SettingsActivity> scenario =
                     ActivityScenario.launch(SettingsActivity.class)) {
            scenario.onActivity(screen -> screen.evaluatePrimary(null));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            AccessibilityNodeInfo root = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation().getRootInActiveWindow();
            assertTrue(root != null);
            assertFalse(root.findAccessibilityNodeInfosByText(
                    context.getString(R.string.evaluation_confirm_simulated)).isEmpty());
            assertFalse(root.findAccessibilityNodeInfosByText(
                    context.getString(R.string.evaluation_simulated_instructions)).isEmpty());
        } finally {
            context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
            context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    private static void shell(String command) throws Exception {
        try (ParcelFileDescriptor descriptor = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(command);
             FileInputStream output = new FileInputStream(descriptor.getFileDescriptor())) {
            byte[] buffer = new byte[1024];
            while (output.read(buffer) != -1) { }
        }
    }

    @Test public void publishesFreshMockFixAndDisablesItWhenStale() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        int originalMode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION,
                Process.myUid(), context.getPackageName());
        String original = originalMode == AppOpsManager.MODE_ALLOWED ? "allow"
                : originalMode == AppOpsManager.MODE_IGNORED ? "ignore"
                : originalMode == AppOpsManager.MODE_ERRORED ? "deny" : "default";
        shell("appops set " + context.getPackageName() + " android:mock_location allow");
        try (ServerSocket receiverServer = new ServerSocket(0)) {
            CountDownLatch release = new CountDownLatch(1);
            Thread receiverThread = new Thread(() -> {
                try (Socket socket = receiverServer.accept()) {
                    String body = "GPGGA,120000.00,6000.0000,N,02400.0000,E,5,12,0.8,100.0,M,20.0,M,,";
                    String sentence = String.format(Locale.ROOT, "$%s*%02X\r\n",
                            body, NmeaParser.checksum(body));
                    socket.getOutputStream().write(sentence.getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                    release.await(20, TimeUnit.SECONDS);
                } catch (Exception e) {
                    android.util.Log.e("EvaluationServiceTest", "Receiver failed", e);
                }
            });
            receiverThread.setDaemon(true);
            receiverThread.start();
            new GnssSettings(context).save(GnssSettings.TCP, "127.0.0.1",
                    receiverServer.getLocalPort(), "", true);
            new NtripSettings(context).save(true, false,
                    new NtripConfig("127.0.0.1", 2101, "test", "", "", false));
            CountDownLatch fresh = new CountDownLatch(1);
            CountDownLatch stale = new CountDownLatch(1);
            AtomicReference<String> error = new AtomicReference<>();
            ServiceConnection connection = new ServiceConnection() {
                private boolean seen;
                @Override public void onServiceConnected(ComponentName name, IBinder service) {
                    ((EvaluationService.LocalBinder) service).setListener(new EvaluationService.Listener() {
                        @Override public void onProgress(int index, int count, String mountpoint,
                                MountpointEvaluation.Progress progress, boolean registered, boolean active) {
                            if (registered && active) { seen = true; fresh.countDown(); }
                            if (seen && registered && !active) stale.countDown();
                        }
                        @Override public void onComplete(List<MountpointEvaluation.Result> results) { }
                        @Override public void onError(String message) { error.set(message); }
                    });
                }
                @Override public void onServiceDisconnected(ComponentName name) { }
            };
            Intent intent = evaluationIntent(context, 60.0, 24.0);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent);
                else context.startService(intent);
                assertTrue(context.bindService(intent, connection, 0));
                try {
                    assertTrue("No fresh mock fix", fresh.await(10, TimeUnit.SECONDS));
                    LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
                    Location location = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                    assertTrue(location != null && location.isFromMockProvider());
                    assertEquals(60, location.getLatitude(), 0.000001);
                    assertEquals(24, location.getLongitude(), 0.000001);
                    assertTrue("Mock provider remained active after fix became stale",
                            stale.await(10, TimeUnit.SECONDS));
                    assertNull(error.get());
                } finally {
                    context.unbindService(connection);
                    context.stopService(intent);
                    release.countDown();
                }
            } finally {
                context.getSharedPreferences("gnss", Context.MODE_PRIVATE).edit().clear().commit();
                context.getSharedPreferences("ntrip", Context.MODE_PRIVATE).edit().clear().commit();
            }
        } finally {
            shell("appops set " + context.getPackageName() + " android:mock_location " + original);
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
                                        String mountpoint, MountpointEvaluation.Progress progress,
                                        boolean mockRegistered, boolean mockActive) { }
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
