// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLParameters;

/**
 * NTRIP (Rev1 and Rev2) client. Connects to a caster, passes the RTCM stream to
 * an {@link RtcmSink}, optionally reports the receiver position (GGA) to the
 * caster, and reconnects with backoff until stopped.
 */
public final class NtripClient {
    public enum State { STOPPED, CONNECTING, CONNECTED, WAITING, FAILED }
    public static final String CREDENTIALS_REJECTED = "Caster rejected credentials";

    public interface StatusListener {
        /** Called on the client thread. {@code detail} may be null. */
        void onStatus(State state, long bytesReceived, String detail);

        /** Called on the client thread only for a complete, validated sourcetable. */
        default void onSourcetable(String table) {
        }
    }

    private static final int CONNECT_TIMEOUT_MS = 30_000;
    private static final int READ_TIMEOUT_MS = 1_000;
    private static final long IDLE_LIMIT_MS = 90_000;
    private static final long GGA_INTERVAL_MS = 10_000;
    private static final long MIN_BACKOFF_MS = 1_000;
    private static final long MAX_BACKOFF_MS = 30_000;
    // A session shorter than this doesn't count as healthy, so the backoff keeps growing.
    private static final long HEALTHY_SESSION_MS = 30_000;
    private static final int MAX_LINE_BYTES = 8192;
    private static final int MAX_HEADERS = 100;

    interface Resolver {
        InetSocketAddress resolve(String host, int port) throws IOException;
    }

    static final class Timing {
        final int connectMs;
        final int readMs;
        final long idleMs;
        final long minBackoffMs;
        final long maxBackoffMs;

        Timing(int connectMs, int readMs, long idleMs, long minBackoffMs, long maxBackoffMs) {
            this.connectMs = connectMs;
            this.readMs = readMs;
            this.idleMs = idleMs;
            this.minBackoffMs = minBackoffMs;
            this.maxBackoffMs = maxBackoffMs;
        }
    }

    private final NtripConfig config;
    private final RtcmSink sink;
    private final StatusListener listener;
    private final Timing timing;
    private final Resolver resolver;
    private volatile String gga;
    private volatile boolean running;
    private volatile Socket socket;
    private Thread thread;
    private long total;
    private long streamStartedAt; // 0 until the first stream bytes
    private long lastDataAt;

    public NtripClient(NtripConfig config, RtcmSink sink, StatusListener listener) {
        this(config, sink, listener,
                new Timing(CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS, IDLE_LIMIT_MS,
                        MIN_BACKOFF_MS, MAX_BACKOFF_MS),
                (host, port) -> new InetSocketAddress(InetAddress.getByName(host), port));
    }

    NtripClient(NtripConfig config, RtcmSink sink, StatusListener listener,
                Timing timing, Resolver resolver) {
        this.config = config;
        this.sink = sink;
        this.listener = listener;
        this.timing = timing;
        this.resolver = resolver;
    }

