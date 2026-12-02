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

import com.github.jjojala.hereish.nmea.Freshness;
import com.github.jjojala.hereish.nmea.FixGoal;
import com.github.jjojala.hereish.nmea.CorrectionStatus;
import com.github.jjojala.hereish.nmea.FixAlerts;
import com.github.jjojala.hereish.nmea.GnssFix;
import com.github.jjojala.hereish.nmea.NmeaParser;
import com.github.jjojala.hereish.nmea.StatusText;
import com.github.jjojala.hereish.nmea.StreamNmeaSource;
import com.github.jjojala.hereish.nmea.TcpTransport;
import com.github.jjojala.hereish.nmea.SimulatedTransport;
import com.github.jjojala.hereish.ntrip.NtripClient;
import com.github.jjojala.hereish.ntrip.NtripConfig;
import com.github.jjojala.hereish.ntrip.NtripFailoverPolicy;
import com.github.jjojala.hereish.ntrip.MountpointHealth;

import java.util.ArrayList;
import java.util.List;


public class ForegroundService extends Service {
    public interface FixListener {
        /** Called on the main thread. */
        void onFix(GnssFix fix);
    }

    public class LocalBinder extends Binder {
        /** True while fixes are being published as mock locations. */
        public boolean isMockActive() {
            return mockPublisher.isActive();
        }

        public boolean isMockRegistered() {
            return mockPublisher.isRegistered();
        }

        /** Milliseconds since the last valid fix, or -1 if there has been none. */
        public long fixAgeMs() {
            return fixFreshness.ageMs();
        }

        public boolean isFixAgeStale(long ageMs) {
            return fixFreshness.isStale(ageMs);
        }

        /** True when no valid fix has arrived for a while (or ever). */
        public boolean isFixStale() {
            return fixFreshness.isStale();
        }

        public String receiverStatus() {
            return receiverStatus;
        }

        /** Human-readable NTRIP state, or null when NTRIP is off. */
        public String ntripStatus() {
            return ntripStatus;
        }

        public String receiverConnection() {
            return receiverConnection;
        }

        public boolean receiverDataFresh() {
            long last = lastNmeaReceivedMs;
            return last >= 0 && SystemClock.elapsedRealtime() - last <= RECEIVER_DISPLAY_TIMEOUT_MS;
        }

        public boolean receiverDataLate() {
            return receiverConnectedMs >= 0 && !receiverDataFresh()
                    && SystemClock.elapsedRealtime() - receiverConnectedMs > RECEIVER_DISPLAY_TIMEOUT_MS;
        }

        public FixGoal correctionGoal() {
            return new NtripSettings(ForegroundService.this).fixGoal(activeFallback);
        }

        public boolean correctionFallback() {
            return activeFallback;
        }

        public String correctionSource() {
            return correctionSource;
        }

        public String correctionDetail() {
            return correctionDetail;
        }

        public String correctionCredentialWarning() {
            if (primaryCredentialsRejected) {
                return getString(R.string.ntrip_primary_credentials_rejected);
            }
            if (fallbackCredentialsRejected) {
                return getString(R.string.ntrip_fallback_credentials_rejected);
            }
            return null;
        }

        public CorrectionStatus.State correctionState() {
            return currentCorrectionState();
        }

        /** Registers the listener (or clears it with null); delivers the latest fix at once. */
        public void setFixListener(FixListener listener) {
            fixListener = listener;
            if (listener != null && latestFix != null) {
                listener.onFix(latestFix);
            }
        }
    }

    private static volatile boolean running;

    /** True while the service exists in this process. */
    static boolean isRunning() {
        return running;
    }

    private static final String CHANNEL_ID = "foreground_service";
    private static final int NOTIFICATION_ID = 1;
    // Walking-speed use: a fix older than this no longer says where we are.
    private static final long FIX_STALE_MS = 5_000;
    private static final long STALE_CHECK_MS = 1_000;
    private static final long CORRECTION_DISPLAY_TIMEOUT_MS = 10_000;
    private static final long RECEIVER_DISPLAY_TIMEOUT_MS = 10_000;
    private static final long CANDIDATE_SWITCH_DELAY_MS = 30_000;

