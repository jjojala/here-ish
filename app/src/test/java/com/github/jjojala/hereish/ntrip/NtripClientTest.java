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
import java.io.IOException;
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
    private static final String TABLE_ROW =
            "STR;MOUNT;Base;RTCM 3.2;1005(1);2;GPS;SNIP;FIN;60.2;24.9;0;0;x;none;B;N;9600;";
    private final BlockingQueue<NtripClient.State> states = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> details = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> tables = new LinkedBlockingQueue<>();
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
        assertEquals("rtk2go.com/AJanasz", config.sourceLabel());
    }

    @Test
    public void primaryAndFallbackConfigsRemainIndependent() {
        NtripConfig primary =
                new NtripConfig("rtk2go.com", 2101, "NEAR", "primary", "primary-pass", false);
        NtripConfig fallback =
                new NtripConfig("nls.example.fi", 2101, "NLS", "fallback", "fallback-pass", true);
        assertEquals("rtk2go.com:2101/NEAR", primary.endpointLabel());
        assertEquals("nls.example.fi:2101/NLS", fallback.endpointLabel());
        assertEquals("rtk2go.com/NEAR", primary.sourceLabel());
        assertEquals("nls.example.fi/NLS", fallback.sourceLabel());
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
    public void httpSourcetableReplyIsRetriedAndCanRecoverWithoutRestart() throws Exception {
        assertSourcetableRecovery(
                "HTTP/1.1 200 OK\r\nContent-Type: gnss/sourcetable\r\nConnection: close\r\n\r\n");
    }

    @Test
    public void rev1SourcetableReplyIsRetriedAndCanRecoverWithoutRestart() throws Exception {
        assertSourcetableRecovery("SOURCETABLE 200 OK\r\nContent-Type: text/plain\r\n\r\n");
    }

    @Test
    public void incompleteSourcetableIsNotCachedAndIsRetried() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread caster = new Thread(() -> {
                serve(server, "HTTP/1.1 200 OK\r\nContent-Type: gnss/sourcetable\r\n\r\n",
                        (TABLE_ROW + "\r\n").getBytes(StandardCharsets.ISO_8859_1),
                        new ByteArrayOutputStream());
                serve(server, "ICY 200 OK\r\n", new byte[] {42}, new ByteArrayOutputStream());
            });
            caster.start();
            startTimedClient(server.getLocalPort(), (host, port) -> new InetSocketAddress(host, port));
            assertState(NtripClient.State.WAITING);
            assertTrue(details.poll(1, TimeUnit.SECONDS).contains("invalid or incomplete sourcetable"));
            waitForBytes(1);
            assertTrue(tables.isEmpty());
            caster.join(5000);
        }
    }

    @Test
    public void chunkedSourcetableIsDecodedAndReported() throws Exception {
        String table = TABLE_ROW + "\r\nENDSOURCETABLE\r\n";
        int split = 20;
        String chunks = Integer.toHexString(split) + "\r\n" + table.substring(0, split) + "\r\n"
                + Integer.toHexString(table.length() - split) + "\r\n"
                + table.substring(split) + "\r\n0\r\n\r\n";
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server,
                    "HTTP/1.1 200 OK\r\nContent-Type: gnss/sourcetable\r\n"
                            + "Transfer-Encoding: chunked\r\n\r\n",
                    chunks.getBytes(StandardCharsets.ISO_8859_1), new ByteArrayOutputStream())).start();
            startTimedClient(server.getLocalPort(), (host, port) -> new InetSocketAddress(host, port));
            assertState(NtripClient.State.WAITING);
            assertEquals(table.replace("\r\n", "\n"), tables.poll(1, TimeUnit.SECONDS));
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
    public void sourcetableRetriesWithNtrip1WhenHttpResponseIsNotATable() throws Exception {
        String table = "CAS;caster;example\r\n" + TABLE_ROW + "\r\nENDSOURCETABLE\r\n";
        try (ServerSocket server = new ServerSocket(0)) {
            ByteArrayOutputStream firstRequest = new ByteArrayOutputStream();
            ByteArrayOutputStream retryRequest = new ByteArrayOutputStream();
            Thread caster = new Thread(() -> {
                serve(server, "HTTP/1.1 200 OK\r\nContent-Type: gnss/data\r\n\r\n",
                        new byte[] {(byte) 0xd3, 0, 1}, firstRequest);
                serve(server, "SOURCETABLE 200 OK\r\nContent-Type: text/plain\r\n\r\n",
                        table.getBytes(StandardCharsets.ISO_8859_1), retryRequest);
            });
            caster.start();
            String result = SourcetableFetcher.fetch(new NtripConfig(
                    "127.0.0.1", server.getLocalPort(), "MOUNT", "user", "pass", false));
            caster.join(5000);
            assertEquals(table.replace("\r\n", "\n"), result);
            assertTrue(firstRequest.toString("ISO-8859-1").contains("Ntrip-Version: Ntrip/2.0\r\n"));
            String retry = retryRequest.toString("ISO-8859-1");
            assertTrue(retry.startsWith("GET / HTTP/1.0\r\n"));
            assertTrue(!retry.contains("Ntrip-Version:"));
            assertTrue(retry.contains("Authorization: Basic dXNlcjpwYXNz\r\n"));
        }
    }

    @Test
    public void sourcetableAcceptsHttpSourcetableWithoutRetry() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            new Thread(() -> serve(server,
                    "HTTP/1.1 200 OK\r\nContent-Type: gnss/sourcetable\r\n\r\n",
                    (TABLE_ROW + "\r\nENDSOURCETABLE\r\n").getBytes(StandardCharsets.ISO_8859_1),
                    new ByteArrayOutputStream())).start();
            assertEquals(TABLE_ROW + "\nENDSOURCETABLE\n", SourcetableFetcher.fetch(
                    new NtripConfig("127.0.0.1", server.getLocalPort(), "", "", "", false)));
        }
    }

    @Test
    public void sourcetableRetryAcceptsMislabeledHttpTable() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread caster = new Thread(() -> {
                serve(server, "HTTP/1.1 200 OK\r\nContent-Type: gnss/data\r\n\r\n",
                        new byte[0], new ByteArrayOutputStream());
                serve(server, "HTTP/1.0 200 OK\r\nContent-Type: gnss/data\r\n\r\n",
                        (TABLE_ROW + "\r\nENDSOURCETABLE\r\n").getBytes(StandardCharsets.ISO_8859_1),
                        new ByteArrayOutputStream());
            });
            caster.start();
            assertEquals(TABLE_ROW + "\nENDSOURCETABLE\n", SourcetableFetcher.fetch(
                    new NtripConfig("127.0.0.1", server.getLocalPort(), "", "", "", false)));
            caster.join(5000);
        }
    }

    @Test
    public void sourcetableRetryRejectsNonTableBody() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread caster = new Thread(() -> {
                serve(server, "HTTP/1.1 200 OK\r\nContent-Type: gnss/data\r\n\r\n",
                        new byte[0], new ByteArrayOutputStream());
                serve(server, "HTTP/1.0 200 OK\r\nContent-Type: gnss/data\r\n\r\n",
                        "not a sourcetable\r\n".getBytes(StandardCharsets.ISO_8859_1),
                        new ByteArrayOutputStream());
            });
            caster.start();
            try {
                SourcetableFetcher.fetch(new NtripConfig(
                        "127.0.0.1", server.getLocalPort(), "", "", "", false));
                throw new AssertionError("Expected non-table response to be rejected");
            } catch (IOException e) {
                assertEquals("Invalid sourcetable response", e.getMessage());
            }
            caster.join(5000);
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
                }, new NtripClient.StatusListener() {
                    @Override
                    public void onStatus(NtripClient.State state, long bytes, String detail) {
                        if (detail != null) details.add(detail);
                        states.add(state);
                    }

                    @Override
                    public void onSourcetable(String table) {
                        tables.add(table);
                    }
                }, new NtripClient.Timing(2_000, 20, 250, 30, 120), resolver);
        client.start();
    }

    private void assertSourcetableRecovery(String response) throws Exception {
        byte[] rtcm = {(byte) 0xd3, 0, 1, 42};
        byte[] table = (TABLE_ROW + "\r\nENDSOURCETABLE\r\n")
                .getBytes(StandardCharsets.ISO_8859_1);
        try (ServerSocket server = new ServerSocket(0)) {
            ByteArrayOutputStream firstRequest = new ByteArrayOutputStream();
            ByteArrayOutputStream retryRequest = new ByteArrayOutputStream();
            Thread caster = new Thread(() -> {
                serve(server, response, table, firstRequest);
                serve(server, "ICY 200 OK\r\n", rtcm, retryRequest);
            });
            caster.start();
            startTimedClient(server.getLocalPort(),
                    (host, port) -> new InetSocketAddress(host, port));
            assertState(NtripClient.State.WAITING);
            assertEquals("Mountpoint MOUNT is not available (caster sent its sourcetable)",
                    details.poll(1, TimeUnit.SECONDS));
            assertEquals(TABLE_ROW + "\nENDSOURCETABLE\n", tables.poll(1, TimeUnit.SECONDS));
            assertEquals(0, received.size());
            waitForBytes(rtcm.length);
            caster.join(5000);
            assertArrayEquals(rtcm, received.toByteArray());
            assertEquals(firstRequest.toString("ISO-8859-1"), retryRequest.toString("ISO-8859-1"));
            assertTrue("temporary unavailability was treated as fatal",
                    !states.contains(NtripClient.State.FAILED));
        }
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
