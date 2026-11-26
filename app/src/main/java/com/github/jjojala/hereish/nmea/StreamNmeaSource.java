// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Reads NMEA lines from a {@link GnssTransport}, reconnecting with backoff, and
 * lets RTCM corrections be written back to the same receiver. A connection that
 * stays open but delivers no data for a while is treated as dead and reopened.
 */
public final class StreamNmeaSource implements NmeaSource {
    public interface TransportFactory {
        GnssTransport open(ConnectionAttempt attempt) throws IOException;
    }

    /** Allows stop() to close a socket even while its connect call is blocked. */
    public static final class ConnectionAttempt {
        private Closeable pending;
        private boolean cancelled;

        public synchronized void register(Closeable closeable) throws IOException {
            if (cancelled) {
                closeable.close();
                throw new IOException("Connection cancelled");
            }
            pending = closeable;
        }

        public synchronized boolean isCancelled() {
            return cancelled;
        }

        synchronized void cancel() {
            cancelled = true;
            if (pending != null) {
                try {
                    pending.close();
                } catch (IOException ignored) {
                    // already closed
                }
            }
        }
    }

    public interface StatusListener {
        /** Called on the source thread. */
        void onStatus(String status);
    }

    private static final long MIN_BACKOFF_MS = 1_000;
    private static final long MAX_BACKOFF_MS = 15_000;
    private static final long HEALTHY_MS = 10_000;
    private static final long STALL_TIMEOUT_MS = 10_000;

    private final TransportFactory factory;
    private final StatusListener status;
    private final long minBackoffMs;
    private final long stallTimeoutMs;
    private final Freshness data;
    private volatile boolean stalled;
    private volatile boolean running;
    private volatile GnssTransport transport;
    private volatile OutputStream out;
    private ConnectionAttempt attempt;
    private Thread thread;
    private Thread watchdog;
    private Listener pendingStart;

    public StreamNmeaSource(TransportFactory factory, StatusListener status) {
        this(factory, status, MIN_BACKOFF_MS, STALL_TIMEOUT_MS);
    }

    StreamNmeaSource(TransportFactory factory, StatusListener status, long minBackoffMs) {
        this(factory, status, minBackoffMs, STALL_TIMEOUT_MS);
    }

    StreamNmeaSource(TransportFactory factory, StatusListener status, long minBackoffMs,
                     long stallTimeoutMs) {
        this.factory = factory;
        this.status = status;
        this.minBackoffMs = minBackoffMs;
        this.stallTimeoutMs = stallTimeoutMs;
        this.data = new Freshness(() -> System.nanoTime() / 1_000_000, stallTimeoutMs);
    }

    @Override
    public synchronized void start(Listener listener) {
        if (thread != null) {
            if (!running) {
                pendingStart = listener;
            }
            return;
        }
        running = true;
        thread = new Thread(() -> run(listener), "gnss-source");
        thread.setDaemon(true);
        thread.start();
        watchdog = new Thread(this::watch, "gnss-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    @Override
    public synchronized void stop() {
        running = false;
        pendingStart = null;
        if (thread != null) {
            thread.interrupt();
        }
        if (attempt != null) {
            attempt.cancel();
        }
        GnssTransport t = transport;
        if (t != null) {
            t.close();
        }
        if (watchdog != null) {
            watchdog.interrupt();
            watchdog = null;
        }
    }

    // Closing the transport makes the blocked read fail, which triggers the reconnect.
    private void watch() {
        long interval = Math.max(10, stallTimeoutMs / 4);
        while (running) {
            try {
                Thread.sleep(interval);
            } catch (InterruptedException e) {
                return;
            }
            GnssTransport t;
            synchronized (this) {
                t = transport;
                if (!running || t == null || !data.isStale()) {
                    continue;
                }
                stalled = true;
            }
            t.close();
        }
    }

    /**
     * The NMEA sentence at the end of a line, or null. Receivers also emit binary (UBX)
     * data, which can end up glued to the front of the next sentence.
     */
    static String sentenceIn(String line) {
        int start = line.lastIndexOf('$');
        return start < 0 ? null : line.substring(start).trim();
    }

    /** Forwards correction data to the receiver; dropped while disconnected. */
    public void writeRtcm(byte[] data, int length) {
        OutputStream o = out;
        if (o == null) {
            return;
        }
        try {
            synchronized (o) {
                o.write(data, 0, length);
                o.flush();
            }
        } catch (IOException e) {
            // the reader side notices the broken link and reconnects
        }
    }

    private void run(Listener listener) {
        long backoff = minBackoffMs;
        while (running) {
            status.onStatus("Connecting");
            long connectedAt = 0;
            boolean receivedData = false;
            boolean healthy = false;
            String problem = null;
            try {
                ConnectionAttempt current = new ConnectionAttempt();
                synchronized (this) {
                    if (!running) {
                        break;
                    }
                    attempt = current;
                    stalled = false;
                }
                GnssTransport t = factory.open(current);
                synchronized (this) {
                    if (!running) {
                        t.close();
                        break;
                    }
                    stalled = false;
                    data.touch(); // grace period for the first data
                    transport = t;
                    out = t.output();
                }
                status.onStatus("Connected");
                connectedAt = System.nanoTime();
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(t.input(), StandardCharsets.ISO_8859_1));
                String line;
                while (running && (line = reader.readLine()) != null) {
                    data.touch();
                    receivedData = true;
                    String sentence = sentenceIn(line);
                    if (sentence != null) {
                        listener.onSentence(sentence);
                    }
                }
                problem = "Connection closed";
            } catch (IOException e) {
                problem = e.getMessage();
            } finally {
                if (stalled) {
                    problem = "No data for " + stallTimeoutMs / 1000.0 + " s";
                }
                GnssTransport t;
                synchronized (this) {
                    healthy = receivedData && connectedAt != 0 && !data.isStale()
                            && System.nanoTime() - connectedAt >= HEALTHY_MS * 1_000_000;
                    data.reset();
                    out = null;
                    t = transport;
                    transport = null;
                    attempt = null;
                }
                if (t != null) {
                    t.close();
                }
            }
            if (!running) {
                break;
            }
            status.onStatus("Disconnected: " + problem);
            if (healthy) {
                backoff = minBackoffMs;
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = nextBackoff(backoff);
        }
        status.onStatus("Stopped");
        synchronized (this) {
            thread = null;
            if (pendingStart != null) {
                Listener listenerToStart = pendingStart;
                pendingStart = null;
                start(listenerToStart);
            }
        }
    }

    static long nextBackoff(long backoff) {
        return backoff >= MAX_BACKOFF_MS / 2 ? MAX_BACKOFF_MS : backoff * 2;
    }
}
