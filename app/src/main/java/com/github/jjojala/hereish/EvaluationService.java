// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import com.github.jjojala.hereish.nmea.GnssFix;
import com.github.jjojala.hereish.nmea.Freshness;
import com.github.jjojala.hereish.nmea.NmeaParser;
import com.github.jjojala.hereish.nmea.StreamNmeaSource;
import com.github.jjojala.hereish.nmea.TcpTransport;
import com.github.jjojala.hereish.ntrip.MountpointEvaluation;
import com.github.jjojala.hereish.ntrip.NtripClient;
import com.github.jjojala.hereish.ntrip.NtripConfig;

import java.util.List;

/** Temporary foreground receiver connection for a settings-only evaluation. */
public final class EvaluationService extends Service {
    private static volatile boolean running;
    static boolean isRunning() { return running; }
    static final String EXTRA_FALLBACK = "fallback";
    static final String EXTRA_LATITUDE = "latitude";
    static final String EXTRA_LONGITUDE = "longitude";
    private static final String CHANNEL = "mountpoint_evaluation";
    private static final int NOTIFICATION_ID = 2;
    private static final long FIX_STALE_MS = 5_000;

    interface Listener {
        void onProgress(int index, int count, String mountpoint, MountpointEvaluation.Progress progress,
                        boolean mockRegistered, boolean mockActive);
        void onComplete(List<MountpointEvaluation.Result> results);
        void onError(String message);
    }

    final class LocalBinder extends Binder {
        void setListener(Listener value) {
            listener = value;
            if (listener != null && startupError != null) listener.onError(startupError);
            else if (listener != null && evaluation != null) {
                if (evaluation.complete()) listener.onComplete(evaluation.results());
                else progress();
            }
        }

        void skip(int index) {
            if (evaluation == null || evaluation.complete() || evaluation.currentIndex() != index) return;
            long now = SystemClock.elapsedRealtime();
            evaluation.skip(now);
            advance(now);
        }

        boolean finishEarly(int index) {
            if (evaluation == null || evaluation.complete() || evaluation.currentIndex() != index) return false;
            long now = SystemClock.elapsedRealtime();
            if (evaluation.progress(now).remainingSeconds == 0 && evaluation.tick(now)) {
                advance(now);
                return true;
            }
            if (!evaluation.finishEarly(now)) {
                progress();
                return false;
            }
            advance(now);
            return true;
        }
    }

