// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import com.github.jjojala.hereish.nmea.SimulatedTransport;
import com.github.jjojala.hereish.nmea.StreamNmeaSource;
import com.github.jjojala.hereish.nmea.TcpTransport;

final class ReceiverTransportFactory {
    static StreamNmeaSource.TransportFactory fromSettings(GnssSettings settings) {
        switch (settings.source()) {
            case GnssSettings.TCP:
                return attempt -> TcpTransport.open(settings.tcpHost(), settings.tcpPort(), attempt);
            case GnssSettings.BLUETOOTH:
                return attempt -> BluetoothSppTransport.open(
                        settings.bluetoothAddress(), settings.bluetoothSecure(), attempt);
            default:
                return attempt -> new SimulatedTransport();
        }
    }

    private ReceiverTransportFactory() { }
}
