// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish;

import android.content.Context;
import android.content.Intent;

import com.github.jjojala.hereish.nmea.FixGoal;
import com.github.jjojala.hereish.ntrip.NtripConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** In-memory snapshot for one evaluation; never persisted. */
final class EvaluationConfig {
    final String source, receiverHost, bluetoothAddress;
    final int receiverPort;
    final boolean bluetoothSecure, sendPosition, audioEnabled;
    final NtripConfig profile;
    final List<String> mountpoints;
    final FixGoal goal;

    EvaluationConfig(String source, String receiverHost, int receiverPort,
                     String bluetoothAddress, boolean bluetoothSecure, NtripConfig profile,
                     List<String> mountpoints, FixGoal goal, boolean sendPosition, boolean audioEnabled) {
        this.source = source;
        this.receiverHost = receiverHost;
        this.receiverPort = receiverPort;
        this.bluetoothAddress = bluetoothAddress;
        this.bluetoothSecure = bluetoothSecure;
        this.profile = profile;
        this.mountpoints = Collections.unmodifiableList(new ArrayList<>(mountpoints));
        this.goal = goal;
        this.sendPosition = sendPosition;
        this.audioEnabled = audioEnabled;
    }

    boolean isValid() {
        boolean validReceiver = GnssSettings.SIMULATED.equals(source)
                || (GnssSettings.TCP.equals(source) && receiverHost != null
                && !receiverHost.isEmpty() && receiverPort > 0 && receiverPort <= 65535)
                || (GnssSettings.BLUETOOTH.equals(source) && bluetoothAddress != null
                && !bluetoothAddress.isEmpty());
        return validReceiver && profile != null && profile.isComplete() && profile.port <= 65535
                && profile.user != null && profile.password != null
                && goal != null && !mountpoints.isEmpty()
                && !mountpoints.contains(null) && !mountpoints.contains("")
                && new HashSet<>(mountpoints).size() == mountpoints.size()
                && profile.mountpoint.equals(mountpoints.get(0));
    }

    Intent intent(Context context, double latitude, double longitude) {
        return new Intent(context, EvaluationService.class)
                .putExtra("source", source).putExtra("receiver_host", receiverHost)
                .putExtra("receiver_port", receiverPort).putExtra("bluetooth_address", bluetoothAddress)
                .putExtra("bluetooth_secure", bluetoothSecure)
                .putExtra("caster_host", profile.host).putExtra("caster_port", profile.port)
                .putExtra("caster_user", profile.user).putExtra("caster_password", profile.password)
                .putExtra("caster_tls", profile.tls)
                .putStringArrayListExtra("mountpoints", new ArrayList<>(mountpoints))
                .putExtra("fix_goal", goal.name()).putExtra("send_position", sendPosition)
                .putExtra("audio_enabled", audioEnabled)
                .putExtra("latitude", latitude).putExtra("longitude", longitude);
    }

    static EvaluationConfig fromIntent(Intent intent) {
        if (intent == null) return null;
        ArrayList<String> names = intent.getStringArrayListExtra("mountpoints");
        String goalName = intent.getStringExtra("fix_goal");
        if (names == null || names.isEmpty() || goalName == null) return null;
        FixGoal goal;
        try {
            goal = FixGoal.valueOf(goalName);
        } catch (IllegalArgumentException e) {
            return null;
        }
        NtripConfig profile = new NtripConfig(intent.getStringExtra("caster_host"),
                intent.getIntExtra("caster_port", -1), names.get(0),
                intent.getStringExtra("caster_user"), intent.getStringExtra("caster_password"),
                intent.getBooleanExtra("caster_tls", false));
        EvaluationConfig config = new EvaluationConfig(intent.getStringExtra("source"),
                intent.getStringExtra("receiver_host"), intent.getIntExtra("receiver_port", -1),
                intent.getStringExtra("bluetooth_address"), intent.getBooleanExtra("bluetooth_secure", true),
                profile, names, goal, intent.getBooleanExtra("send_position", false),
                intent.getBooleanExtra("audio_enabled", false));
        return config.isValid() ? config : null;
    }
}
