package com.github.jjojala.hereish;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.Spinner;

import java.util.ArrayList;
import java.util.List;

public class GnssSettingsActivity extends Activity {
    private RadioButton simulated;
    private RadioButton tcp;
    private RadioButton bluetooth;
    private EditText host;
    private EditText port;
    private Spinner devices;
    private final List<String> addresses = new ArrayList<>();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gnss_settings);
        simulated = findViewById(R.id.source_simulated);
        tcp = findViewById(R.id.source_tcp);
        bluetooth = findViewById(R.id.source_bluetooth);
        host = findViewById(R.id.tcp_host);
        port = findViewById(R.id.tcp_port);
        devices = findViewById(R.id.bt_devices);

        GnssSettings settings = new GnssSettings(this);
        String source = settings.source();
        simulated.setChecked(GnssSettings.SIMULATED.equals(source));
        tcp.setChecked(GnssSettings.TCP.equals(source));
        bluetooth.setChecked(GnssSettings.BLUETOOTH.equals(source));
        host.setText(settings.tcpHost());
        port.setText(String.valueOf(settings.tcpPort()));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
        } else {
            loadDevices(settings.bluetoothAddress());
        }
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
        String source = tcp.isChecked() ? GnssSettings.TCP
                : bluetooth.isChecked() ? GnssSettings.BLUETOOTH : GnssSettings.SIMULATED;
        int portNumber;
        try {
            portNumber = Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException e) {
            portNumber = 10110;
        }
        int selected = devices.getSelectedItemPosition();
        String address = selected >= 0 && selected < addresses.size()
                ? addresses.get(selected) : "";
        new GnssSettings(this).save(source, host.getText().toString().trim(),
                portNumber, address);
        finish();
    }
}