    private final IBinder binder = new LocalBinder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final NmeaParser parser = new NmeaParser();
    private volatile StreamNmeaSource source;
    private volatile String receiverStatus = "";
    private String receiverConnection = "Connecting";
    private boolean receiverRetrying;
    private volatile long lastNmeaReceivedMs = -1;
    private long receiverConnectedMs = -1;
    private MockLocationPublisher mockPublisher;
    private volatile NtripClient ntrip;
    private volatile int ntripGeneration;
    private NtripFailoverPolicy ntripFailoverPolicy;
    private final List<NtripConfig> primaryCandidates = new ArrayList<>();
    private int primaryCandidateIndex;
    private final List<NtripConfig> fallbackCandidates = new ArrayList<>();
    private int fallbackCandidateIndex;
    private boolean candidateSwitchPending;
    private boolean mountpointHealthSuccessRecorded;
    private boolean mountpointHealthFailureRecorded;
    private long ntripBytes;
    private long ntripStreamSinceMs;
    private volatile boolean sendPosition = true;
    private volatile String ntripStatus;
    private NtripClient.State correctionConnection = NtripClient.State.STOPPED;
    private String correctionDetail;
    private String correctionSource;
    private long correctionConnectedMs = -1;
    private long correctionLastDataMs = -1;
    private boolean activeFallback;
    private boolean correctionRetrying;
    private boolean ntripConfigurationError;
    private boolean hasGgaFix;
    private int lastGgaQuality;
    private boolean primaryCredentialsRejected;
    private boolean fallbackCredentialsRejected;
    private Notification.Builder builder;
    private NotificationManager manager;
    private FixListener fixListener;
    private GnssFix latestFix;
    private KeepAlive keepAlive;
    private final FixAlerts alerts = new FixAlerts();
    private AlertPlayer alertPlayer;
    private boolean audioEnabled;
    private volatile boolean acceptingFixes;
    private boolean blockedByEvaluation;
    private final Freshness fixFreshness = new Freshness(SystemClock::elapsedRealtime, FIX_STALE_MS);
    private final Freshness ntripFixFreshness = new Freshness(SystemClock::elapsedRealtime, FIX_STALE_MS);
    private boolean staleShown;
    private final Runnable staleCheck = new Runnable() {
        @Override
        public void run() {
            if (fixFreshness.isStale()) {
                alert(alerts.onStale(SystemClock.elapsedRealtime()));
            }
            if (ntrip != null) {
                CorrectionStatus.State correction = currentCorrectionState();
                boolean lost = correction == CorrectionStatus.State.INTERRUPTED
                        || correction == CorrectionStatus.State.FAILED;
                boolean flowing = correction == CorrectionStatus.State.WAITING_FIX
                        || correction == CorrectionStatus.State.STALE
                        || correction == CorrectionStatus.State.READY;
                alert(alerts.onCorrections(flowing, lost, SystemClock.elapsedRealtime()));
            }
            if (ntripFixFreshness.isStale()) {
                applyNtripFix(0);
            }
            if (fixFreshness.isStale() && !staleShown) {
                staleShown = true;
                mockPublisher.setAvailable(false);
            }
            updateNotification();
            mainHandler.postDelayed(this, STALE_CHECK_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;

        manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW));
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        PendingIntent openApp = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.setSmallIcon(R.drawable.ic_fix_lost)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setContentTitle(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME)
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(openApp)
                .setOngoing(true);
        startForeground(NOTIFICATION_ID, builder.build());
        if (EvaluationService.isRunning()) {
            blockedByEvaluation = true;
            stopSelf();
            return;
        }

        alertPlayer = new AlertPlayer();
        audioEnabled = new AlertSettings(this).isAudioEnabled();
        keepAlive = new KeepAlive(this);
        keepAlive.acquire();

        mockPublisher = new MockLocationPublisher(this);
        mockPublisher.start();
        mockPublisher.setAvailable(false);

        NtripSettings settings = new NtripSettings(this);
        if (settings.isEnabled()) {
            alerts.setGoal(settings.fixGoal(false), false);
        }
        NtripConfig ntripConfig = settings.load();
        NtripConfig fallbackConfig = settings.loadFallback();
        boolean fallbackAvailable = settings.isFallbackEnabled()
                && fallbackConfig.isComplete();
        ntripFailoverPolicy = new NtripFailoverPolicy(
                fallbackAvailable,
                settings.poorFixTimeoutMs(),
                settings.recoveryStableMs(),
                settings.fixGoal(false).ordinal() + 1,
                settings.fixGoal(true).ordinal() + 1);
        sendPosition = settings.sendsPosition();
        if (settings.isEnabled() && ntripConfig.isComplete()) {
            buildPrimaryCandidates(settings, ntripConfig);
            if (fallbackAvailable) {
                buildFallbackCandidates(settings, fallbackConfig);
            }
            startNtrip(primaryCandidates.get(0), sendPosition);
        } else if (settings.isEnabled()) {
            ntripConfigurationError = true;
            correctionDetail = getString(R.string.ntrip_incomplete);
        }

        GnssSettings gnssSettings = new GnssSettings(this);
        String transport = receiverName(gnssSettings.source());
        receiverStatus = StatusText.receiverStatus(transport, "Connecting");
        source = new StreamNmeaSource(receiverFactory(gnssSettings), status -> {
            if (!"Connected".equals(status)) lastNmeaReceivedMs = -1;
            mainHandler.post(() -> {
                if (running) {
                    if (status != null && status.startsWith("Disconnected:")) receiverRetrying = true;
                    if ("Connected".equals(status)) receiverRetrying = false;
                    receiverConnection = receiverRetrying && "Connecting".equals(status)
                            ? "Retrying (transient failure)" : receiverConnectionState(status);
                    receiverConnectedMs = "Connected".equals(receiverConnection)
                            ? SystemClock.elapsedRealtime() : -1;
                    receiverStatus = StatusText.receiverStatus(transport, receiverConnection);
                    updateNotification();
                }
            });
        });
        acceptingFixes = true;
        source.start(sentence -> {
            lastNmeaReceivedMs = SystemClock.elapsedRealtime();
            if (ntrip != null && sendPosition && sentence.contains("GGA,")) {
                ntrip.setPosition(sentence);
            }
            GnssFix fix = parser.feed(sentence);
            if (fix != null) {
                long receivedAt = SystemClock.elapsedRealtime();
                boolean gga = sentence.length() >= 6 && sentence.substring(3, 6).equals("GGA");
                mainHandler.post(() -> {
                    if (acceptingFixes && SystemClock.elapsedRealtime() - receivedAt <= FIX_STALE_MS) {
                        onFix(fix, receivedAt, gga);
                    }
                });
            }
        });
        mainHandler.postDelayed(staleCheck, STALE_CHECK_MS);
    }

