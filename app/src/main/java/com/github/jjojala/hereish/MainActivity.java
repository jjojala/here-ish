// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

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
import android.app.AlertDialog;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import com.github.jjojala.hereish.nmea.GnssFix;
import com.github.jjojala.hereish.nmea.Satellite;
import com.github.jjojala.hereish.nmea.StatusText;
import com.github.jjojala.hereish.BuildConfig;

import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST = 1;

    private TextView fixView;
    private TextView batteryView;
    private TextView fixAgeView;
    private TextView satelliteSummaryView;
    private TextView mockView;
    private TextView ntripView;
    private TextView receiverView;
    private TextView versionView;
    private ForegroundService.LocalBinder binder;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateFixAge();
            updateStatusLines();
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
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(true);
        }
        AppActionBar.configure(this, R.string.app_name, false);
        fixView = findViewById(R.id.fix);
        batteryView = findViewById(R.id.battery_status);
        fixAgeView = findViewById(R.id.fix_age);
        satelliteSummaryView = findViewById(R.id.satellite_summary);
        mockView = findViewById(R.id.mock_status);
        ntripView = findViewById(R.id.ntrip_status);
        receiverView = findViewById(R.id.receiver_status);
        versionView = findViewById(R.id.app_version);
        versionView.setText(StatusText.appVersion(BuildConfig.VERSION_NAME));
        if (getActionBar() != null && getActionBar().isShowing()) {
            versionView.setVisibility(View.GONE);
        }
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

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_actions, menu);
        updateButtons();
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean running = ForegroundService.isRunning();
        MenuItem toggle = menu.findItem(R.id.action_toggle);
        toggle.setTitle(running ? R.string.stop_service : R.string.start_service);
        toggle.setIcon(running ? android.R.drawable.ic_media_pause
                : android.R.drawable.ic_media_play);
        menu.findItem(R.id.action_settings).setEnabled(!running);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_toggle) {
            toggleService();
            return true;
        }
        if (id == R.id.action_settings) {
            openSettings(null);
            return true;
        }
        if (id == R.id.action_info) {
            showInfo();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public void startService(View view) {
        ArrayList<String> missing = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (GnssSettings.BLUETOOTH.equals(new GnssSettings(this).source())
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), PERMISSION_REQUEST);
            return;
        }
        launchService();
        updateButtons();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean locationGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean bluetoothGranted = !GnssSettings.BLUETOOTH.equals(new GnssSettings(this).source())
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
        if (locationGranted && bluetoothGranted && binder == null) {
            launchService();
        } else if (!locationGranted && binder == null) {
            mockView.setText(R.string.location_permission_needed);
        } else if (!bluetoothGranted && binder == null) {
            receiverView.setText(R.string.bluetooth_permission_needed);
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
        invalidateOptionsMenu();
    }

    private void toggleService() {
        if (ForegroundService.isRunning()) {
            stopService((View) null);
        } else {
            startService((View) null);
        }
    }

    private void showInfo() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setIcon(R.drawable.ic_launcher)
                .setMessage(AppInfo.descriptionWithVersion(
                        getString(R.string.description), BuildConfig.VERSION_NAME,
                        getString(R.string.license_notice)))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void updateBatteryStatus() {
        boolean exempt = KeepAlive.isBatteryExempt(this);
        batteryView.setText(exempt ? R.string.battery_exempt : R.string.battery_not_exempt);
        batteryView.setClickable(!exempt);
    }

    public void openSettings(View view) {
        startActivity(new Intent(this, SettingsActivity.class));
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
        updateStatusLines();
    }

    private void updateStatusLines() {
        if (binder == null) {
            return;
        }
        mockView.setText(binder.isMockActive() ? R.string.mock_active : R.string.mock_inactive);
        receiverView.setText(binder.receiverStatus());
        String ntrip = binder.ntripStatus();
        ntripView.setText(ntrip != null ? ntrip : getString(R.string.ntrip_off));
    }

    private void updateFixAge() {
        if (binder == null) {
            fixAgeView.setText("");
            return;
        }
        long age = binder.fixAgeSeconds();
        fixAgeView.setText(StatusText.fixAge(age, binder.isFixStale()));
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
