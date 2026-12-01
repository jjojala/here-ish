// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class SourcetableCompatibilityTest {
    private static final String ROW =
            "STR;TEST;;RTCM 3;;2;GPS;;;60;25;0;0;;;N;N";
    private static final String HEADERS =
            "SOURCETABLE 200 OK\r\nContent-Type: text/plain\r\n\r\n";

    @Test
    public void snipSilentStreamResponsesFallBackToAnonymousMinimalRequest() throws Exception {
        List<String> requests = exercise(HEADERS + ROW + "\r\nENDSOURCETABLE\r\n", null);
        assertTrue(requests.get(0).startsWith("GET / HTTP/1.1\r\n"));
        assertTrue(requests.get(1).startsWith("GET / HTTP/1.0\r\n"));
        assertTrue(requests.get(0).contains("Authorization: Basic "));
        assertTrue(requests.get(1).contains("Authorization: Basic "));
        assertEquals("GET / HTTP/1.0\r\nUser-Agent: NTRIP here-ish/0.1\r\n\r\n",
                requests.get(2));
    }

    @Test
    public void anonymousFallbackStillRequiresACompleteTable() throws Exception {
        exercise(HEADERS + ROW + "\r\n", "Incomplete sourcetable response");
    }

    @Test
    public void anonymousFallbackRejectsHtmlAndDoesNotEchoIt() throws Exception {
        exercise("HTTP/1.0 200 OK\r\nContent-Type: text/html\r\n\r\n"
                + "<html>private response</html>\r\n", "Invalid sourcetable response");
    }

    @Test
    public void anonymousFallbackPreservesAuthenticationRejection() throws Exception {
        exercise("HTTP/1.0 403 private response\r\n\r\n", "Caster rejected credentials");
    }

    private List<String> exercise(String lastResponse, String expectedError) throws Exception {
        List<String> requests = new ArrayList<>();
        AtomicReference<Throwable> peerFailure = new AtomicReference<>();
        try (ServerSocket server = new ServerSocket(0)) {
            server.setSoTimeout(5000);
            Thread peer = new Thread(() -> {
                String[] responses = {
                        "HTTP/1.1 200 OK\r\nContent-Type: gnss/data\r\n\r\n",
                        "ICY 200 OK\r\n",
                        lastResponse
                };
                try {
                    for (int i = 0; i < responses.length; i++) {
                        try (Socket socket = server.accept()) {
                            socket.setSoTimeout(5000);
                            InputStream input = socket.getInputStream();
                            ByteArrayOutputStream request = new ByteArrayOutputStream();
                            while (!request.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
                                int b = input.read();
                                if (b < 0) throw new IOException("Incomplete request");
                                request.write(b);
                            }
                            requests.add(request.toString("ISO-8859-1"));
                            socket.getOutputStream().write(
                                    responses[i].getBytes(StandardCharsets.ISO_8859_1));
                            socket.getOutputStream().flush();
                            // No body and no EOF for the first two attempts, like the
                            // observed caster. The client must close and advance promptly.
                            if (i < 2) assertEquals(-1, input.read());
                        }
                    }
                } catch (Throwable error) {
                    peerFailure.set(error);
                }
            });
            peer.start();
            try {
                try {
                    String table = SourcetableFetcher.fetch(new NtripConfig(
                            "127.0.0.1", server.getLocalPort(), "MOUNT",
                            "user", "password", false));
                    if (expectedError != null) fail("Expected " + expectedError);
                    assertEquals(ROW + "\nENDSOURCETABLE\n", table);
                } catch (IOException error) {
                    if (expectedError == null) throw error;
                    assertEquals(expectedError, error.getMessage());
                    assertFalse(error.toString().contains("private response"));
                }
            } finally {
                server.close();
                peer.join(6000);
            }
            assertFalse("Caster thread did not finish", peer.isAlive());
            if (peerFailure.get() != null) throw new AssertionError(peerFailure.get());
            assertEquals(3, requests.size());
            return requests;
        }
    }
}
