// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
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

    private SourcetableFetcher() {
    }

    public static String fetch(NtripConfig config) throws IOException {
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
                    .append("GET / HTTP/1.1\r\n")
                    .append("Host: ").append(config.host).append("\r\n")
                    .append("Ntrip-Version: Ntrip/2.0\r\n")
                    .append("User-Agent: NTRIP here-ish/0.1\r\n")
                    .append("Connection: close\r\n");
            if (config.user != null && !config.user.isEmpty()) {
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
            if (!status.startsWith("SOURCETABLE") && !status.startsWith("HTTP/")
                    && !status.contains(" 200")) {
                throw new IOException("Unexpected caster response");
            }
            if (status.startsWith("HTTP/")) {
                if (!"200".equals(code)) throw new IOException("Unexpected caster response");
                String header;
                boolean sourcetable = false;
                while (!(header = readLine(in)).isEmpty()) {
                    String lower = header.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("content-type:")
                            && lower.contains("sourcetable")) {
                        sourcetable = true;
                    }
                }
                if (!sourcetable) {
                    throw new IOException("Caster did not return a sourcetable");
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                bytes.write(buffer, 0, read);
            }
            return bytes.toString("ISO-8859-1");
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