    private final LocalBinder binder = new LocalBinder();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final NmeaParser parser = new NmeaParser();
    private Listener listener;
    private StreamNmeaSource receiver;
    private volatile NtripClient client;
    private volatile int generation;
    private MountpointEvaluation evaluation;
    private NtripConfig profile;
    private boolean sendPosition;
    private KeepAlive keepAlive;
    private String lastEpoch;
    private String startupError;
    private long bytes;
    private MockLocationPublisher mockPublisher;
    private final Freshness fixFreshness = new Freshness(SystemClock::elapsedRealtime, FIX_STALE_MS);
    private Notification.Builder notification;
    private NotificationManager notificationManager;
    private int mockState = -1;
    private EvaluationAudio evaluationAudio;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (evaluation == null) return;
            if (mockPublisher != null && fixFreshness.isStale()) mockPublisher.setAvailable(false);
            if (evaluation.tick(SystemClock.elapsedRealtime())
                    && !advance(SystemClock.elapsedRealtime())) return;
            progress();
            handler.postDelayed(this, 1_000);
        }
    };

    private boolean advance(long now) {
        evaluationAudio.advance(evaluation.complete());
        if (evaluation.complete()) {
            handler.removeCallbacks(tick);
            closeConnections();
            updateNotification();
            if (listener != null) {
                listener.onComplete(evaluation.results());
                stopSelf();
            }
            return false;
        }
        evaluation.beginNext(now);
        connectCurrent();
        return true;
    }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    getString(R.string.evaluation_title), NotificationManager.IMPORTANCE_LOW));
        }
        notification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent openSettings = new Intent(this, SettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 0, openSettings,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        startForeground(NOTIFICATION_ID, notification.setSmallIcon(R.drawable.ic_fix_lost)
                .setContentTitle(getString(R.string.evaluation_title))
                .setContentText(getString(R.string.evaluation_notification))
                .setContentIntent(open)
                .setOngoing(true).setVisibility(Notification.VISIBILITY_SECRET).build());
        keepAlive = new KeepAlive(this);
        keepAlive.acquire();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || evaluation != null || ForegroundService.isRunning()) {
            fail(getString(R.string.evaluation_start_failed));
            return START_NOT_STICKY;
        }
        boolean fallback = intent.getBooleanExtra(EXTRA_FALLBACK, false);
        NtripSettings settings = new NtripSettings(this);
        profile = fallback ? settings.loadFallback() : settings.load();
        List<String> names = settings.loadMountpoints(fallback);
        GnssSettings gnss = new GnssSettings(this);
        if (!profile.isComplete() || names.isEmpty()
                || (!GnssSettings.TCP.equals(gnss.source())
                && !GnssSettings.BLUETOOTH.equals(gnss.source()))) {
            fail(getString(R.string.evaluation_start_failed));
            return START_NOT_STICKY;
        }
        try {
            evaluation = new MountpointEvaluation(names,
                    intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN),
                    intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN),
                    settings.fixGoal(fallback).ordinal() + 1, SystemClock.elapsedRealtime());
        } catch (IllegalArgumentException e) {
            fail(getString(R.string.evaluation_invalid_reference));
            return START_NOT_STICKY;
        }
        evaluationAudio = new EvaluationAudio(new AlertSettings(this).isAudioEnabled(),
                AlertPlayer::playEvaluation);
        mockPublisher = new MockLocationPublisher(this);
        if (mockPublisher.start()) mockPublisher.setAvailable(false);
        updateNotification();
        sendPosition = fallback ? settings.fallbackSendsPosition() : settings.sendsPosition();
        StreamNmeaSource.TransportFactory factory = GnssSettings.TCP.equals(gnss.source())
                ? attempt -> TcpTransport.open(gnss.tcpHost(), gnss.tcpPort(), attempt)
                : attempt -> BluetoothSppTransport.open(
                        gnss.bluetoothAddress(), gnss.bluetoothSecure(), attempt);
        receiver = new StreamNmeaSource(factory, status -> {
            if (!"Connected".equals(status)) handler.post(() -> {
                if (evaluation != null && !evaluation.complete()) {
                    evaluation.receiverDisconnected();
                    fixFreshness.reset();
                    mockPublisher.setAvailable(false);
                    progress();
                }
            });
        });
        receiver.start(sentence -> {
            NtripClient active = client;
            if (active != null && sendPosition && sentence.contains("GGA,")) active.setPosition(sentence);
            GnssFix fix = parser.feed(sentence);
            long now = SystemClock.elapsedRealtime();
            int currentGeneration = generation;
            if (fix != null) {
                handler.post(() -> {
                    long age = SystemClock.elapsedRealtime() - now;
                    if (currentGeneration == generation && evaluation != null
                            && !evaluation.complete() && age >= 0 && age <= FIX_STALE_MS) {
                        fixFreshness.touchAt(now);
                        mockPublisher.publish(fix);
                        updateNotification();
                    }
                });
            }
            if (sentence.length() < 7 || !sentence.substring(3, 6).equals("GGA")
                    || !NmeaParser.isValid(sentence)) return;
            String[] fields = sentence.substring(1, sentence.lastIndexOf('*')).split(",", -1);
            if (fields.length < 7) return;
            if ("0".equals(fields[6]) || fix == null) {
                handler.post(() -> {
                    if (currentGeneration == generation && evaluation != null && !evaluation.complete()) {
                        evaluation.receiverDisconnected();
                        fixFreshness.reset();
                        mockPublisher.setAvailable(false);
                        progress();
                    }
                });
            } else {
                String epoch = fields[1];
                handler.post(() -> {
                    if (currentGeneration == generation && evaluation != null && !evaluation.complete()
                            && !epoch.isEmpty() && !epoch.equals(lastEpoch)) {
                        lastEpoch = epoch;
                        evaluation.fix(fix.latitude, fix.longitude, fix.quality, now);
                    }
                });
            }
        });
        connectCurrent();
        handler.postDelayed(tick, 1_000);
        return START_NOT_STICKY;
    }

    private void connectCurrent() {
        int currentGeneration = ++generation;
        if (client != null) client.stop();
        lastEpoch = null;
        bytes = 0;
        NtripConfig config = new NtripConfig(profile.host, profile.port,
                evaluation.currentMountpoint(), profile.user, profile.password, profile.tls);
        client = new NtripClient(config, (data, length) -> {
            StreamNmeaSource active = receiver;
            if (currentGeneration == generation && active != null) active.writeRtcm(data, length);
        }, (state, total, detail) -> handler.post(() -> {
            if (currentGeneration != generation || evaluation == null) return;
            if (state == NtripClient.State.CONNECTED && total > bytes) {
                bytes = total;
                evaluation.data(SystemClock.elapsedRealtime());
            } else if (state == NtripClient.State.WAITING || state == NtripClient.State.FAILED) {
                evaluation.disconnected(detail);
            }
        }));
        client.start();
        progress();
    }

    private void progress() {
        updateNotification();
        if (listener != null && evaluation != null && !evaluation.complete()) {
            listener.onProgress(evaluation.currentIndex() + 1, evaluation.count(),
                    evaluation.currentMountpoint(), evaluation.progress(SystemClock.elapsedRealtime()),
                    mockPublisher != null && mockPublisher.isRegistered(),
                    mockPublisher != null && mockPublisher.isActive());
        }
    }

    private void updateNotification() {
        int state = evaluation != null && evaluation.complete() ? 3
                : mockPublisher == null || !mockPublisher.isRegistered() ? 0
                : mockPublisher.isActive() ? 2 : 1;
        if (state == mockState) return;
        mockState = state;
        int text = state == 3 ? R.string.evaluation_notification_complete
                : state == 2 ? R.string.evaluation_mock_active
                : state == 1 ? R.string.evaluation_mock_waiting : R.string.evaluation_mock_unavailable;
        notificationManager.notify(NOTIFICATION_ID, notification.setContentText(getString(text)).build());
    }

    private void fail(String message) {
        startupError = message;
        if (listener != null) listener.onError(message);
        handler.postDelayed(this::stopSelf, 5_000);
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    private void closeConnections() {
        generation++;
        if (client != null) { client.stop(); client = null; }
        if (receiver != null) { receiver.stop(); receiver = null; }
        if (mockPublisher != null) mockPublisher.stop();
        if (keepAlive != null) { keepAlive.release(); keepAlive = null; }
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        evaluation = null;
        closeConnections();
        listener = null;
        running = false;
        super.onDestroy();
    }
}