    private void startNtrip(NtripConfig config, boolean shouldSendPosition) {
        candidateSwitchPending = false;
        int generation = ++ntripGeneration;
        correctionSource = config.sourceLabel();
        boolean fallback = ntripFailoverPolicy.source() == NtripFailoverPolicy.Source.FALLBACK;
        if (fallback != activeFallback) {
            alerts.setGoal(new NtripSettings(this).fixGoal(fallback), fallback);
        }
        activeFallback = fallback;
        correctionConnection = NtripClient.State.CONNECTING;
        correctionDetail = null;
        correctionConnectedMs = -1;
        correctionLastDataMs = -1;
        correctionRetrying = false;
        if (ntrip != null) {
            ntrip.stop();
        }
        mountpointHealthSuccessRecorded = false;
        mountpointHealthFailureRecorded = false;
        ntripBytes = 0;
        ntripStreamSinceMs = -1;
        sendPosition = shouldSendPosition;
        ntripStatus = formatNtripStatus(config, NtripClient.State.CONNECTING, 0, null);
        NtripConfig selected = config;
        ntrip = new NtripClient(selected, (data, length) -> {
                    StreamNmeaSource receiver = source;
                    if (generation == ntripGeneration && receiver != null) {
                        receiver.writeRtcm(data, length);
                    }
                },
                new NtripClient.StatusListener() {
                @Override
                public void onSourcetable(String table) {
                    mainHandler.post(() -> {
                        if (generation != ntripGeneration || !running) return;
                        NtripSettings settings = new NtripSettings(ForegroundService.this);
                        if (fallback) {
                            settings.saveFallbackSourcetable(casterKey(selected), table);
                        } else {
                            settings.saveSourcetable(casterKey(selected), table);
                        }
                    });
                }

                @Override
                public void onStatus(NtripClient.State state, long bytes, String detail) {
                mainHandler.post(() -> {
                    if (generation == ntripGeneration && running) {
                        if (state != correctionConnection) {
                            if (state == NtripClient.State.CONNECTED) {
                                correctionConnectedMs = SystemClock.elapsedRealtime();
                            } else {
                                correctionConnectedMs = -1;
                                correctionLastDataMs = -1;
                            }
                        }
                        correctionConnection = state;
                        if (state == NtripClient.State.WAITING) correctionRetrying = true;
                        if (detail != null || !correctionRetrying) correctionDetail = detail;
                        if (state == NtripClient.State.CONNECTED
                                || (state == NtripClient.State.FAILED && detail != null
                                && detail.startsWith(NtripClient.CREDENTIALS_REJECTED))) {
                            boolean rejected = state == NtripClient.State.FAILED;
                            if (fallback) fallbackCredentialsRejected = rejected;
                            else primaryCredentialsRejected = rejected;
                        }
                        ntripStatus = formatNtripStatus(selected, state, bytes, detail);
                        if (state == NtripClient.State.CONNECTED && bytes > ntripBytes) {
                            ntripBytes = bytes;
                            long now = SystemClock.elapsedRealtime();
                            correctionLastDataMs = now;
                            correctionRetrying = false;
                            correctionDetail = null;
                            if (ntripStreamSinceMs < 0) ntripStreamSinceMs = now;
                            ntripFailoverPolicy.streamReceived(now);
                            if (!mountpointHealthSuccessRecorded
                                    && now - ntripStreamSinceMs >= 30_000) {
                                mountpointHealthSuccessRecorded = true;
                                recordMountpointHealth(selected, true);
                            }
                        } else if (state == NtripClient.State.FAILED
                                || state == NtripClient.State.WAITING) {
                            ntripStreamSinceMs = -1;
                            if (!mountpointHealthFailureRecorded) {
                                mountpointHealthFailureRecorded = true;
                                recordMountpointHealth(selected, false);
                            }
                            boolean unavailable = detail != null && detail.startsWith("Mountpoint ");
                            List<NtripConfig> candidates = fallback
                                    ? fallbackCandidates : primaryCandidates;
                            int candidateIndex = fallback ? fallbackCandidateIndex : primaryCandidateIndex;
                            boolean nextCandidate = unavailable && candidateIndex + 1 < candidates.size();
                            long now = SystemClock.elapsedRealtime();
                            NtripFailoverPolicy.Action action = unavailable
                                    ? ntripFailoverPolicy.mountpointUnavailable(nextCandidate,
                                            state == NtripClient.State.FAILED, now)
                                    : ntripFailoverPolicy.connectionFailed(
                                            state == NtripClient.State.FAILED, now,
                                            candidateIndex + 1 < candidates.size());
                            applyNtripAction(action);
                            boolean cycleCandidates = unavailable && !nextCandidate;
                            if ((nextCandidate || cycleCandidates)
                                    && action == NtripFailoverPolicy.Action.NONE) {
                                int switchGeneration = ++ntripGeneration;
                                candidateSwitchPending = true;
                                ntrip.stop();
                                mainHandler.postDelayed(() -> {
                                    if (switchGeneration == ntripGeneration && running
                                            && ntripFailoverPolicy.source()
                                            == (fallback ? NtripFailoverPolicy.Source.FALLBACK
                                            : NtripFailoverPolicy.Source.PRIMARY)) {
                                        NtripSettings settings = new NtripSettings(ForegroundService.this);
                                        if (nextCandidate) {
                                            ntripFailoverPolicy.candidateChanged(
                                                    SystemClock.elapsedRealtime());
                                        } else {
                                            ntripFailoverPolicy.restartCandidates(
                                                    SystemClock.elapsedRealtime());
                                        }
                                        if (fallback) {
                                            fallbackCandidateIndex = nextCandidate
                                                    ? fallbackCandidateIndex + 1 : 0;
                                            startNtrip(fallbackCandidates.get(fallbackCandidateIndex),
                                                    settings.fallbackSendsPosition());
                                        } else {
                                            primaryCandidateIndex = nextCandidate
                                                    ? primaryCandidateIndex + 1 : 0;
                                            startNtrip(primaryCandidates.get(primaryCandidateIndex),
                                                    settings.sendsPosition());
                                        }
                                    }
                                }, CANDIDATE_SWITCH_DELAY_MS);
                            }
                        }
                        updateNotification();
                    }
                });
                }
                });
        ntrip.start();
    }

