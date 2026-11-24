package com.github.jjojala.hereish;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.view.View;
import android.widget.TextView;

import com.github.jjojala.hereish.nmea.GnssFix;
import com.github.jjojala.hereish.nmea.Satellite;

public class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST = 1;

    private TextView fixView;
    private View startButton;
    private View stopButton;
    private View gnssButton;
    private View ntripButton;
    private TextView batteryView;
    private View batteryButton;
    private TextView fixAgeView;
    private TextView satelliteSummaryView;
    private TextView mockView;
    private TextView ntripView;
    private TextView receiverView;
    private ForegroundService.LocalBinder binder;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateFixAge();
            updateButtons();
            handler.postDelayed(this, 1000);
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            binder = (ForegroundService.LocalBinder) service;
            binder.setFixListener(MainActivity.this::showFix);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            binder = null;
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        fixView = findViewById(R.id.fix);
        ((android.widget.CheckBox) findViewById(R.id.audio_alerts))
                .setChecked(new AlertSettings(this).isAudioEnabled());
        startButton = findViewById(R.id.start_button);
        stopButton = findViewById(R.id.stop_button);
        gnssButton = findViewById(R.id.gnss_button);
        ntripButton = findViewById(R.id.ntrip_button);
        batteryView = findViewById(R.id.battery_status);
        batteryButton = findViewById(R.id.battery_button);
        fixAgeView = findViewById(R.id.fix_age);
        satelliteSummaryView = findViewById(R.id.satellite_summary);
        mockView = findViewById(R.id.mock_status);
        ntripView = findViewById(R.id.ntrip_status);
        receiverView = findViewById(R.id.receiver_status);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // No BIND_AUTO_CREATE: only observe a service that is already running.
        bindService(new Intent(this, ForegroundService.class), connection, 0);
        handler.post(ticker);
        updateBatteryStatus();
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(ticker);
        unbind();
        super.onStop();
    }

    public void startService(View view) {
        // A foreground service of type "location" requires the permission at start.
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            String[] permissions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
            requestPermissions(permissions, PERMISSION_REQUEST);
            return;
        }
        launchService();
        updateButtons();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    PERMISSION_REQUEST);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED && binder == null) {
            launchService();
        } else if (binder == null) {
            mockView.setText(R.string.location_permission_needed);
        }
    }

    private void launchService() {
        Intent intent = new Intent(this, ForegroundService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        bindService(intent, connection, 0);
    }

    public void allowBackgroundRunning(View view) {
        Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                android.net.Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException e) {
            // some vendor builds lack the direct dialog; the list screen always exists
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    // Settings are read when the service starts, so they are locked while it runs.
    private void updateButtons() {
        boolean running = ForegroundService.isRunning();
        startButton.setEnabled(!running);
        stopButton.setEnabled(running);
        gnssButton.setEnabled(!running);
        ntripButton.setEnabled(!running);
    }

    private void updateBatteryStatus() {
        boolean exempt = KeepAlive.isBatteryExempt(this);
        batteryView.setText(exempt ? R.string.battery_exempt : R.string.battery_not_exempt);
        batteryButton.setVisibility(exempt ? View.GONE : View.VISIBLE);
    }

    public void toggleAudioAlerts(View view) {
        new AlertSettings(this).setAudioEnabled(((android.widget.CheckBox) view).isChecked());
    }

    public void openGnssSettings(View view) {
        startActivity(new Intent(this, GnssSettingsActivity.class));
    }

    public void openNtripSettings(View view) {
        startActivity(new Intent(this, NtripSettingsActivity.class));
    }

    public void openDeveloperOptions(View view) {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
    }

    public void stopService(View view) {
        unbind();
        stopService(new Intent(this, ForegroundService.class));
        fixView.setText(R.string.no_fix);
        mockView.setText("");
        satelliteSummaryView.setText("");
        fixAgeView.setText("");
        ntripView.setText("");
        receiverView.setText("");
        updateButtons();
    }

    private void unbind() {
        if (binder != null) {
            binder.setFixListener(null);
            binder = null;
        }
        try {
            unbindService(connection);
        } catch (IllegalArgumentException ignored) {
            // not bound
        }
    }

    private void showFix(GnssFix fix) {
        fixView.setText(getString(R.string.fix_format, fix.utcTime, fix.latitude,
                fix.longitude, fix.satellites, fix.qualityName(),
                metres(fix.hdop), metres(fix.hAccMeters), metres(fix.vAccMeters)));
        satelliteSummaryView.setText(fix.satellitesInView.isEmpty() ? ""
                : getString(R.string.satellites_format, Satellite.summary(fix.satellitesInView))
                + "\n" + signalText(fix));
        mockView.setText(binder != null && binder.isMockActive()
                ? R.string.mock_active : R.string.mock_inactive);
        receiverView.setText(getString(R.string.receiver_status_format,
                binder != null ? binder.receiverStatus() : ""));
        String ntrip = binder != null ? binder.ntripStatus() : null;
        ntripView.setText(ntrip != null ? ntrip : getString(R.string.ntrip_off));
    }

    private void updateFixAge() {
        if (binder == null || !binder.isFixStale()) {
            fixAgeView.setText("");
            return;
        }
        long age = binder.fixAgeSeconds();
        fixAgeView.setText(age < 0 ? getString(R.string.fix_age_never)
                : getString(R.string.fix_age_stale, age));
    }

    private String signalText(GnssFix fix) {
        int level = Satellite.signalLevel(fix.satellitesInView);
        StringBuilder dots = new StringBuilder();
        for (int i = 1; i <= 5; i++) {
            dots.append(i <= level ? '\u25CF' : '\u25CB');
        }
        return getString(R.string.signal_format, dots,
                getResources().getStringArray(R.array.signal_levels)[level],
                Satellite.averageUsedSnr(fix.satellitesInView));
    }

    private static String metres(double value) {
        return Double.isNaN(value) ? "-" : String.format(java.util.Locale.ROOT, "%.3f", value);
    }
}
