// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.app.AlertDialog;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.github.jjojala.hereish.ntrip.NtripConfig;
import com.github.jjojala.hereish.nmea.FixGoal;
import com.github.jjojala.hereish.ntrip.Mountpoint;
import com.github.jjojala.hereish.ntrip.MountpointSelector;
import com.github.jjojala.hereish.ntrip.SourcetableFetcher;
import com.github.jjojala.hereish.ntrip.SourcetableParser;
import com.github.jjojala.hereish.BuildConfig;

import java.util.ArrayList;
import java.util.List;

/** All settings in one screen: receiver, NTRIP, alerts and system. Saved together. */
public class SettingsActivity extends Activity {
    private RadioButton simulated;
    private RadioButton tcp;
    private RadioButton bluetooth;
    private EditText tcpHost;
    private EditText tcpPort;
    private Spinner devices;
    private final List<String> addresses = new ArrayList<>();

    private CheckBox ntripEnabled;
    private CheckBox ntripTls;
    private CheckBox ntripSendGga;
    private CheckBox btSecure;
    private EditText ntripHost;
    private EditText ntripPort;
    private EditText ntripMountpoint;
    private Spinner ntripMountpoints;
    private Spinner ntripFixGoal;
    private TextView ntripMountpointStatus;
    private EditText ntripUser;
    private EditText ntripPassword;
    private final List<Mountpoint> mountpoints = new ArrayList<>();
    private CheckBox ntripFallbackEnabled;
    private CheckBox ntripFallbackTls;
    private CheckBox ntripFallbackSendGga;
    private EditText ntripFallbackHost;
    private EditText ntripFallbackPort;
    private EditText ntripFallbackMountpoint;
    private EditText ntripFallbackUser;
    private EditText ntripFallbackPassword;
    private Spinner ntripFallbackMountpoints;
    private Spinner ntripFallbackFixGoal;
    private TextView ntripFallbackMountpointStatus;
    private final List<Mountpoint> fallbackMountpoints = new ArrayList<>();
    private EditText ntripPoorFixTimeout;
    private EditText ntripRecoveryStable;

