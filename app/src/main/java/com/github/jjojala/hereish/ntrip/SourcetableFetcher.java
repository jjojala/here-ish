// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.SSLSocket;

/** Fetches an NTRIP caster sourcetable. */
public final class SourcetableFetcher {
    public static final class AuthenticationException extends IOException {
        AuthenticationException() {
            super("Caster rejected credentials");
        }
    }
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_LINE_BYTES = 16_384;
    private static final int MAX_HEADERS = 100;
    private enum Request { VERSION_2, VERSION_1, ANONYMOUS_LEGACY }

    private static final class UnexpectedContentException extends IOException {
        UnexpectedContentException() {
            super("Caster did not return a sourcetable");
        }
    }

    private SourcetableFetcher() {
    }

    public static String fetch(NtripConfig config) throws IOException {
        try {
            return fetch(config, Request.VERSION_2);
        } catch (UnexpectedContentException e) {
            try {
                return fetch(config, Request.VERSION_1);
            } catch (UnexpectedContentException | SocketTimeoutException retryFailure) {
                return fetch(config, Request.ANONYMOUS_LEGACY);
            }
        }
    }

    private static String fetch(NtripConfig config, Request variant) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new java.net.InetSocketAddress(config.host, config.port),
                    CONNECT_TIMEOUT_MS);
            if (config.tls) {
                socket = ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(socket, config.host, config.port, true);
                socket.setSoTimeout(CONNECT_TIMEOUT_MS);
                NtripClient.verifyHostname((SSLSocket) socket);
            }
            socket.setSoTimeout(READ_TIMEOUT_MS);
            StringBuilder request = new StringBuilder()
                    .append(variant == Request.VERSION_2
                            ? "GET / HTTP/1.1\r\n" : "GET / HTTP/1.0\r\n");
            if (variant != Request.ANONYMOUS_LEGACY) {
                request.append("Host: ").append(config.host).append("\r\n");
            }
            if (variant == Request.VERSION_2) {
                request.append("Ntrip-Version: Ntrip/2.0\r\n");
            }
            request.append("User-Agent: NTRIP here-ish/0.1\r\n");
            if (variant != Request.ANONYMOUS_LEGACY) {
                request.append("Connection: close\r\n");
            }
            if (variant != Request.ANONYMOUS_LEGACY
                    && config.user != null && !config.user.isEmpty()) {
                String credentials = config.user + ":"
                        + (config.password == null ? "" : config.password);
                request.append("Authorization: Basic ")
                        .append(base64(credentials.getBytes(StandardCharsets.UTF_8)))
                        .append("\r\n");
            }
            request.append("\r\n");
            socket.getOutputStream().write(request.toString().getBytes(
                    StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();

            InputStream in = socket.getInputStream();
            String status = readLine(in);
            String[] parts = status.split(" ", 3);
            String code = parts.length > 1 ? parts[1] : "";
            if ("401".equals(code) || "403".equals(code)) {
                throw new AuthenticationException();
            }
            // Some SNIP casters accept an authenticated root request as a silent
            // correction stream. Do not wait for stream bytes to obtain a table.
            if (status.startsWith("ICY ") && "200".equals(code)) {
                throw new UnexpectedContentException();
            }
            if ((!status.startsWith("SOURCETABLE ") && !status.startsWith("HTTP/"))
                    || !"200".equals(code)) {
                throw new IOException("Unexpected caster response");
            }
            String header;
            boolean sourcetable = false;
            boolean chunked = false;
            int headers = 0;
            while (!(header = readLine(in)).isEmpty()) {
                if (++headers > MAX_HEADERS) throw new IOException("Too many caster headers");
                String lower = header.toLowerCase(Locale.ROOT);
                if (lower.startsWith("content-type:") && lower.contains("sourcetable")) {
                    sourcetable = true;
                }
                if (lower.startsWith("transfer-encoding:") && lower.contains("chunked")) {
                    chunked = true;
                }
            }
            if (variant == Request.VERSION_2 && status.startsWith("HTTP/") && !sourcetable) {
                throw new UnexpectedContentException();
            }
            return SourcetableReader.read(in, chunked);
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                line.write(b);
                if (line.size() > MAX_LINE_BYTES) {
                    throw new IOException("Caster response line is too long");
                }
            }
        }
        if (b < 0 && line.size() == 0) {
            throw new IOException("Caster closed the connection");
        }
        return line.toString("ISO-8859-1");
    }

    private static String base64(byte[] data) {
        final String alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int b = (data[i] & 0xff) << 16;
            if (i + 1 < data.length) {
                b |= (data[i + 1] & 0xff) << 8;
            }
            if (i + 2 < data.length) {
                b |= data[i + 2] & 0xff;
            }
            result.append(alphabet.charAt((b >> 18) & 63));
            result.append(alphabet.charAt((b >> 12) & 63));
            result.append(i + 1 < data.length ? alphabet.charAt((b >> 6) & 63) : '=');
            result.append(i + 2 < data.length ? alphabet.charAt(b & 63) : '=');
        }
        return result.toString();
    }
}
