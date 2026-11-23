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

import com.github.jjojala.hereish.nmea.GnssFix;
import com.github.jjojala.hereish.nmea.NmeaParser;
import com.github.jjojala.hereish.nmea.NmeaSource;
import com.github.jjojala.hereish.nmea.SimulatedNmeaSource;
import com.github.jjojala.hereish.ntrip.NtripClient;
import com.github.jjojala.hereish.ntrip.NtripConfig;

import java.util.Locale;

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

    private static final String CHANNEL_ID = "foreground_service";
    private static final int NOTIFICATION_ID = 1;

    private final IBinder binder = new LocalBinder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final NmeaParser parser = new NmeaParser();
    private NmeaSource source;
    private MockLocationPublisher mockPublisher;
    private NtripClient ntrip;
    private volatile String ntripStatus;
    private Notification.Builder builder;
    private NotificationManager manager;
    private FixListener fixListener;
    private GnssFix latestFix;

    @Override
    public void onCreate() {
        super.onCreate();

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
        builder.setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(openApp)
                .setOngoing(true);
        startForeground(NOTIFICATION_ID, builder.build());

        mockPublisher = new MockLocationPublisher(this);
        mockPublisher.start();

        NtripSettings settings = new NtripSettings(this);
        NtripConfig ntripConfig = settings.load();
        if (settings.isEnabled() && ntripConfig.isComplete()) {
            // No receiver to forward to yet: the corrections are only counted.
            ntrip = new NtripClient(ntripConfig, (data, length) -> { },
                    (state, bytes, detail) -> ntripStatus = getString(
                            R.string.ntrip_status_format,
                            detail == null ? state.name() : state.name() + " (" + detail + ")",
                            bytes));
            ntrip.start();
        }

        source = new SimulatedNmeaSource();
        source.start(sentence -> {
            if (ntrip != null && sentence.contains("GGA,")) {
                ntrip.setPosition(sentence);
            }
            GnssFix fix = parser.feed(sentence);
            if (fix != null) {
                mainHandler.post(() -> onFix(fix));
            }
        });
    }

    private void onFix(GnssFix fix) {
        latestFix = fix;
        mockPublisher.publish(fix);
        builder.setContentText(String.format(Locale.ROOT, "%.5f, %.5f",
                fix.latitude, fix.longitude));
        manager.notify(NOTIFICATION_ID, builder.build());
        if (fixListener != null) {
            fixListener.onFix(fix);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        source.stop();
        if (ntrip != null) {
            ntrip.stop();
        }
        mockPublisher.stop();
        mainHandler.removeCallbacksAndMessages(null);
        fixListener = null;
        super.onDestroy();
    }
}