    private CheckBox audio;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_settings);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(true);
        }
        AppActionBar.configure(this, R.string.settings, true);
        simulated = findViewById(R.id.source_simulated);
        tcp = findViewById(R.id.source_tcp);
        bluetooth = findViewById(R.id.source_bluetooth);
        tcpHost = findViewById(R.id.tcp_host);
        tcpPort = findViewById(R.id.tcp_port);
        devices = findViewById(R.id.bt_devices);
        ntripEnabled = findViewById(R.id.ntrip_enabled);
        ntripTls = findViewById(R.id.ntrip_tls);
        ntripSendGga = findViewById(R.id.ntrip_send_gga);
        btSecure = findViewById(R.id.bt_secure);
        ntripHost = findViewById(R.id.ntrip_host);
        ntripPort = findViewById(R.id.ntrip_port);
        ntripMountpoint = findViewById(R.id.ntrip_mountpoint);
        ntripMountpoints = findViewById(R.id.ntrip_mountpoints);
        ntripFixGoal = findViewById(R.id.ntrip_fix_goal);
        ntripMountpointStatus = findViewById(R.id.ntrip_mountpoint_status);
        ntripUser = findViewById(R.id.ntrip_user);
        ntripPassword = findViewById(R.id.ntrip_password);
        ntripFallbackEnabled = findViewById(R.id.ntrip_fallback_enabled);
        ntripFallbackTls = findViewById(R.id.ntrip_fallback_tls);
        ntripFallbackSendGga = findViewById(R.id.ntrip_fallback_send_gga);
        ntripFallbackHost = findViewById(R.id.ntrip_fallback_host);
        ntripFallbackPort = findViewById(R.id.ntrip_fallback_port);
        ntripFallbackMountpoint = findViewById(R.id.ntrip_fallback_mountpoint);
        ntripFallbackUser = findViewById(R.id.ntrip_fallback_user);
        ntripFallbackPassword = findViewById(R.id.ntrip_fallback_password);
        ntripFallbackMountpoints = findViewById(R.id.ntrip_fallback_mountpoints);
        ntripFallbackFixGoal = findViewById(R.id.ntrip_fallback_fix_goal);
        ntripFallbackMountpointStatus = findViewById(R.id.ntrip_fallback_mountpoint_status);
        ntripPoorFixTimeout = findViewById(R.id.ntrip_poor_fix_timeout);
        ntripRecoveryStable = findViewById(R.id.ntrip_recovery_stable);
        audio = findViewById(R.id.audio_alerts);

        GnssSettings settings = new GnssSettings(this);
        String source = settings.source();
        simulated.setChecked(GnssSettings.SIMULATED.equals(source));
        tcp.setChecked(GnssSettings.TCP.equals(source));
        bluetooth.setChecked(GnssSettings.BLUETOOTH.equals(source));
        tcpHost.setText(settings.tcpHost());
        tcpPort.setText(String.valueOf(settings.tcpPort()));

        NtripSettings ntripSettings = new NtripSettings(this);
        setupFixGoal(ntripFixGoal, ntripSettings.fixGoal(false));
        setupFixGoal(ntripFallbackFixGoal, ntripSettings.fixGoal(true));
        NtripConfig c = ntripSettings.load();
        ntripEnabled.setChecked(ntripSettings.isEnabled());
        ntripTls.setChecked(c.tls);
        ntripSendGga.setChecked(ntripSettings.sendsPosition());
        btSecure.setChecked(settings.bluetoothSecure());
        ntripHost.setText(c.host);
        ntripPort.setText(String.valueOf(c.port));
        ntripMountpoint.setText(c.mountpoint);
        ntripUser.setText(c.user);
        ntripPassword.setText(c.password);

        loadCachedMountpoints();
        NtripConfig fallback = ntripSettings.loadFallback();
        ntripFallbackEnabled.setChecked(ntripSettings.isFallbackEnabled());
        ntripFallbackTls.setChecked(fallback.tls);
        ntripFallbackSendGga.setChecked(ntripSettings.fallbackSendsPosition());
        ntripFallbackHost.setText(fallback.host);
        ntripFallbackPort.setText(String.valueOf(fallback.port));
        ntripFallbackMountpoint.setText(fallback.mountpoint);
        ntripFallbackUser.setText(fallback.user);
        ntripFallbackPassword.setText(fallback.password);
        String[] retainedPasswords = (String[]) getLastNonConfigurationInstance();
        if (retainedPasswords != null) {
            ntripPassword.setText(retainedPasswords[0]);
            ntripFallbackPassword.setText(retainedPasswords[1]);
        } else if (savedInstanceState != null) {
            Toast.makeText(this, R.string.ntrip_passwords_reloaded, Toast.LENGTH_LONG).show();
        }
        loadCachedFallbackMountpoints();
        ntripPoorFixTimeout.setText(String.valueOf(
                ntripSettings.poorFixTimeoutMs() / 1000));
        ntripRecoveryStable.setText(String.valueOf(
                ntripSettings.recoveryStableMs() / 1000));

        audio.setChecked(new AlertSettings(this).isAudioEnabled());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
        } else {
            loadDevices(settings.bluetoothAddress());
        }
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return new String[]{ntripPassword.getText().toString(),
                ntripFallbackPassword.getText().toString()};
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.settings_actions, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
            return true;
        }
        if (id == R.id.action_save) {
            saveSettings();
            return true;
        }
        if (id == R.id.action_info) {
            showInfo();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        loadDevices(new GnssSettings(this).bluetoothAddress());
    }

    @SuppressLint("MissingPermission")
    private void loadDevices(String selected) {
        List<String> names = new ArrayList<>();
        addresses.clear();
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        try {
            if (adapter != null) {
                for (BluetoothDevice d : adapter.getBondedDevices()) {
                    names.add(d.getName() + " (" + d.getAddress() + ")");
                    addresses.add(d.getAddress());
                }
            }
        } catch (SecurityException e) {
            // permission denied: the list stays empty
        }
        devices.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names));
        int index = addresses.indexOf(selected);
        if (index >= 0) {
            devices.setSelection(index);
        }
    }

    private void loadCachedMountpoints() {
        NtripConfig config = currentNtripConfig();
        String cached = new NtripSettings(this).loadSourcetable(casterKey(config));
        if (!cached.isEmpty()) {
            mountpoints.clear();
            mountpoints.addAll(SourcetableParser.parse(cached));
            showMountpoints(mountpoints);
            double[] position = lastKnownPosition();
            ntripMountpointStatus.setText(getString(R.string.ntrip_mountpoints_cached)
                    + (Double.isNaN(position[0]) ? ""
                    : " · distance from last GNSS fix"));
        }
    }

    private void loadCachedFallbackMountpoints() {
        NtripConfig config = currentFallbackConfig();
        String cached = new NtripSettings(this).loadFallbackSourcetable(casterKey(config));
        if (!cached.isEmpty()) {
            fallbackMountpoints.clear();
            fallbackMountpoints.addAll(SourcetableParser.parse(cached));
            showFallbackMountpoints(fallbackMountpoints);
            ntripFallbackMountpointStatus.setText(R.string.ntrip_mountpoints_cached);
        }
    }

    public void refreshFallbackMountpoints(View view) {
        NtripConfig config = currentFallbackConfig();
        if (config.host.isEmpty() || config.port <= 0) {
            ntripFallbackMountpointStatus.setText(R.string.ntrip_mountpoints_failed);
            return;
        }
        ntripFallbackMountpointStatus.setText("Loading mountpoints...");
        ntripFallbackMountpoints.setEnabled(false);
        new Thread(() -> {
            try {
                String sourcetable = SourcetableFetcher.fetch(config);
                runOnUiThread(() -> {
                    new NtripSettings(this).saveFallbackSourcetable(
                            casterKey(config), sourcetable);
                    fallbackMountpoints.clear();
                    fallbackMountpoints.addAll(SourcetableParser.parse(sourcetable));
                    showFallbackMountpoints(fallbackMountpoints);
                    ntripFallbackMountpointStatus.setText(R.string.ntrip_mountpoints_refreshed);
                    ntripFallbackMountpoints.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    ntripFallbackMountpointStatus.setText(e instanceof SourcetableFetcher.AuthenticationException
                            ? R.string.ntrip_credentials_rejected : R.string.ntrip_mountpoints_failed);
                    ntripFallbackMountpoints.setEnabled(true);
                });
            }
        }, "ntrip-fallback-sourcetable").start();
    }

    public void refreshMountpoints(View view) {
        NtripConfig config = currentNtripConfig();
        if (config.host.isEmpty() || config.port <= 0) {
            ntripMountpointStatus.setText(R.string.ntrip_mountpoints_failed);
            return;
        }
        ntripMountpointStatus.setText("Loading mountpoints...");
        ntripMountpoints.setEnabled(false);
        new Thread(() -> {
            try {
                String sourcetable = SourcetableFetcher.fetch(config);
                runOnUiThread(() -> {
                    new NtripSettings(this).saveSourcetable(casterKey(config), sourcetable);
                    mountpoints.clear();
                    mountpoints.addAll(SourcetableParser.parse(sourcetable));
                    showMountpoints(mountpoints);
                    double[] position = lastKnownPosition();
                    ntripMountpointStatus.setText(getString(
                            R.string.ntrip_mountpoints_refreshed)
                            + (Double.isNaN(position[0])
                            ? " · " + getString(R.string.ntrip_mountpoints_no_position)
                            : " · distance from last GNSS fix"));
                    ntripMountpoints.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    ntripMountpointStatus.setText(e instanceof SourcetableFetcher.AuthenticationException
                            ? R.string.ntrip_credentials_rejected : R.string.ntrip_mountpoints_failed);
                    ntripMountpoints.setEnabled(true);
                });
            }
        }, "ntrip-sourcetable").start();
    }

    private NtripConfig currentNtripConfig() {
        return new NtripConfig(
                ntripHost.getText().toString().trim(), port(ntripPort, 2101),
                ntripMountpoint.getText().toString().trim().replaceFirst("^/", ""),
                ntripUser.getText().toString().trim(), ntripPassword.getText().toString(),
                ntripTls.isChecked());
    }

    private NtripConfig currentFallbackConfig() {
        return new NtripConfig(
                ntripFallbackHost.getText().toString().trim(),
                port(ntripFallbackPort, 2101),
                ntripFallbackMountpoint.getText().toString().trim().replaceFirst("^/", ""),
                ntripFallbackUser.getText().toString().trim(),
                ntripFallbackPassword.getText().toString(),
                ntripFallbackTls.isChecked());
    }

    private static String casterKey(NtripConfig config) {
        return (config.tls ? "tls://" : "ntrip://") + config.host + ":" + config.port;
    }

    @SuppressLint("MissingPermission")
    private double[] lastKnownPosition() {
        double[] reference = new NtripSettings(this).loadReferencePosition();
        if (!Double.isNaN(reference[0]) && !Double.isNaN(reference[1])) {
            return reference;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return new double[]{Double.NaN, Double.NaN};
        }
        LocationManager locationManager =
                (LocationManager) getSystemService(LOCATION_SERVICE);
        if (locationManager == null) {
            return new double[]{Double.NaN, Double.NaN};
        }
        Location best = null;
        for (String provider : new String[]{
                LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                Location location = locationManager.getLastKnownLocation(provider);
                if (location != null
                        && (best == null || location.getTime() > best.getTime())) {
                    best = location;
                }
            } catch (SecurityException ignored) {
            }
        }
        return best == null
                ? new double[]{Double.NaN, Double.NaN}
                : new double[]{best.getLatitude(), best.getLongitude()};
    }

    private void showFallbackMountpoints(List<Mountpoint> mountpointList) {
        double[] position = lastKnownPosition();
        List<Mountpoint> sortedMountpoints = MountpointSelector.sortByDistance(
                mountpointList, position[0], position[1]);
        List<String> names = new ArrayList<>();
        for (Mountpoint mountpoint : sortedMountpoints) {
            double distance = MountpointSelector.distanceKm(
                    position[0], position[1], mountpoint.latitude, mountpoint.longitude);
            String suffix = mountpoint.network ? " — network" : "";
            names.add(mountpoint.name + " — " + mountpoint.format
                    + (Double.isNaN(distance) ? suffix
                    : String.format(java.util.Locale.ROOT, " — %.0f km%s", distance, suffix)));
        }
        ntripFallbackMountpoints.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names));
        ntripFallbackMountpoints.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view,
                                               int position, long id) {
                        if (position >= 0 && position < sortedMountpoints.size()) {
                            ntripFallbackMountpoint.setText(
                                    sortedMountpoints.get(position).name);
                        }
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });
        String selected = ntripFallbackMountpoint.getText().toString();
        for (int i = 0; i < sortedMountpoints.size(); i++) {
            if (sortedMountpoints.get(i).name.equals(selected)) {
                ntripFallbackMountpoints.setSelection(i);
                break;
            }
        }
    }

    private void showMountpoints(List<Mountpoint> mountpointList) {
        double[] position = lastKnownPosition();
        List<Mountpoint> sortedMountpoints = MountpointSelector.sortByDistance(
                mountpointList, position[0], position[1]);
        List<String> names = new ArrayList<>();
        for (Mountpoint mountpoint : sortedMountpoints) {
            double distance = MountpointSelector.distanceKm(
                    position[0], position[1], mountpoint.latitude, mountpoint.longitude);
            String suffix = mountpoint.network ? " — network" : "";
            names.add(mountpoint.name + " — " + mountpoint.format
                    + (Double.isNaN(distance) ? suffix
                    : String.format(java.util.Locale.ROOT, " — %.0f km%s", distance, suffix)));
        }
        ntripMountpoints.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names));
        ntripMountpoints.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < sortedMountpoints.size()) {
                    ntripMountpoint.setText(sortedMountpoints.get(position).name);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        String selected = ntripMountpoint.getText().toString();
        for (int i = 0; i < sortedMountpoints.size(); i++) {
            if (sortedMountpoints.get(i).name.equals(selected)) {
                ntripMountpoints.setSelection(i);
                break;
            }
        }
    }

    public void save(View view) {
        saveSettings();
    }

    private void saveSettings() {
        String source = tcp.isChecked() ? GnssSettings.TCP
                : bluetooth.isChecked() ? GnssSettings.BLUETOOTH : GnssSettings.SIMULATED;
        int selected = devices.getSelectedItemPosition();
        String address = selected >= 0 && selected < addresses.size()
                ? addresses.get(selected) : "";
        new GnssSettings(this).save(source, tcpHost.getText().toString().trim(),
                port(tcpPort, 10110), address, btSecure.isChecked());

        new NtripSettings(this).save(ntripEnabled.isChecked(), ntripSendGga.isChecked(), new NtripConfig(
                ntripHost.getText().toString().trim(), port(ntripPort, 2101),
                ntripMountpoint.getText().toString().trim().replaceFirst("^/", ""),
                ntripUser.getText().toString().trim(), ntripPassword.getText().toString(),
                ntripTls.isChecked()));
        new NtripSettings(this).saveFallback(
                ntripFallbackEnabled.isChecked(), ntripFallbackSendGga.isChecked(),
                currentFallbackConfig());
        NtripSettings ntripSettings = new NtripSettings(this);
        ntripSettings.saveFixGoals(FixGoal.values()[ntripFixGoal.getSelectedItemPosition()],
                FixGoal.values()[ntripFallbackFixGoal.getSelectedItemPosition()]);
        ntripSettings.saveFailover(
                seconds(ntripPoorFixTimeout, 60) * 1000,
                seconds(ntripRecoveryStable, 120) * 1000);

        new AlertSettings(this).setAudioEnabled(audio.isChecked());
        finish();
    }

    private static int port(EditText field, int fallback) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void setupFixGoal(Spinner spinner, FixGoal selected) {
        List<String> labels = new ArrayList<>();
        for (FixGoal goal : FixGoal.values()) labels.add(goal.label);
        spinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, labels));
        spinner.setSelection(selected.ordinal());
    }

    private static int seconds(EditText field, int fallback) {
        int value = port(field, fallback);
        return Math.max(5, value);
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

}
