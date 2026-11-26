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
import com.github.jjojala.hereish.ntrip.Mountpoint;
import com.github.jjojala.hereish.ntrip.MountpointHealth;
import com.github.jjojala.hereish.ntrip.MountpointSelector;
import com.github.jjojala.hereish.ntrip.SourcetableParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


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

        /** Seconds since the last valid fix, or -1 if there has been none. */
        public long fixAgeSeconds() {
            long age = fixFreshness.ageMs();
            return age < 0 ? -1 : age / 1000;
        }

        /** True when no valid fix has arrived for a while (or ever). */
        public boolean isFixStale() {
            return fixFreshness.isStale();
        }

        public String receiverStatus() {
            return receiverStatus + " · " + sentenceCount + " NMEA sentences";
        }

        /** Human-readable NTRIP state, or null when NTRIP is off. */
        public String ntripStatus() {
            return ntripStatus;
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
    private static final long CANDIDATE_SWITCH_DELAY_MS = 30_000;

    private final IBinder binder = new LocalBinder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final NmeaParser parser = new NmeaParser();
    private volatile StreamNmeaSource source;
    private volatile String receiverStatus = "";
    private volatile long sentenceCount;
    private MockLocationPublisher mockPublisher;
    private volatile NtripClient ntrip;
    private volatile int ntripGeneration;
    private NtripFailoverPolicy ntripFailoverPolicy;
    private final List<NtripConfig> primaryCandidates = new ArrayList<>();
    private int primaryCandidateIndex;
    private boolean mountpointHealthSuccessRecorded;
    private boolean mountpointHealthFailureRecorded;
    private long ntripBytes;
    private long ntripStreamSinceMs;
    private volatile boolean sendPosition = true;
    private volatile String ntripStatus;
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
    private final Freshness fixFreshness = new Freshness(SystemClock::elapsedRealtime, FIX_STALE_MS);
    private final Freshness ntripFixFreshness = new Freshness(SystemClock::elapsedRealtime, FIX_STALE_MS);
    private boolean staleShown;
    private final Runnable staleCheck = new Runnable() {
        @Override
        public void run() {
            if (fixFreshness.isStale()) {
                alert(alerts.onStale(SystemClock.elapsedRealtime()));
            }
            if (ntripFixFreshness.isStale()) {
                applyNtripFix(0);
            }
            if (fixFreshness.isStale() && !staleShown) {
                staleShown = true;
                mockPublisher.setAvailable(false);
                builder.setSmallIcon(R.drawable.ic_fix_lost)
                        .setContentText(getString(R.string.notification_no_fix))
                        .setStyle(null);
                manager.notify(NOTIFICATION_ID, builder.build());
            }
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
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(openApp)
                .setOngoing(true);
        startForeground(NOTIFICATION_ID, builder.build());

        alertPlayer = new AlertPlayer();
        audioEnabled = new AlertSettings(this).isAudioEnabled();
        keepAlive = new KeepAlive(this);
        keepAlive.acquire();

        mockPublisher = new MockLocationPublisher(this);
        mockPublisher.start();
        mockPublisher.setAvailable(false);

        NtripSettings settings = new NtripSettings(this);
        NtripConfig ntripConfig = settings.load();
        NtripConfig fallbackConfig = settings.loadFallback();
        boolean fallbackAvailable = settings.isFallbackEnabled()
                && fallbackConfig.isComplete();
        ntripFailoverPolicy = new NtripFailoverPolicy(
                fallbackAvailable,
                settings.poorFixTimeoutMs(),
                settings.recoveryStableMs(),
                2);
        sendPosition = settings.sendsPosition();
        if (settings.isEnabled() && ntripConfig.isComplete()) {
            buildPrimaryCandidates(settings, ntripConfig);
            startNtrip(ntripConfig, sendPosition);
        }

        source = new StreamNmeaSource(receiverFactory(), status -> receiverStatus = status);
        sentenceCount = 0;
        acceptingFixes = true;
        source.start(sentence -> {
            sentenceCount++;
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
        int generation = ++ntripGeneration;
        boolean fallback = ntripFailoverPolicy.source() == NtripFailoverPolicy.Source.FALLBACK;
        if (ntrip != null) {
            ntrip.stop();
        }
        mountpointHealthSuccessRecorded = false;
        mountpointHealthFailureRecorded = false;
        ntripBytes = 0;
        ntripStreamSinceMs = -1;
        sendPosition = shouldSendPosition;
        ntripStatus = ntripStatus(config, NtripClient.State.CONNECTING.name(), 0);
        NtripConfig selected = config;
        ntrip = new NtripClient(selected, (data, length) -> {
                    StreamNmeaSource receiver = source;
                    if (generation == ntripGeneration && receiver != null) {
                        receiver.writeRtcm(data, length);
                    }
                },
                (state, bytes, detail) -> mainHandler.post(() -> {
                    if (generation == ntripGeneration && running) {
                        if (state == NtripClient.State.CONNECTED
                                || (state == NtripClient.State.FAILED && detail != null
                                && detail.startsWith(NtripClient.CREDENTIALS_REJECTED))) {
                            boolean rejected = state == NtripClient.State.FAILED;
                            if (fallback) fallbackCredentialsRejected = rejected;
                            else primaryCredentialsRejected = rejected;
                        }
                        ntripStatus = ntripStatus(selected,
                                detail == null ? state.name() : state.name() + " (" + detail + ")",
                                bytes);
                        if (state == NtripClient.State.CONNECTED && bytes > ntripBytes) {
                            ntripBytes = bytes;
                            long now = SystemClock.elapsedRealtime();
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
                            boolean nextCandidate = state == NtripClient.State.FAILED
                                    && detail != null && detail.startsWith("Mountpoint ")
                                    && ntripFailoverPolicy.source() == NtripFailoverPolicy.Source.PRIMARY
                                    && primaryCandidateIndex + 1 < primaryCandidates.size();
                            NtripFailoverPolicy.Action action = ntripFailoverPolicy.connectionFailed(
                                    state == NtripClient.State.FAILED && !nextCandidate,
                                    SystemClock.elapsedRealtime());
                            applyNtripAction(action);
                            if (nextCandidate && action == NtripFailoverPolicy.Action.NONE) {
                                mainHandler.postDelayed(() -> {
                                    if (generation == ntripGeneration && running
                                            && ntripFailoverPolicy.source()
                                            == NtripFailoverPolicy.Source.PRIMARY) {
                                        NtripSettings settings = new NtripSettings(this);
                                        startNtrip(primaryCandidates.get(++primaryCandidateIndex),
                                                settings.sendsPosition());
                                    }
                                }, CANDIDATE_SWITCH_DELAY_MS);
                            }
                        }
                    }
                }));
        ntrip.start();
    }

    private String ntripStatus(NtripConfig config, String state, long bytes) {
        String status = getString(R.string.ntrip_status_format,
                config.host, config.port, config.mountpoint, state, bytes);
        if (primaryCredentialsRejected) {
            status += " · " + getString(R.string.ntrip_primary_credentials_rejected);
        }
        if (fallbackCredentialsRejected) {
            status += " · " + getString(R.string.ntrip_fallback_credentials_rejected);
        }
        return status;
    }

    private void applyNtripFix(int quality) {
        if (ntripFailoverPolicy == null || ntrip == null) {
            return;
        }
        applyNtripAction(ntripFailoverPolicy.observeFix(
                quality, SystemClock.elapsedRealtime()));
    }

    private void applyNtripAction(NtripFailoverPolicy.Action action) {
        NtripSettings settings = new NtripSettings(this);
        if (action == NtripFailoverPolicy.Action.USE_FALLBACK) {
            NtripConfig fallback = settings.loadFallback();
            if (settings.isFallbackEnabled() && fallback.isComplete()) {
                if (!primaryCandidates.isEmpty()) {
                    primaryCandidateIndex = (primaryCandidateIndex + 1) % primaryCandidates.size();
                }
                startNtrip(fallback, settings.fallbackSendsPosition());
            }
        } else if (action == NtripFailoverPolicy.Action.USE_PRIMARY) {
            NtripConfig primary = primaryCandidates.isEmpty()
                    ? settings.load() : primaryCandidates.get(primaryCandidateIndex);
            if (primary.isComplete()) startNtrip(primary, settings.sendsPosition());
        }
    }

    private void buildPrimaryCandidates(NtripSettings settings, NtripConfig primary) {
        primaryCandidates.clear();
        primaryCandidateIndex = 0;
        primaryCandidates.add(primary);
        String key = casterKey(primary);
        String table = settings.loadSourcetable(key);
        if (table.isEmpty()) {
            return;
        }
        double[] position = settings.loadReferencePosition();
        MountpointSelector.Options options = new MountpointSelector.Options();
        options.hasCredentials = primary.user != null && !primary.user.isEmpty();
        options.nowMs = SystemClock.elapsedRealtime();
        Map<String, MountpointHealth> health = new HashMap<>();
        for (Mountpoint mountpoint : SourcetableParser.parse(table)) {
            health.put(MountpointHealth.key(0, mountpoint.name),
                    settings.loadMountpointHealth(key, mountpoint.name));
        }
        options.health = health;
        List<List<Mountpoint>> tables = new ArrayList<>();
        tables.add(SourcetableParser.parse(table));
        for (MountpointSelector.Candidate candidate : MountpointSelector.rank(
                tables, position[0], position[1], options)) {
            Mountpoint mountpoint = candidate.mountpoint;
            NtripConfig candidateConfig = new NtripConfig(
                    primary.host, primary.port, mountpoint.name,
                    primary.user, primary.password, primary.tls);
            boolean duplicate = false;
            for (NtripConfig existing : primaryCandidates) {
                if (existing.mountpoint.equals(candidateConfig.mountpoint)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                primaryCandidates.add(candidateConfig);
            }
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

    private StreamNmeaSource.TransportFactory receiverFactory() {
        GnssSettings gnss = new GnssSettings(this);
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

    private void alert(FixAlerts.Alert alert) {
        if (audioEnabled && alert != FixAlerts.Alert.NONE) {
            alertPlayer.play(alert);
        }
    }

    private void onFix(GnssFix fix, long receivedAt, boolean gga) {
        latestFix = fix;
        if (gga) {
            ntripFixFreshness.touchAt(receivedAt);
            applyNtripFix(fix.quality);
        }
        if (!Double.isNaN(fix.latitude) && !Double.isNaN(fix.longitude)) {
            new NtripSettings(this).saveReferencePosition(fix.latitude, fix.longitude);
        }
        alert(alerts.onFix(fix.quality, SystemClock.elapsedRealtime()));
        fixFreshness.touchAt(receivedAt);
        staleShown = false;
        mockPublisher.publish(fix);
        int[] icons = {R.drawable.ic_fix_lost, R.drawable.ic_fix_gnss,
                R.drawable.ic_fix_float, R.drawable.ic_fix_fixed};
        builder.setSmallIcon(icons[StatusText.iconLevel(fix.quality)])
                .setContentText(StatusText.summary(fix))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(StatusText.details(fix, ntripStatus)));
        manager.notify(NOTIFICATION_ID, builder.build());
        if (fixListener != null) {
            fixListener.onFix(fix);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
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
        source.stop();
        if (ntrip != null) {
            ntrip.stop();
        }
        mockPublisher.stop();
        keepAlive.release();
        alertPlayer.release();
        mainHandler.removeCallbacksAndMessages(null);
        fixListener = null;
        running = false;
        super.onDestroy();
    }
}
