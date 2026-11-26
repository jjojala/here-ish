// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A fake receiver: emits the simulated walk as NMEA once per second and
 * swallows (but counts) any RTCM written to it.
 */
public final class SimulatedTransport implements GnssTransport {
    private static final byte[] CLOSED = new byte[0];

    private final BlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    private final AtomicLong rtcmBytes = new AtomicLong();
    private final InputStream input = new QueueInputStream();
    private final OutputStream output = new OutputStream() {
        @Override
        public void write(int b) {
            rtcmBytes.incrementAndGet();
        }

        @Override
        public void write(byte[] b, int off, int len) {
            rtcmBytes.addAndGet(len);
        }
    };

    public SimulatedTransport() {
        int[] second = {0};
        executor.scheduleAtFixedRate(() -> {
            for (String s : SimulatedNmeaSource.sentences(second[0]++)) {
                queue.add((s + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
            }
        }, 0, 1, TimeUnit.SECONDS);
    }

    public long rtcmBytesReceived() {
        return rtcmBytes.get();
    }

    @Override
    public InputStream input() {
        return input;
    }

    @Override
    public OutputStream output() {
        return output;
    }

    @Override
    public void close() {
        executor.shutdownNow();
        queue.add(CLOSED);
    }

    private final class QueueInputStream extends InputStream {
        private byte[] current = new byte[0];
        private int pos;
        private boolean closed;

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (closed) {
                return -1;
            }
            while (pos >= current.length) {
                try {
                    current = queue.take();
                } catch (InterruptedException e) {
                    throw new IOException("interrupted");
                }
                pos = 0;
                if (current == CLOSED) {
                    closed = true;
                    return -1;
                }
            }
            int n = Math.min(len, current.length - pos);
            System.arraycopy(current, pos, b, off, n);
            pos += n;
            return n;
        }
    }
}
