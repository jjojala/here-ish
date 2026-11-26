// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class NtripClientTest {
    private final BlockingQueue<NtripClient.State> states = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> details = new LinkedBlockingQueue<>();
    private final ByteArrayOutputStream received = new ByteArrayOutputStream();
    private NtripClient client;

    @After
    public void tearDown() {
        if (client != null) {
            client.stop();
        }
    }

    @Test
    public void base64MatchesRfc4648() {
        assertEquals("", NtripClient.base64(new byte[0]));
        assertEquals("Zg==", NtripClient.base64("f".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Zm8=", NtripClient.base64("fo".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Zm9v", NtripClient.base64("foo".getBytes(StandardCharsets.UTF_8)));
        assertEquals("dXNlcjpwYXNz",
                NtripClient.base64("user:pass".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void configReportsCasterAndMountpointEndpoint() {
        NtripConfig config =
                new NtripConfig("rtk2go.com", 2101, "AJanasz", "user", "pass", false);
        assertEquals("rtk2go.com:2101/AJanasz", config.endpointLabel());
    }

    @Test
    public void primaryAndFallbackConfigsRemainIndependent() {
        NtripConfig primary =
                new NtripConfig("rtk2go.com", 2101, "NEAR", "primary", "primary-pass", false);
        NtripConfig fallback =
                new NtripConfig("nls.example.fi", 2101, "NLS", "fallback", "fallback-pass", true);
        assertEquals("rtk2go.com:2101/NEAR", primary.endpointLabel());
        assertEquals("nls.example.fi:2101/NLS", fallback.endpointLabel());
        assertEquals("primary", primary.user);
        assertEquals("fallback", fallback.user);
    }

    @Test
    public void rev2CasterStreamsRtcmToSink() throws Exception {
        byte[] rtcm = {(byte) 0xD3, 0x00, 0x13, 1, 2, 3, 4, 5};
        try (ServerSocket server = new ServerSocket(0)) {
            ByteArrayOutputStream requestBytes = new ByteArrayOutputStream();
            Thread caster = new Thread(() -> serve(server,
                    "HTTP/1.1 200 OK\r\nNtrip-Version: Ntrip/2.0\r\n\r\n", rtcm, requestBytes));
            caster.start();

            startClient(server.getLocalPort(), "MOUNT");
            assertState(NtripClient.State.CONNECTED);
            caster.join(5000);
            waitForBytes(rtcm.length);

            String request = requestBytes.toString("ISO-8859-1");
            assertTrue(request, request.startsWith("GET /MOUNT HTTP/1.1\r\n"));
            assertTrue(request, request.contains("Authorization: Basic dXNlcjpwYXNz\r\n"));
            assertTrue(request, request.contains("Ntrip-Version: Ntrip/2.0\r\n"));
            assertArrayEquals(rtcm, received.toByteArray());
        }
    }

    @Test
    public void rev1IcyResponseIsAccepted() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server, "ICY 200 OK\r\n", new byte[] {9, 8, 7},
                    new ByteArrayOutputStream())).start();
            startClient(server.getLocalPort(), "MOUNT");
            assertState(NtripClient.State.CONNECTED);
            waitForBytes(3);
        }
    }

    @Test
    public void sourcetableReplyMeansMountpointUnavailable() throws Exception {
        byte[] table = "STR;SOMEWHERE;x\r\nENDSOURCETABLE\r\n".getBytes(StandardCharsets.ISO_8859_1);
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server,
                    "HTTP/1.1 200 OK\r\nContent-Type: gnss/sourcetable\r\nConnection: close\r\n\r\n",
                    table, new ByteArrayOutputStream())).start();
            startClient(server.getLocalPort(), "OFFLINE");
            assertState(NtripClient.State.FAILED);
            assertEquals(0, received.size());
        }
    }

    @Test
    public void rejectedCredentialsFailWithoutRetrying() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server, "HTTP/1.1 401 pass\r\n\r\n", new byte[0],
                    new ByteArrayOutputStream())).start();
            startClient(server.getLocalPort(), "MOUNT");
            assertState(NtripClient.State.FAILED);
            String detail = details.poll(1, TimeUnit.SECONDS);
            assertEquals("Caster rejected credentials (HTTP 401). Check the user and password in settings.",
                    detail);
        }
    }

    @Test
    public void unexpectedCasterResponseDoesNotAppearInStatus() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server, "HTTP/1.1 500 pass\r\n\r\n", new byte[0],
                    new ByteArrayOutputStream())).start();
            startClient(server.getLocalPort(), "MOUNT");
            assertState(NtripClient.State.WAITING);
            assertEquals("Network failure: check connection and TLS settings",
                    details.poll(1, TimeUnit.SECONDS));
        }
    }

    @Test
    public void sourcetableRejectsCredentialsWithoutEchoingResponse() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server, "HTTP/1.1 403 pass\r\n\r\n", new byte[0],
                    new ByteArrayOutputStream())).start();
            try {
                SourcetableFetcher.fetch(new NtripConfig(
                        "127.0.0.1", server.getLocalPort(), "", "user", "pass", false));
                throw new AssertionError("Expected authentication failure");
            } catch (SourcetableFetcher.AuthenticationException e) {
                assertEquals("Caster rejected credentials", e.getMessage());
            }
        }
    }

    @Test
    public void missingMountpointIsFatal() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server, "HTTP/1.1 404 Not Found\r\n\r\n", new byte[0],
                    new ByteArrayOutputStream())).start();
            startClient(server.getLocalPort(), "MISSING");
            assertState(NtripClient.State.FAILED);
        }
    }

    @Test
    public void slowResponseAndIntermittentBytesDoNotCauseEarlyIdle() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread caster = new Thread(() -> {
                try (Socket s = server.accept()) {
                    Thread.sleep(150);
                    OutputStream out = s.getOutputStream();
                    out.write("HTTP/1.1 200 OK\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                    for (int i = 0; i < 3; i++) {
                        Thread.sleep(100);
                        out.write(i);
                        out.flush();
                    }
                    Thread.sleep(100);
                } catch (Exception ignored) {
                    // test ends the connection
                }
            });
            caster.start();
            startTimedClient(server.getLocalPort(),
                    (host, port) -> new InetSocketAddress(host, port));
            waitForBytes(3);
            assertTrue("slow stream was considered idle", !states.contains(NtripClient.State.WAITING));
            caster.join(2000);
        }
    }

    @Test
    public void idleStreamIsRetriedAndCanReceiveDataAfterReconnect() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread caster = new Thread(() -> {
                try (Socket first = server.accept()) {
                    first.getOutputStream().write("ICY 200 OK\r\n".getBytes(StandardCharsets.ISO_8859_1));
                    first.getOutputStream().flush();
                    Thread.sleep(400);
                } catch (Exception ignored) {
                    return;
                }
                serve(server, "ICY 200 OK\r\n", new byte[]{42}, new ByteArrayOutputStream());
            });
            caster.start();
            startTimedClient(server.getLocalPort(),
                    (host, port) -> new InetSocketAddress(host, port));
            assertState(NtripClient.State.WAITING);
            assertTrue(details.poll(1, TimeUnit.SECONDS).startsWith("Idle stream:"));
            waitForBytes(1);
            caster.join(2000);
        }
    }

    @Test
    public void temporaryDnsFailureRetriesAndDistinguishesNetworkFailure() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server, "ICY 200 OK\r\n", new byte[]{7},
                    new ByteArrayOutputStream())).start();
            AtomicInteger attempts = new AtomicInteger();
            startTimedClient(server.getLocalPort(), (host, port) -> {
                if (attempts.getAndIncrement() == 0) throw new UnknownHostException(host);
                return new InetSocketAddress(host, port);
            });
            assertState(NtripClient.State.WAITING);
            assertTrue(details.poll(1, TimeUnit.SECONDS).startsWith("DNS failure:"));
            waitForBytes(1);
            assertTrue(attempts.get() >= 2);
        }
    }

    @Test
    public void droppedConnectionIsRetriedAsNetworkFailure() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread caster = new Thread(() -> {
                try (Socket first = server.accept()) {
                    InputStream in = first.getInputStream();
                    int matched = 0;
                    while (matched < 4) {
                        int c = in.read();
                        if (c < 0) return;
                        matched = (c == (matched % 2 == 0 ? '\r' : '\n'))
                                ? matched + 1 : (c == '\r' ? 1 : 0);
                    }
                    first.getOutputStream().write("ICY 200 OK\r\n\1".getBytes(StandardCharsets.ISO_8859_1));
                    first.getOutputStream().flush();
                } catch (Exception ignored) {
                    return;
                }
                serve(server, "ICY 200 OK\r\n", new byte[]{2}, new ByteArrayOutputStream());
            });
            caster.start();
            startTimedClient(server.getLocalPort(),
                    (host, port) -> new InetSocketAddress(host, port));
            assertState(NtripClient.State.WAITING);
            assertTrue(details.poll(1, TimeUnit.SECONDS).startsWith("Network failure:"));
            waitForBytes(2);
            caster.join(2000);
        }
    }

    private void startTimedClient(int port, NtripClient.Resolver resolver) {
        client = new NtripClient(new NtripConfig("127.0.0.1", port, "MOUNT", "", "", false),
                (data, length) -> {
                    synchronized (received) {
                        received.write(data, 0, length);
                    }
                }, (state, bytes, detail) -> {
                    if (detail != null) details.add(detail);
                    states.add(state);
                }, new NtripClient.Timing(2_000, 20, 250, 30, 120), resolver);
        client.start();
    }

    private void startClient(int port, String mountpoint) {
        client = new NtripClient(
                new NtripConfig("127.0.0.1", port, mountpoint, "user", "pass", false),
                (data, length) -> {
                    synchronized (received) {
                        received.write(data, 0, length);
                    }
                },
                (state, bytes, detail) -> {
                    if (detail != null) details.add(detail);
                    states.add(state);
                });
        client.start();
    }

    private void assertState(NtripClient.State expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            NtripClient.State s = states.poll(100, TimeUnit.MILLISECONDS);
            if (s == expected) {
                return;
            }
        }
        throw new AssertionError("never reached " + expected);
    }

    private void waitForBytes(int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            synchronized (received) {
                if (received.size() >= count) {
                    return;
                }
            }
            Thread.sleep(20);
        }
        throw new AssertionError("only got " + received.size() + " bytes");
    }

    private static void serve(ServerSocket server, String response, byte[] body,
                              ByteArrayOutputStream requestOut) {
        try (Socket s = server.accept()) {
            InputStream in = s.getInputStream();
            int matched = 0;
            while (matched < 4) { // read up to the blank line
                int c = in.read();
                if (c < 0) {
                    return;
                }
                requestOut.write(c);
                matched = (c == (matched % 2 == 0 ? '\r' : '\n')) ? matched + 1 : (c == '\r' ? 1 : 0);
            }
            OutputStream out = s.getOutputStream();
            out.write(response.getBytes(StandardCharsets.ISO_8859_1));
            out.write(body);
            out.flush();
            Thread.sleep(500);
        } catch (Exception ignored) {
            // test ends the connection
        }
    }
}
