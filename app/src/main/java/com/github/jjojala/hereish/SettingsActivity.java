package com.github.jjojala.hereish;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.app.ActionBar;
import android.app.AlertDialog;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.Spinner;

import com.github.jjojala.hereish.ntrip.NtripConfig;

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
    private EditText ntripUser;
    private EditText ntripPassword;

    private CheckBox audio;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(true);
        }
        ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setTitle(R.string.settings);
            actionBar.setIcon(R.drawable.ic_launcher);
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setDisplayShowHomeEnabled(true);
        }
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
        ntripUser = findViewById(R.id.ntrip_user);
        ntripPassword = findViewById(R.id.ntrip_password);
        audio = findViewById(R.id.audio_alerts);

        GnssSettings settings = new GnssSettings(this);
        String source = settings.source();
        simulated.setChecked(GnssSettings.SIMULATED.equals(source));
        tcp.setChecked(GnssSettings.TCP.equals(source));
        bluetooth.setChecked(GnssSettings.BLUETOOTH.equals(source));
        tcpHost.setText(settings.tcpHost());
        tcpPort.setText(String.valueOf(settings.tcpPort()));

        NtripSettings ntripSettings = new NtripSettings(this);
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

    private void showInfo() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setIcon(R.drawable.ic_launcher)
                .setMessage(R.string.description)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    public void allowBackgroundRunning(View view) {
        Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            // some vendor builds lack the direct dialog; the list screen always exists
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    public void openDeveloperOptions(View view) {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
    }
}