    public synchronized void start() {
        if (thread != null) {
            return;
        }
        running = true;
        thread = new Thread(this::run, "ntrip-client");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        closeQuietly(socket);
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    /** Latest receiver position sentence; sent to the caster periodically (VRS mountpoints). */
    public void setPosition(String ggaSentence) {
        gga = ggaSentence;
    }

    private void run() {
        long backoff = timing.minBackoffMs;
        while (running) {
            notifyStatus(State.CONNECTING, null);
            streamStartedAt = 0;
            lastDataAt = 0;
            try {
                session();
            } catch (FatalException e) {
                notifyStatus(State.FAILED, e.getMessage());
                return;
            } catch (IOException e) {
                if (!running) {
                    break;
                }
                String category = e instanceof UnknownHostException ? "DNS failure: check caster host"
                        : e instanceof IdleException ? "Idle stream: no caster data"
                        : e instanceof MountpointUnavailableException ? e.getMessage()
                        : "Network failure: check connection and TLS settings";
                notifyStatus(State.WAITING, category);
            }
            if (streamStartedAt != 0
                    && elapsedMs() - streamStartedAt >= HEALTHY_SESSION_MS
                    && elapsedMs() - lastDataAt < timing.idleMs) {
                backoff = timing.minBackoffMs;
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = Math.min(backoff * 2, timing.maxBackoffMs);
        }
        notifyStatus(State.STOPPED, null);
    }

    /** One connection; ends by throwing, or returns when the client is stopped. */
    private void session() throws IOException {
        Socket s = new Socket();
        socket = s;
        try {
            s.connect(resolver.resolve(config.host, config.port), timing.connectMs);
            s.setSoTimeout(timing.readMs);
            if (config.tls) {
                s = ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(s, config.host, config.port, true);
                socket = s;
                s.setSoTimeout(timing.connectMs);
                verifyHostname((SSLSocket) s);
            }
            s.setSoTimeout(timing.readMs);
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            out.write(request().getBytes(StandardCharsets.ISO_8859_1));
            out.flush();

            long deadline = elapsedMs() + timing.connectMs;
            String status = readLine(in, deadline);
            boolean sourcetable = status.startsWith("SOURCETABLE");
            boolean chunked = false;
            String[] parts = status.split(" ", 3);
            String code = parts.length > 1 ? parts[1] : "";
            if ("401".equals(code) || "403".equals(code)) {
                throw new FatalException(CREDENTIALS_REJECTED + " (HTTP " + code
                        + "). Check the user and password in settings.");
            }
            if ("404".equals(code) || "410".equals(code)) {
                throw new FatalException("Mountpoint " + config.mountpoint
                        + " is not available (HTTP " + code + ")");
            }
            if (!sourcetable && !(status.startsWith("ICY ") || status.startsWith("HTTP/"))
                    || (!sourcetable && !"200".equals(code))) {
                throw new IOException("Unexpected caster response");
            }
            if (status.startsWith("HTTP/")) {
                String header;
                int headers = 0;
                while (!(header = readLine(in, deadline)).isEmpty()) {
                    if (++headers > MAX_HEADERS) throw new IOException("Too many caster headers");
                    if (header.toLowerCase(Locale.ROOT).startsWith("content-type:")
                            && header.toLowerCase(Locale.ROOT).contains("sourcetable")) {
                        sourcetable = true;
                    }
                    if (header.toLowerCase(Locale.ROOT).startsWith("transfer-encoding:")
                            && header.toLowerCase(Locale.ROOT).contains("chunked")) {
                        chunked = true;
                    }
                }
            }
            if (sourcetable) {
                boolean validTable = false;
                try {
                    if (status.startsWith("SOURCETABLE")) {
                        int headers = 0;
                        while (!readLine(in, deadline).isEmpty()) {
                            if (++headers > MAX_HEADERS) throw new IOException("Too many caster headers");
                        }
                    }
                    InputStream bounded = new InputStream() {
                        @Override
                        public int read() throws IOException {
                            while (running && elapsedMs() < deadline) {
                                try {
                                    return in.read();
                                } catch (SocketTimeoutException e) {
                                    // Keep the response deadline even if the socket read times out.
                                }
                            }
                            throw new IOException("Timed out waiting for the sourcetable");
                        }
                    };
                    listener.onSourcetable(SourcetableReader.read(bounded, chunked));
                    validTable = true;
                } catch (IOException e) {
                    if (!running) throw e;
                }
                throw new MountpointUnavailableException("Mountpoint " + config.mountpoint
                        + " is not available (caster sent "
                        + (validTable ? "its sourcetable)" : "an invalid or incomplete sourcetable)"));
            }
            notifyStatus(State.CONNECTED, null);
            stream(in, out);
            return;
        } finally {
            closeQuietly(s);
        }
    }

    private void stream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[4096];
        long lastData = elapsedMs();
        long lastGga = 0;
        while (running) {
            long now = elapsedMs();
            String position = gga;
            if (position != null && now - lastGga >= GGA_INTERVAL_MS) {
                out.write((position + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
                out.flush();
                lastGga = now;
            }
            int n;
            try {
                n = in.read(buffer);
            } catch (SocketTimeoutException e) {
                if (elapsedMs() - lastData >= timing.idleMs) {
                    throw new IdleException("No data from caster for " + timing.idleMs / 1000 + " s");
                }
                continue;
            }
            if (n < 0) {
                throw new IOException("Caster closed the connection");
            }
            if (n == 0) continue;
            lastData = elapsedMs();
            lastDataAt = lastData;
            if (streamStartedAt == 0) streamStartedAt = lastData;
            total += n;
            sink.onRtcm(buffer, n);
            notifyStatus(State.CONNECTED, null);
        }
    }

    private String request() {
        StringBuilder sb = new StringBuilder()
                .append("GET /").append(config.mountpoint).append(" HTTP/1.1\r\n")
                .append("Host: ").append(config.host).append("\r\n")
                .append("Ntrip-Version: Ntrip/2.0\r\n")
                .append("User-Agent: NTRIP here-ish/0.1\r\n")
                .append("Connection: close\r\n");
        if (config.user != null && !config.user.isEmpty()) {
            String credentials = config.user + ":" + (config.password == null ? "" : config.password);
            sb.append("Authorization: Basic ")
                    .append(base64(credentials.getBytes(StandardCharsets.UTF_8))).append("\r\n");
        }

        return sb.append("\r\n").toString();
    }

    static void verifyHostname(SSLSocket socket) throws IOException {
        SSLParameters parameters = socket.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(parameters);
        socket.startHandshake();
    }

    // java.util.Base64 needs API 26 and android.util.Base64 isn't available in JVM tests.
    static String base64(byte[] data) {
        final String alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int b = (data[i] & 0xff) << 16;
            if (i + 1 < data.length) {
                b |= (data[i + 1] & 0xff) << 8;
            }
            if (i + 2 < data.length) {
                b |= data[i + 2] & 0xff;
            }
            sb.append(alphabet.charAt((b >> 18) & 63)).append(alphabet.charAt((b >> 12) & 63));
            sb.append(i + 1 < data.length ? alphabet.charAt((b >> 6) & 63) : '=');
            sb.append(i + 2 < data.length ? alphabet.charAt(b & 63) : '=');
        }
        return sb.toString();
    }

    private String readLine(InputStream in, long deadline) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            if (elapsedMs() >= deadline || !running) {
                throw new IOException("Timed out waiting for the caster response");
            }
            int c;
            try {
                c = in.read();
            } catch (SocketTimeoutException e) {
                continue;
            }
            if (c < 0) {
                throw new IOException("Caster closed the connection");
            }
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                line.write(c);
                if (line.size() > MAX_LINE_BYTES) throw new IOException("Caster response line too long");
            }
        }
        return new String(line.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private void notifyStatus(State state, String detail) {
        listener.onStatus(state, total, detail);
    }

    private static long elapsedMs() {
        return System.nanoTime() / 1_000_000;
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // closing
            }
        }
    }

    private static final class FatalException extends IOException {
        FatalException(String message) {
            super(message);
        }
    }

    private static final class IdleException extends IOException {
        IdleException(String message) {
            super(message);
        }
    }

    private static final class MountpointUnavailableException extends IOException {
        MountpointUnavailableException(String message) {
            super(message);
        }
    }
}
