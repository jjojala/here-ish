package com.github.jjojala.hereish.nmea;

import java.io.Closeable;
import java.io.InputStream;
import java.io.OutputStream;

/** A bidirectional link to a GNSS receiver: NMEA comes in, RTCM goes out. */
public interface GnssTransport extends Closeable {
    InputStream input();

    OutputStream output();

    /** Must unblock a thread that is reading from {@link #input()}. */
    @Override
    void close();
}
