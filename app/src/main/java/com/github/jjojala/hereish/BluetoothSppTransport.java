// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.ParcelUuid;

import com.github.jjojala.hereish.nmea.GnssTransport;
import com.github.jjojala.hereish.nmea.StreamNmeaSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/** Classic Bluetooth serial (SPP/RFCOMM) link to a paired GNSS receiver. */
final class BluetoothSppTransport implements GnssTransport {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final String SPP_UUID_PREFIX = "00001101";
    private static final long SDP_TIMEOUT_MS = 10_000;
    private static final long SDP_POLL_MS = 500;

    private final BluetoothSocket socket;

    /**
     * Requires BLUETOOTH_CONNECT (API 31+), checked by the caller; failures surface as IOException.
     * If the device does not accept the well-known SPP UUID, falls back to the SPP UUID
     * the device advertises via SDP.
     */
    @SuppressLint("MissingPermission")
    static BluetoothSppTransport open(String address, boolean secure,
                                      StreamNmeaSource.ConnectionAttempt attempt) throws IOException {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        try {
            if (adapter == null || !adapter.isEnabled()) {
                throw new IOException("Bluetooth is off");
            }
        } catch (SecurityException e) {
            throw new IOException("Bluetooth device unavailable: " + e.getMessage(), e);
        }
        BluetoothDevice device;
        try {
            device = adapter.getRemoteDevice(address);
        } catch (IllegalArgumentException | SecurityException e) {
            throw new IOException("Bluetooth device unavailable: " + e.getMessage(), e);
        }
        try {
            return new BluetoothSppTransport(connect(device, SPP, secure, attempt));
        } catch (IOException wellKnownFailure) {
            if (attempt.isCancelled() || Thread.currentThread().isInterrupted()) {
                throw wellKnownFailure;
            }
            UUID advertised = findAdvertisedSppUuid(device);
            if (advertised == null || advertised.equals(SPP)) {
                throw wellKnownFailure;
            }
            try {
                return new BluetoothSppTransport(connect(device, advertised, secure, attempt));
            } catch (IOException fallbackFailure) {
                fallbackFailure.addSuppressed(wellKnownFailure);
                throw fallbackFailure;
            }
        }
    }

    @SuppressLint("MissingPermission")
    private static BluetoothSocket connect(BluetoothDevice device, UUID uuid, boolean secure,
                                           StreamNmeaSource.ConnectionAttempt attempt)
            throws IOException {
        BluetoothSocket socket;
        try {
            socket = secure ? device.createRfcommSocketToServiceRecord(uuid)
                    : device.createInsecureRfcommSocketToServiceRecord(uuid);
        } catch (SecurityException e) {
            throw new IOException("Bluetooth device unavailable: " + e.getMessage(), e);
        }
        try {
            attempt.register(socket);
            socket.connect();
        } catch (IOException | SecurityException e) {
            closeQuietly(socket);
            throw new IOException("Bluetooth connect failed: " + e.getMessage(), e);
        }
        return socket;
    }

    /** Returns the device's SPP-prefixed service UUID, fetching fresh SDP records if none are cached. */
    @SuppressLint("MissingPermission")
    private static UUID findAdvertisedSppUuid(BluetoothDevice device) {
        try {
            UUID found = sppUuidOf(device.getUuids());
            if (found != null) {
                return found;
            }
            if (!device.fetchUuidsWithSdp()) {
                return null;
            }
            long deadline = System.currentTimeMillis() + SDP_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(SDP_POLL_MS);
                found = sppUuidOf(device.getUuids());
                if (found != null) {
                    return found;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SecurityException ignored) {
            // no BLUETOOTH_CONNECT; the well-known UUID error is reported instead
        }
        return null;
    }

    private static UUID sppUuidOf(ParcelUuid[] uuids) {
        if (uuids == null) {
            return null;
        }
        for (ParcelUuid parcelUuid : uuids) {
            UUID uuid = parcelUuid.getUuid();
            if (uuid.toString().startsWith(SPP_UUID_PREFIX)) {
                return uuid;
            }
        }
        return null;
    }

    private static void closeQuietly(BluetoothSocket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // already failed
        }
    }

    private BluetoothSppTransport(BluetoothSocket socket) {
        this.socket = socket;
    }

    @Override
    public InputStream input() throws IOException {
        return socket.getInputStream();
    }

    @Override
    public OutputStream output() throws IOException {
        return socket.getOutputStream();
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
