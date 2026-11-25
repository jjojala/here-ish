package com.github.jjojala.hereish.ntrip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.net.ssl.SSLSocketFactory;

/**
 * NTRIP (Rev1 and Rev2) client. Connects to a caster, passes the RTCM stream to
 * an {@link RtcmSink}, optionally reports the receiver position (GGA) to the
 * caster, and reconnects with backoff until stopped.
 */
public final class NtripClient {
    public enum State { STOPPED, CONNECTING, CONNECTED, WAITING, FAILED }

    public interface StatusListener {
        /** Called on the client thread. {@code detail} may be null. */
        void onStatus(State state, long bytesReceived, String detail);
    }

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 1_000;
    private static final long IDLE_LIMIT_MS = 30_000;
    private static final long GGA_INTERVAL_MS = 10_000;
    private static final long MIN_BACKOFF_MS = 1_000;
    private static final long MAX_BACKOFF_MS = 30_000;
    // A session shorter than this doesn't count as healthy, so the backoff keeps growing.
    private static final long HEALTHY_SESSION_MS = 30_000;

    private final NtripConfig config;
    private final RtcmSink sink;
    private final StatusListener listener;
    private volatile String gga;
    private volatile boolean running;
    private volatile Socket socket;
    private Thread thread;
    private long total;
    private long streamStartedAt; // 0 while no RTCM stream is being received

    public NtripClient(NtripConfig config, RtcmSink sink, StatusListener listener) {
        this.config = config;
        this.sink = sink;
        this.listener = listener;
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
        long backoff = MIN_BACKOFF_MS;
        while (running) {
            notifyStatus(State.CONNECTING, null);
            streamStartedAt = 0;
            try {
                session();
            } catch (FatalException e) {
                notifyStatus(State.FAILED, e.getMessage());
                return;
            } catch (IOException e) {
                if (!running) {
                    break;
                }
                notifyStatus(State.WAITING, e.getMessage());
            }
            if (streamStartedAt != 0
                    && System.currentTimeMillis() - streamStartedAt >= HEALTHY_SESSION_MS) {
                backoff = MIN_BACKOFF_MS;
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
        }
        notifyStatus(State.STOPPED, null);
    }

    /** One connection; ends by throwing, or returns when the client is stopped. */
    private void session() throws IOException {
        Socket s = new Socket();
        socket = s;
        try {
            s.connect(new java.net.InetSocketAddress(config.host, config.port), CONNECT_TIMEOUT_MS);
            if (config.tls) {
                s = ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(s, config.host, config.port, true);
                socket = s;
            }
            s.setSoTimeout(READ_TIMEOUT_MS);
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            out.write(request().getBytes(StandardCharsets.ISO_8859_1));
            out.flush();

            String status = readLine(in);
            boolean sourcetable = status.startsWith("SOURCETABLE");
            if (status.contains(" 401") || status.contains(" 403")) {
                throw new FatalException("Caster rejected the credentials: " + status);
            }
            if (!sourcetable && !status.startsWith("ICY 200") && !status.contains(" 200")) {
                throw new IOException("Unexpected caster response: " + status);
            }
            if (status.startsWith("HTTP/")) {
                String header;
                while (!(header = readLine(in)).isEmpty()) {
                    if (header.toLowerCase(Locale.ROOT).startsWith("content-type:")
                            && header.toLowerCase(Locale.ROOT).contains("sourcetable")) {
                        sourcetable = true;
                    }
                }
            }
            // A caster answers with its sourcetable when the mountpoint is offline or unknown.
            if (sourcetable) {
                throw new FatalException("Mountpoint " + config.mountpoint
                        + " is not available (caster sent its sourcetable)");
            }
            notifyStatus(State.CONNECTED, null);
            streamStartedAt = System.currentTimeMillis();
            stream(in, out);
            return;
        } finally {
            closeQuietly(s);
        }
    }

    private void stream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[4096];
        long lastData = System.currentTimeMillis();
        long lastGga = 0;
        while (running) {
            long now = System.currentTimeMillis();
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
                if (now - lastData > IDLE_LIMIT_MS) {
                    throw new IOException("No data from caster for " + IDLE_LIMIT_MS / 1000 + " s");
                }
                continue;
            }
            if (n < 0) {
                throw new IOException("Caster closed the connection");
            }
            lastData = now;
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

    private String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        long deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS;
        while (true) {
            int c;
            try {
                c = in.read();
            } catch (SocketTimeoutException e) {
                if (System.currentTimeMillis() > deadline || !running) {
                    throw new IOException("Timed out waiting for the caster response");
                }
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
            }
        }
        return new String(line.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private void notifyStatus(State state, String detail) {
        listener.onStatus(state, total, detail);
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
}
