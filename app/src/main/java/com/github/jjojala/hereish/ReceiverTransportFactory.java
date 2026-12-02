// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import com.github.jjojala.hereish.nmea.SimulatedTransport;
import com.github.jjojala.hereish.nmea.StreamNmeaSource;
import com.github.jjojala.hereish.nmea.TcpTransport;

final class ReceiverTransportFactory {
    static StreamNmeaSource.TransportFactory fromSettings(GnssSettings settings) {
        return create(settings.source(), settings.tcpHost(), settings.tcpPort(),
                settings.bluetoothAddress(), settings.bluetoothSecure());
    }

    static StreamNmeaSource.TransportFactory create(String source, String host, int port,
                                                     String address, boolean secure) {
        switch (source) {
            case GnssSettings.TCP:
                return attempt -> TcpTransport.open(host, port, attempt);
            case GnssSettings.BLUETOOTH:
                return attempt -> BluetoothSppTransport.open(address, secure, attempt);
            default:
                return attempt -> new SimulatedTransport();
        }
    }

    private ReceiverTransportFactory() { }
}
