// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

/** Receives the raw RTCM correction stream, e.g. to forward it to a GNSS receiver. */
public interface RtcmSink {
    /** Called on the client thread with the first {@code length} bytes of {@code data}. */
    void onRtcm(byte[] data, int length);
}
