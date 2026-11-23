package com.github.jjojala.hereish.nmea;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Receiver (or a simulator such as socat/gpsfake) reachable over TCP. */
public final class TcpTransport implements GnssTransport {
    private static final int CONNECT_TIMEOUT_MS = 10_000;

    private final Socket socket = new Socket();

    public static TcpTransport open(String host, int port) throws IOException {
        TcpTransport transport = new TcpTransport();
        try {
            transport.socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        } catch (IOException e) {
            transport.close();
            throw e;
        }
        return transport;
    }

    private TcpTransport() {
    }

    @Override
    public InputStream input() {
        try {
            return socket.getInputStream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public OutputStream output() {
        try {
            return socket.getOutputStream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // closing
        }
    }
}
