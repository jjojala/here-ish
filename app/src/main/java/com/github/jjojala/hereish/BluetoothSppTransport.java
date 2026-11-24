package com.github.jjojala.hereish;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import com.github.jjojala.hereish.nmea.GnssTransport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/** Classic Bluetooth serial (SPP/RFCOMM) link to a paired GNSS receiver. */
final class BluetoothSppTransport implements GnssTransport {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private final BluetoothSocket socket;

    /** Requires BLUETOOTH_CONNECT (API 31+), checked by the caller; failures surface as IOException. */
    @SuppressLint("MissingPermission")
    static BluetoothSppTransport open(String address, boolean secure) throws IOException {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            throw new IOException("Bluetooth is off");
        }
        BluetoothSocket socket;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            socket = secure ? device.createRfcommSocketToServiceRecord(SPP)
                    : device.createInsecureRfcommSocketToServiceRecord(SPP);
            adapter.cancelDiscovery();
            socket.connect();
        } catch (IllegalArgumentException | SecurityException e) {
            throw new IOException("Bluetooth device unavailable: " + e.getMessage(), e);
        }
        return new BluetoothSppTransport(socket);
    }

    private BluetoothSppTransport(BluetoothSocket socket) {
        this.socket = socket;
    }

    @Override
    public InputStream input() {
        try {
            return socket.getInputStream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public OutputStream output() {
        try {
            return socket.getOutputStream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // closing
        }
    }
}
