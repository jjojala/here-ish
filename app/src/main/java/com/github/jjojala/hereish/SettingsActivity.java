// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.app.AlertDialog;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.github.jjojala.hereish.ntrip.NtripConfig;
import com.github.jjojala.hereish.nmea.FixGoal;
import com.github.jjojala.hereish.ntrip.Mountpoint;
import com.github.jjojala.hereish.ntrip.MountpointEvaluation;
import com.github.jjojala.hereish.ntrip.MountpointSelector;
import com.github.jjojala.hereish.ntrip.SourcetableFetcher;
import com.github.jjojala.hereish.ntrip.SourcetableParser;
import com.github.jjojala.hereish.BuildConfig;

import java.util.ArrayList;
import java.util.Collections;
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
    private Button ntripAddMountpoints;
    private LinearLayout ntripSelectedMountpoints;
    private Spinner ntripFixGoal;
    private TextView ntripMountpointStatus;
    private EditText ntripUser;
    private EditText ntripPassword;
    private final List<Mountpoint> mountpoints = new ArrayList<>();
    private final ArrayList<String> selectedMountpoints = new ArrayList<>();
    private String primarySelectionCaster;
    private String primaryTableCaster;
    private CheckBox ntripFallbackEnabled;
    private CheckBox ntripFallbackTls;
    private CheckBox ntripFallbackSendGga;
    private EditText ntripFallbackHost;
    private EditText ntripFallbackPort;
    private EditText ntripFallbackUser;
    private EditText ntripFallbackPassword;
    private Button ntripFallbackAddMountpoints;
    private LinearLayout ntripFallbackSelectedMountpoints;
    private Spinner ntripFallbackFixGoal;
    private TextView ntripFallbackMountpointStatus;
    private final List<Mountpoint> fallbackMountpoints = new ArrayList<>();
    private final ArrayList<String> selectedFallbackMountpoints = new ArrayList<>();
    private String fallbackSelectionCaster;
    private String fallbackTableCaster;
    private EditText ntripPoorFixTimeout;
    private EditText ntripRecoveryStable;

    private CheckBox audio;
    private AlertDialog evaluationProgress;
    private boolean evaluationActive;
    private boolean evaluationBound;
    private boolean evaluationFallback;
    private boolean evaluationSimulated;
    private int evaluationIndex = -1;
    private EvaluationService.LocalBinder evaluationBinder;
    private final ServiceConnection evaluationConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            if (!evaluationActive) return;
            evaluationBinder = (EvaluationService.LocalBinder) service;
            evaluationBinder.setListener(new EvaluationService.Listener() {
                @Override public void onProgress(int index, int count, String mountpoint,
                                                 MountpointEvaluation.Progress progress,
                                                 boolean mockRegistered, boolean mockActive) {
                    if (evaluationProgress != null) {
                        evaluationIndex = index - 1;
                        evaluationProgress.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                        evaluationProgress.getButton(AlertDialog.BUTTON_POSITIVE)
                                .setEnabled(progress.canFinishEarly);
                        String phase = getString(progress.measuring
                                ? R.string.evaluation_measuring : R.string.evaluation_acquiring);
                        if (evaluationSimulated) {
                            phase = getString(R.string.evaluation_simulated_label) + "\n" + phase;
                        }
                        String measurements = "";
                        if (progress.measuring) {
                            measurements = Double.isNaN(progress.percentile95Meters)
                                    ? getString(R.string.evaluation_live_waiting)
                                    : getString(R.string.evaluation_live_measurements,
                                            progress.percentile95Meters,
                                            progress.reliableFraction * 100, progress.samples);
                            measurements += getString(R.string.evaluation_finish_requirement);
                        }
                        evaluationProgress.setMessage(getString(R.string.evaluation_progress,
                                index, count, mountpoint, phase, progress.remainingSeconds,
                                measurements, getString(!mockRegistered
                                        ? R.string.evaluation_mock_unavailable
                                        : mockActive ? R.string.evaluation_mock_active
                                        : R.string.evaluation_mock_waiting)));
                    }
                }
                @Override public void onComplete(List<MountpointEvaluation.Result> results) {
                    boolean fallback = evaluationFallback;
                    boolean simulated = evaluationSimulated;
                    stopEvaluation();
                    showEvaluationResults(fallback, simulated, results);
                }
                @Override public void onError(String message) {
                    stopEvaluation();
                    Toast.makeText(SettingsActivity.this, message, Toast.LENGTH_LONG).show();
                }
            });
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            if (evaluationActive) {
                stopEvaluation();
                Toast.makeText(SettingsActivity.this, R.string.evaluation_interrupted,
                        Toast.LENGTH_LONG).show();
            }
        }
    };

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
        ntripAddMountpoints = findViewById(R.id.ntrip_add_mountpoints);
        ntripSelectedMountpoints = findViewById(R.id.ntrip_selected_mountpoints);
        ntripFixGoal = findViewById(R.id.ntrip_fix_goal);
        ntripMountpointStatus = findViewById(R.id.ntrip_mountpoint_status);
        ntripUser = findViewById(R.id.ntrip_user);
        ntripPassword = findViewById(R.id.ntrip_password);
        ntripFallbackEnabled = findViewById(R.id.ntrip_fallback_enabled);
        ntripFallbackTls = findViewById(R.id.ntrip_fallback_tls);
        ntripFallbackSendGga = findViewById(R.id.ntrip_fallback_send_gga);
        ntripFallbackHost = findViewById(R.id.ntrip_fallback_host);
        ntripFallbackPort = findViewById(R.id.ntrip_fallback_port);
        ntripFallbackUser = findViewById(R.id.ntrip_fallback_user);
        ntripFallbackPassword = findViewById(R.id.ntrip_fallback_password);
        ntripFallbackAddMountpoints = findViewById(R.id.ntrip_fallback_add_mountpoints);
        ntripFallbackSelectedMountpoints = findViewById(R.id.ntrip_fallback_selected_mountpoints);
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
        selectedMountpoints.addAll(ntripSettings.loadMountpoints(false));
        primarySelectionCaster = casterKey(c);
        ntripUser.setText(c.user);
        ntripPassword.setText(c.password);

        loadCachedMountpoints();
        NtripConfig fallback = ntripSettings.loadFallback();
        ntripFallbackEnabled.setChecked(ntripSettings.isFallbackEnabled());
        ntripFallbackTls.setChecked(fallback.tls);
        ntripFallbackSendGga.setChecked(ntripSettings.fallbackSendsPosition());
        ntripFallbackHost.setText(fallback.host);
        ntripFallbackPort.setText(String.valueOf(fallback.port));
        selectedFallbackMountpoints.addAll(ntripSettings.loadMountpoints(true));
        fallbackSelectionCaster = casterKey(fallback);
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
        renderSelectedMountpoints(false);
        renderSelectedMountpoints(true);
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
        if (savedInstanceState != null && savedInstanceState.getBoolean("evaluation_active")) {
            if (EvaluationService.isRunning()) {
                evaluationFallback = savedInstanceState.getBoolean("evaluation_fallback");
                evaluationSimulated = savedInstanceState.getBoolean("evaluation_simulated");
                evaluationActive = true;
                showEvaluationProgress();
                evaluationBound = bindService(new Intent(this, EvaluationService.class),
                        evaluationConnection, 0);
                if (!evaluationBound) {
                    stopEvaluation();
                    Toast.makeText(this, R.string.evaluation_interrupted, Toast.LENGTH_LONG).show();
                }
            } else {
                Toast.makeText(this, R.string.evaluation_interrupted, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return new String[]{ntripPassword.getText().toString(),
                ntripFallbackPassword.getText().toString()};
    }

    @Override
    protected void onDestroy() {
        if (evaluationActive) {
            if (isChangingConfigurations()) {
                if (evaluationBinder != null) evaluationBinder.setListener(null);
                evaluationBinder = null;
                if (evaluationBound) unbindService(evaluationConnection);
                evaluationBound = false;
                if (evaluationProgress != null) evaluationProgress.dismiss();
            } else {
                stopEvaluation();
            }
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putStringArrayList("primary_mountpoints", selectedMountpoints);
        state.putStringArrayList("fallback_mountpoints", selectedFallbackMountpoints);
        state.putString("primary_selection_caster", primarySelectionCaster);
        state.putString("fallback_selection_caster", fallbackSelectionCaster);
        state.putBoolean("evaluation_active", evaluationActive);
        state.putBoolean("evaluation_fallback", evaluationFallback);
        state.putBoolean("evaluation_simulated", evaluationSimulated);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onRestoreInstanceState(Bundle state) {
        super.onRestoreInstanceState(state);
        ArrayList<String> primary = state.getStringArrayList("primary_mountpoints");
        ArrayList<String> fallback = state.getStringArrayList("fallback_mountpoints");
        if (primary != null && fallback != null) {
            selectedMountpoints.clear();
            selectedMountpoints.addAll(primary);
            selectedFallbackMountpoints.clear();
            selectedFallbackMountpoints.addAll(fallback);
            primarySelectionCaster = state.getString("primary_selection_caster");
            fallbackSelectionCaster = state.getString("fallback_selection_caster");
            renderSelectedMountpoints(false);
            renderSelectedMountpoints(true);
        }
        mountpoints.clear();
        fallbackMountpoints.clear();
        primaryTableCaster = null;
        fallbackTableCaster = null;
        loadCachedMountpoints();
        loadCachedFallbackMountpoints();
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
            primaryTableCaster = casterKey(config);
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
            fallbackTableCaster = casterKey(config);
            ntripFallbackMountpointStatus.setText(R.string.ntrip_mountpoints_cached);
        }
    }

    public void refreshFallbackMountpoints(View view) {
        NtripConfig config = currentFallbackConfig();
        if (config.host.isEmpty() || config.port <= 0) {
            ntripFallbackMountpointStatus.setText(R.string.ntrip_mountpoints_failed);
            return;
        }
        ntripFallbackMountpointStatus.setText(R.string.ntrip_loading_mountpoints);
        ntripFallbackAddMountpoints.setEnabled(false);
        new Thread(() -> {
            try {
                String sourcetable = SourcetableFetcher.fetch(config);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new NtripSettings(this).saveFallbackSourcetable(
                            casterKey(config), sourcetable);
                    ntripFallbackAddMountpoints.setEnabled(true);
                    if (!casterKey(config).equals(casterKey(currentFallbackConfig()))) return;
                    fallbackMountpoints.clear();
                    fallbackMountpoints.addAll(SourcetableParser.parse(sourcetable));
                    fallbackTableCaster = casterKey(config);
                    ntripFallbackMountpointStatus.setText(R.string.ntrip_mountpoints_refreshed);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    ntripFallbackAddMountpoints.setEnabled(true);
                    if (!casterKey(config).equals(casterKey(currentFallbackConfig()))) return;
                    ntripFallbackMountpointStatus.setText(e instanceof SourcetableFetcher.AuthenticationException
                            ? R.string.ntrip_credentials_rejected : R.string.ntrip_mountpoints_failed);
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
        ntripMountpointStatus.setText(R.string.ntrip_loading_mountpoints);
        ntripAddMountpoints.setEnabled(false);
        new Thread(() -> {
            try {
                String sourcetable = SourcetableFetcher.fetch(config);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new NtripSettings(this).saveSourcetable(casterKey(config), sourcetable);
                    ntripAddMountpoints.setEnabled(true);
                    if (!casterKey(config).equals(casterKey(currentNtripConfig()))) return;
                    mountpoints.clear();
                    mountpoints.addAll(SourcetableParser.parse(sourcetable));
                    primaryTableCaster = casterKey(config);
                    double[] position = lastKnownPosition();
                    ntripMountpointStatus.setText(getString(
                            R.string.ntrip_mountpoints_refreshed)
                            + (Double.isNaN(position[0])
                            ? " · " + getString(R.string.ntrip_mountpoints_no_position)
                            : " · distance from last GNSS fix"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    ntripAddMountpoints.setEnabled(true);
                    if (!casterKey(config).equals(casterKey(currentNtripConfig()))) return;
                    ntripMountpointStatus.setText(e instanceof SourcetableFetcher.AuthenticationException
                            ? R.string.ntrip_credentials_rejected : R.string.ntrip_mountpoints_failed);
                });
            }
        }, "ntrip-sourcetable").start();
    }

    private NtripConfig currentNtripConfig() {
        return new NtripConfig(
                ntripHost.getText().toString().trim(), port(ntripPort, 2101),
                selectedMountpoints.isEmpty() ? "" : selectedMountpoints.get(0),
                ntripUser.getText().toString().trim(), ntripPassword.getText().toString(),
                ntripTls.isChecked());
    }

    private NtripConfig currentFallbackConfig() {
        return new NtripConfig(
                ntripFallbackHost.getText().toString().trim(),
                port(ntripFallbackPort, 2101),
                selectedFallbackMountpoints.isEmpty() ? "" : selectedFallbackMountpoints.get(0),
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

    public void addPrimaryMountpoints(View view) {
        showMountpointSelection(false);
    }

    public void addFallbackMountpoints(View view) {
        showMountpointSelection(true);
    }

    public void evaluatePrimary(View view) { prepareEvaluation(false); }

    public void evaluateFallback(View view) { prepareEvaluation(true); }

    EvaluationConfig currentEvaluationConfig(boolean fallback) {
        NtripConfig current = fallback ? currentFallbackConfig() : currentNtripConfig();
        current = new NtripConfig(current.host,
                port(fallback ? ntripFallbackPort : ntripPort, -1), current.mountpoint,
                current.user, current.password, current.tls);
        List<String> selected = fallback ? selectedFallbackMountpoints : selectedMountpoints;
        String source = tcp.isChecked() ? GnssSettings.TCP
                : bluetooth.isChecked() ? GnssSettings.BLUETOOTH : GnssSettings.SIMULATED;
        int device = devices.getSelectedItemPosition();
        String address = device >= 0 && device < addresses.size() ? addresses.get(device) : "";
        int goal = (fallback ? ntripFallbackFixGoal : ntripFixGoal).getSelectedItemPosition();
        return new EvaluationConfig(source, tcpHost.getText().toString().trim(), port(tcpPort, -1),
                address, btSecure.isChecked(), current, selected,
                goal >= 0 && goal < FixGoal.values().length ? FixGoal.values()[goal] : null,
                (fallback ? ntripFallbackSendGga : ntripSendGga).isChecked(), audio.isChecked());
    }

    private boolean validEvaluationConfig(EvaluationConfig config, boolean fallback) {
        if (!config.isValid()) {
            Toast.makeText(this, R.string.evaluation_need_receiver, Toast.LENGTH_LONG).show();
            return false;
        }
        String selectionCaster = fallback ? fallbackSelectionCaster : primarySelectionCaster;
        if (!casterKey(config.profile).equals(selectionCaster)) {
            Toast.makeText(this, R.string.ntrip_mountpoints_changed_caster, Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    private void prepareEvaluation(boolean fallback) {
        EvaluationConfig config = currentEvaluationConfig(fallback);
        if (!validEvaluationConfig(config, fallback)) {
            return;
        }
        ArrayList<String> permissions = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (GnssSettings.BLUETOOTH.equals(config.source) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (!permissions.isEmpty()) {
            requestPermissions(permissions.toArray(new String[0]), 2);
            Toast.makeText(this, R.string.evaluation_permission, Toast.LENGTH_LONG).show();
            return;
        }
        showEvaluationInput(fallback, config);
    }

    AlertDialog showEvaluationInput(boolean fallback, EvaluationConfig config) {
        boolean usingSimulation = GnssSettings.SIMULATED.equals(config.source);
        SharedPreferences reference = getSharedPreferences("evaluation_reference", MODE_PRIVATE);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        TextView instructions = new TextView(this);
        instructions.setText(usingSimulation ? R.string.evaluation_simulated_instructions
                : R.string.evaluation_instructions);
        form.addView(instructions);
        TextView reminder = new TextView(this);
        reminder.setText(R.string.evaluation_reference_reminder);
        form.addView(reminder);
        EditText latitude = new EditText(this);
        latitude.setHint(R.string.evaluation_latitude);
        latitude.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        latitude.setText(reference.getString("latitude", ""));
        form.addView(latitude);
        EditText longitude = new EditText(this);
        longitude.setHint(R.string.evaluation_longitude);
        longitude.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        longitude.setText(reference.getString("longitude", ""));
        form.addView(longitude);
        CheckBox stationary = new CheckBox(this);
        stationary.setText(usingSimulation ? R.string.evaluation_confirm_simulated
                : R.string.evaluation_confirm_stationary);
        form.addView(stationary);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.evaluation_title)
                .setView(form).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.evaluation_start, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double lat;
                    double lon;
                    try {
                        lat = Double.parseDouble(latitude.getText().toString().trim());
                        lon = Double.parseDouble(longitude.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        Toast.makeText(this, R.string.evaluation_invalid_reference,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!stationary.isChecked() || !Double.isFinite(lat) || Math.abs(lat) > 90
                            || !Double.isFinite(lon) || Math.abs(lon) > 180) {
                        Toast.makeText(this, R.string.evaluation_invalid_reference,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    reference.edit().putString("latitude", latitude.getText().toString().trim())
                            .putString("longitude", longitude.getText().toString().trim()).apply();
                    dialog.dismiss();
                    startEvaluation(fallback, config, lat, lon);
                }));
        dialog.show();
        return dialog;
    }

    void startEvaluation(boolean fallback, double latitude, double longitude) {
        EvaluationConfig config = currentEvaluationConfig(fallback);
        if (!validEvaluationConfig(config, fallback)) return;
        startEvaluation(fallback, config, latitude, longitude);
    }

    private void startEvaluation(boolean fallback, EvaluationConfig config, double latitude, double longitude) {
        if (ForegroundService.isRunning()) {
            Toast.makeText(this, R.string.evaluation_start_failed, Toast.LENGTH_LONG).show();
            return;
        }
        evaluationFallback = fallback;
        evaluationSimulated = GnssSettings.SIMULATED.equals(config.source);
        evaluationActive = true;
        showEvaluationProgress();
        Intent intent = config.intent(this, latitude, longitude);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
            else startService(intent);
            evaluationBound = bindService(intent, evaluationConnection, 0);
            if (!evaluationBound) {
                stopEvaluation();
                Toast.makeText(this, R.string.evaluation_start_failed, Toast.LENGTH_LONG).show();
            }
        } catch (IllegalStateException | SecurityException e) {
            android.util.Log.e("SettingsActivity", "Could not start evaluation", e);
            stopEvaluation();
            Toast.makeText(this, R.string.evaluation_start_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void showEvaluationProgress() {
        evaluationIndex = -1;
        evaluationProgress = new AlertDialog.Builder(this).setTitle(R.string.evaluation_title)
                .setMessage(R.string.evaluation_acquiring)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> stopEvaluation())
                .setNeutralButton(R.string.evaluation_skip, null)
                .setPositiveButton(R.string.evaluation_finish_early, null)
                .show();
        evaluationProgress.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
        evaluationProgress.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        evaluationProgress.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (evaluationBinder != null) evaluationBinder.skip(evaluationIndex);
        });
        evaluationProgress.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (evaluationBinder != null && !evaluationBinder.finishEarly(evaluationIndex)) {
                Toast.makeText(this, R.string.evaluation_finish_unavailable, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void stopEvaluation() {
        evaluationActive = false;
        if (evaluationBinder != null) {
            evaluationBinder.setListener(null);
            evaluationBinder = null;
        }
        if (evaluationBound) {
            unbindService(evaluationConnection);
            evaluationBound = false;
        }
        stopService(new Intent(this, EvaluationService.class));
        if (evaluationProgress != null) {
            evaluationProgress.dismiss();
            evaluationProgress = null;
        }
    }

    private void showEvaluationResults(boolean fallback, boolean simulated,
                                       List<MountpointEvaluation.Result> results) {
        StringBuilder text = new StringBuilder(getString(R.string.evaluation_results_explanation));
        if (simulated) text.insert(0, getString(R.string.evaluation_simulated_result) + "\n\n");
        for (MountpointEvaluation.Result result : results) {
            text.append("\n\n");
            if (result.reliable) {
                text.append(getString(R.string.evaluation_result_success, result.mountpoint,
                        result.percentile95Meters, result.reliableFraction * 100, result.samples,
                        result.detail == null ? "" : " · " + result.detail));
            } else {
                text.append(getString(R.string.evaluation_result_incomplete, result.mountpoint,
                        result.reliableFraction * 100, result.samples,
                        result.detail == null ? "" : " · " + result.detail));
            }
            if (result.skipped) text.append(getString(R.string.evaluation_result_skipped));
            if (result.measurementMs > 0) {
                text.append(getString(R.string.evaluation_result_duration,
                        result.measurementMs / 1000.0));
                if (result.endedEarly) text.append(getString(R.string.evaluation_result_early));
            }
        }
        new AlertDialog.Builder(this).setTitle(R.string.evaluation_results_title)
                .setMessage(text.toString()).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.evaluation_apply, (dialog, which) -> {
                    List<String> selected = fallback ? selectedFallbackMountpoints : selectedMountpoints;
                    selected.clear();
                    for (MountpointEvaluation.Result result : results) selected.add(result.mountpoint);
                    renderSelectedMountpoints(fallback);
                    Toast.makeText(this, R.string.evaluation_saved_after_save, Toast.LENGTH_LONG).show();
                }).show();
    }

    AlertDialog showMountpointSelection(boolean fallback) {
        List<String> selected = fallback ? selectedFallbackMountpoints : selectedMountpoints;
        String currentCaster = casterKey(fallback ? currentFallbackConfig() : currentNtripConfig());
        String selectionCaster = fallback ? fallbackSelectionCaster : primarySelectionCaster;
        if (!selected.isEmpty() && !currentCaster.equals(selectionCaster)) {
            Toast.makeText(this, R.string.ntrip_mountpoints_changed_caster, Toast.LENGTH_LONG).show();
            return null;
        }
        String tableCaster = fallback ? fallbackTableCaster : primaryTableCaster;
        List<Mountpoint> table = fallback ? fallbackMountpoints : mountpoints;
        if (!currentCaster.equals(tableCaster)) {
            Toast.makeText(this, R.string.ntrip_no_available_mountpoints, Toast.LENGTH_LONG).show();
            return null;
        }
        double[] position = lastKnownPosition();
        List<Mountpoint> sortedMountpoints = MountpointSelector.sortByDistance(
                table, position[0], position[1]);
        List<String> available = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Mountpoint mountpoint : sortedMountpoints) {
            if (selected.contains(mountpoint.name) || available.contains(mountpoint.name)) continue;
            available.add(mountpoint.name);
            double distance = MountpointSelector.distanceKm(
                    position[0], position[1], mountpoint.latitude, mountpoint.longitude);
            String suffix = mountpoint.network ? " — network" : "";
            names.add(mountpoint.name + " — " + mountpoint.format
                    + (Double.isNaN(distance) ? suffix
                    : String.format(java.util.Locale.ROOT, " — %.0f km%s", distance, suffix)));
        }
        if (names.isEmpty()) {
            Toast.makeText(this, R.string.ntrip_no_available_mountpoints, Toast.LENGTH_LONG).show();
            return null;
        }
        boolean[] checked = new boolean[names.size()];
        return new AlertDialog.Builder(this)
                .setTitle(R.string.ntrip_add_mountpoints)
                .setMultiChoiceItems(names.toArray(new String[0]), checked,
                        (dialog, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    if (!currentCaster.equals(casterKey(
                            fallback ? currentFallbackConfig() : currentNtripConfig()))) return;
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) selected.add(available.get(i));
                    }
                    if (fallback) fallbackSelectionCaster = currentCaster;
                    else primarySelectionCaster = currentCaster;
                    renderSelectedMountpoints(fallback);
                }).show();
    }

    private void renderSelectedMountpoints(boolean fallback) {
        List<String> selected = fallback ? selectedFallbackMountpoints : selectedMountpoints;
        LinearLayout container = fallback ? ntripFallbackSelectedMountpoints : ntripSelectedMountpoints;
        container.removeAllViews();
        if (selected.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.ntrip_no_mountpoints);
            container.addView(empty);
            return;
        }
        for (int i = 0; i < selected.size(); i++) {
            final int index = i;
            String name = selected.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            TextView label = new TextView(this);
            label.setText(getString(R.string.ntrip_selected_mountpoint, i + 1, name));
            row.addView(label);
            LinearLayout controls = new LinearLayout(this);
            Button up = new Button(this);
            up.setText(R.string.ntrip_move_up);
            up.setContentDescription(getString(R.string.ntrip_move_up_description, name));
            up.setEnabled(i > 0);
            up.setOnClickListener(v -> {
                Collections.swap(selected, index, index - 1);
                renderSelectedMountpoints(fallback);
            });
            controls.addView(up);
            Button down = new Button(this);
            down.setText(R.string.ntrip_move_down);
            down.setContentDescription(getString(R.string.ntrip_move_down_description, name));
            down.setEnabled(i + 1 < selected.size());
            down.setOnClickListener(v -> {
                Collections.swap(selected, index, index + 1);
                renderSelectedMountpoints(fallback);
            });
            controls.addView(down);
            Button remove = new Button(this);
            remove.setText(R.string.ntrip_remove);
            remove.setContentDescription(getString(R.string.ntrip_remove_description, name));
            remove.setOnClickListener(v -> {
                selected.remove(index);
                renderSelectedMountpoints(fallback);
            });
            controls.addView(remove);
            row.addView(controls);
            container.addView(row);
        }
    }

    public void save(View view) {
        saveSettings();
    }

    private void saveSettings() {
        if ((ntripEnabled.isChecked() && selectedMountpoints.isEmpty())
                || (ntripEnabled.isChecked() && ntripFallbackEnabled.isChecked()
                && selectedFallbackMountpoints.isEmpty())) {
            Toast.makeText(this, R.string.ntrip_mountpoints_required, Toast.LENGTH_LONG).show();
            return;
        }
        if ((!selectedMountpoints.isEmpty()
                && !casterKey(currentNtripConfig()).equals(primarySelectionCaster))
                || (!selectedFallbackMountpoints.isEmpty()
                && !casterKey(currentFallbackConfig()).equals(fallbackSelectionCaster))) {
            Toast.makeText(this, R.string.ntrip_mountpoints_changed_caster, Toast.LENGTH_LONG).show();
            return;
        }
        String source = tcp.isChecked() ? GnssSettings.TCP
                : bluetooth.isChecked() ? GnssSettings.BLUETOOTH : GnssSettings.SIMULATED;
        int selected = devices.getSelectedItemPosition();
        String address = selected >= 0 && selected < addresses.size()
                ? addresses.get(selected) : "";
        new GnssSettings(this).save(source, tcpHost.getText().toString().trim(),
                port(tcpPort, 10110), address, btSecure.isChecked());

        new NtripSettings(this).save(ntripEnabled.isChecked(), ntripSendGga.isChecked(),
                currentNtripConfig(), selectedMountpoints);
        new NtripSettings(this).saveFallback(
                ntripFallbackEnabled.isChecked(), ntripFallbackSendGga.isChecked(),
                currentFallbackConfig(), selectedFallbackMountpoints);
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
