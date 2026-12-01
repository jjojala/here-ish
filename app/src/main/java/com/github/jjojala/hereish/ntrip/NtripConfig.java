// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

/** Connection settings for an NTRIP caster mountpoint. */
public final class NtripConfig {
    public final String host;
    public final int port;
    public final String mountpoint;
    public final String user;
    public final String password;
    public final boolean tls;

    public NtripConfig(String host, int port, String mountpoint, String user,
                       String password, boolean tls) {
        this.host = host;
        this.port = port;
        this.mountpoint = mountpoint;
        this.user = user;
        this.password = password;
        this.tls = tls;
    }

    public boolean isComplete() {
        return host != null && !host.isEmpty() && port > 0
                && mountpoint != null && !mountpoint.isEmpty();
    }

    /** Human-readable caster and mountpoint selection. */
    public String endpointLabel() {
        return host + ":" + port + "/" + mountpoint;
    }

    /** Compact caster and mountpoint label for the main status view. */
    public String sourceLabel() {
        return host + "/" + mountpoint;
    }
}
