// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.io.Closeable;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;

/** A bidirectional link to a GNSS receiver: NMEA comes in, RTCM goes out. */
public interface GnssTransport extends Closeable {
    InputStream input() throws IOException;

    OutputStream output() throws IOException;

    /** Must unblock a thread that is reading from {@link #input()}. */
    @Override
    void close();
}