    private String formatNtripStatus(NtripConfig config, NtripClient.State state, long bytes,
                                     String detail) {
        String tier = ntripFailoverPolicy.source() == NtripFailoverPolicy.Source.FALLBACK
                ? "Fallback source" : "Primary source";
        String connection;
        switch (state) {
            case CONNECTED: connection = "Connected"; break;
            case WAITING: connection = "Retrying (transient failure)"; break;
            case FAILED: connection = "Fatal failure"; break;
            case STOPPED: connection = "Stopped"; break;
            default: connection = "Connecting"; break;
        }
        if (detail != null) connection += " (" + detail + ")";
        String status = StatusText.ntripStatus(tier, config.host, config.port, config.mountpoint,
                connection, bytes);
        if (primaryCredentialsRejected) {
            status += " · " + getString(R.string.ntrip_primary_credentials_rejected);
        }
        if (fallbackCredentialsRejected) {
            status += " · " + getString(R.string.ntrip_fallback_credentials_rejected);
        }
        return status;
    }

    private static String receiverConnectionState(String status) {
        if ("Connected".equals(status)) {
            return "Connected";
        }
        if (status != null && status.startsWith("Disconnected:")) {
            return "Retrying (transient failure)";
        }
        if ("Stopped".equals(status)) {
            return "Stopped";
        }
        return "Connecting";
    }

    private void applyNtripFix(int quality) {
        if (ntripFailoverPolicy == null || ntrip == null || candidateSwitchPending) {
            return;
        }
        List<NtripConfig> candidates = activeFallback ? fallbackCandidates : primaryCandidates;
        int index = activeFallback ? fallbackCandidateIndex : primaryCandidateIndex;
        applyNtripAction(ntripFailoverPolicy.observeFix(
                quality, SystemClock.elapsedRealtime(), index + 1 < candidates.size(),
                candidates.size() > 1));
    }

    private void applyNtripAction(NtripFailoverPolicy.Action action) {
        NtripSettings settings = new NtripSettings(this);
        if (action == NtripFailoverPolicy.Action.USE_NEXT_MOUNTPOINT
                || action == NtripFailoverPolicy.Action.RESTART_MOUNTPOINTS) {
            if (activeFallback) {
                fallbackCandidateIndex = action == NtripFailoverPolicy.Action.RESTART_MOUNTPOINTS
                        ? 0 : fallbackCandidateIndex + 1;
                startNtrip(fallbackCandidates.get(fallbackCandidateIndex),
                        settings.fallbackSendsPosition());
            } else {
                primaryCandidateIndex = action == NtripFailoverPolicy.Action.RESTART_MOUNTPOINTS
                        ? 0 : primaryCandidateIndex + 1;
                startNtrip(primaryCandidates.get(primaryCandidateIndex),
                        settings.sendsPosition());
            }
        } else if (action == NtripFailoverPolicy.Action.USE_FALLBACK) {
            NtripConfig fallback = settings.loadFallback();
            if (settings.isFallbackEnabled() && fallback.isComplete()) {
                primaryCandidateIndex = 0;
                buildFallbackCandidates(settings, fallback);
                startNtrip(fallbackCandidates.get(0), settings.fallbackSendsPosition());
            }
        } else if (action == NtripFailoverPolicy.Action.USE_PRIMARY) {
            NtripConfig primary = settings.load();
            buildPrimaryCandidates(settings, primary);
            if (primary.isComplete()) startNtrip(primaryCandidates.get(0), settings.sendsPosition());
        }
    }

    private void buildPrimaryCandidates(NtripSettings settings, NtripConfig primary) {
        primaryCandidates.clear();
        primaryCandidateIndex = 0;
        addCandidates(primaryCandidates, primary, settings.loadMountpoints(false));
    }

    private void buildFallbackCandidates(NtripSettings settings, NtripConfig fallback) {
        fallbackCandidates.clear();
        fallbackCandidateIndex = 0;
        addCandidates(fallbackCandidates, fallback, settings.loadMountpoints(true));
    }

    private void addCandidates(List<NtripConfig> candidates, NtripConfig profile,
                               List<String> names) {
        for (String name : names) {
            candidates.add(new NtripConfig(profile.host, profile.port, name,
                    profile.user, profile.password, profile.tls));
        }
    }

    private void recordMountpointHealth(NtripConfig config, boolean success) {
        NtripSettings settings = new NtripSettings(this);
        String casterKey = casterKey(config);
        MountpointHealth health =
                settings.loadMountpointHealth(casterKey, config.mountpoint);
        long now = SystemClock.elapsedRealtime();
        if (success) {
            health.recordSuccess(now);
        } else {
            health.recordFailure(now, 30_000);
        }
        settings.saveMountpointHealth(casterKey, config.mountpoint, health);
    }

    private static String casterKey(NtripConfig config) {
        return (config.tls ? "tls://" : "ntrip://")
                + config.host + ":" + config.port;
    }

    private String receiverName(String source) {
        switch (source) {
            case GnssSettings.TCP: return "TCP receiver";
            case GnssSettings.BLUETOOTH: return "Bluetooth receiver";
            default: return "Simulator";
        }
    }

    private StreamNmeaSource.TransportFactory receiverFactory(GnssSettings gnss) {
        switch (gnss.source()) {
            case GnssSettings.TCP:
                return attempt -> TcpTransport.open(gnss.tcpHost(), gnss.tcpPort(), attempt);
            case GnssSettings.BLUETOOTH:
                return attempt -> BluetoothSppTransport.open(
                        gnss.bluetoothAddress(), gnss.bluetoothSecure(), attempt);
            default:
                return attempt -> new SimulatedTransport();
        }
    }

    private CorrectionStatus.State currentCorrectionState() {
        if (ntripConfigurationError || correctionConnection == NtripClient.State.FAILED) {
            return CorrectionStatus.State.FAILED;
        }
        boolean connected = correctionConnection == NtripClient.State.CONNECTED;
        long now = SystemClock.elapsedRealtime();
        boolean dataFresh = CorrectionStatus.dataFresh(
                correctionLastDataMs, now, CORRECTION_DISPLAY_TIMEOUT_MS);
        if (correctionRetrying || (connected && CorrectionStatus.dataInterrupted(
                correctionConnectedMs, correctionLastDataMs, now, CORRECTION_DISPLAY_TIMEOUT_MS))) {
            return CorrectionStatus.State.INTERRUPTED;
        }
        return CorrectionStatus.classify(ntrip != null,
                correctionConnection == NtripClient.State.CONNECTING, connected,
                correctionConnection == NtripClient.State.FAILED, dataFresh,
                ntripFixFreshness.isStale(), hasGgaFix, lastGgaQuality,
                new NtripSettings(this).fixGoal(activeFallback));
    }

    private void alert(FixAlerts.Alert alert) {
        if (audioEnabled && alert != FixAlerts.Alert.NONE) {
            alertPlayer.play(alert);
        }
    }

    private void onFix(GnssFix fix, long receivedAt, boolean gga) {
        latestFix = fix;
        alert(alerts.onFix(fix.quality, SystemClock.elapsedRealtime(), gga));
        if (gga) {
            ntripFixFreshness.touchAt(receivedAt);
            hasGgaFix = true;
            lastGgaQuality = fix.quality;
            applyNtripFix(fix.quality);
        }
        if (!Double.isNaN(fix.latitude) && !Double.isNaN(fix.longitude)) {
            new NtripSettings(this).saveReferencePosition(fix.latitude, fix.longitude);
        }
        fixFreshness.touchAt(receivedAt);
        staleShown = false;
        mockPublisher.publish(fix);
        updateNotification();
        if (fixListener != null) {
            fixListener.onFix(fix);
        }
    }

    private void updateNotification() {
        long age = fixFreshness.ageMs();
        long ageSeconds = age < 0 ? -1 : age / 1000;
        boolean stale = fixFreshness.isStale();
        int icon = R.drawable.ic_fix_lost;
        if (latestFix != null && !stale) {
            switch (StatusText.iconLevel(latestFix.quality)) {
                case 3: icon = R.drawable.ic_fix_fixed; break;
                case 2: icon = R.drawable.ic_fix_float; break;
                case 1: icon = R.drawable.ic_fix_gnss; break;
                default: break;
            }
        }
        builder.setSmallIcon(icon)
                .setContentText(StatusText.summary(latestFix, ageSeconds, stale))
                .setStyle(new Notification.BigTextStyle().bigText(StatusText.diagnostics(
                        latestFix, ageSeconds, stale, receiverStatus, ntripStatus,
                        BuildConfig.VERSION_NAME)));
        manager.notify(NOTIFICATION_ID, builder.build());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (blockedByEvaluation) return START_NOT_STICKY;
        // Sticky: if the system kills the process, it restarts the service (null intent).
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        acceptingFixes = false;
        ntripGeneration++;
        if (source != null) source.stop();
        if (ntrip != null) {
            ntrip.stop();
        }
        if (mockPublisher != null) mockPublisher.stop();
        if (keepAlive != null) keepAlive.release();
        if (alertPlayer != null) alertPlayer.release();
        mainHandler.removeCallbacksAndMessages(null);
        fixListener = null;
        running = false;
        super.onDestroy();
    }
}
