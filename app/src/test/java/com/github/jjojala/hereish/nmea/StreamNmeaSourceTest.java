// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class StreamNmeaSourceTest {
    private StreamNmeaSource source;

    @After
    public void tearDown() {
        if (source != null) {
            source.stop();
        }
    }

    @Test
    public void deliversSentencesAndReconnectsAfterEof() throws Exception {
        String[] s = SimulatedNmeaSource.sentences(0);
        // noise, a blank line and a sentence without CR, as real receivers produce
        byte[] data = ("\r\n\u00d3garbage\r\n" + s[0] + "\r\n" + s[1] + "\n").getBytes("ISO-8859-1");
        AtomicInteger opens = new AtomicInteger();
        List<String> got = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(4);

        source = new StreamNmeaSource(attempt -> {
            opens.incrementAndGet();
            return new FakeTransport(new ByteArrayInputStream(data), new ByteArrayOutputStream());
        }, status -> { }, 10);
        source.start(sentence -> {
            got.add(sentence);
            latch.countDown();
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertTrue(opens.get() >= 2);
        assertEquals(s[0], got.get(0));
        assertEquals(s[1], got.get(1));
    }

    @Test
    public void writesRtcmToTheConnectedReceiver() throws Exception {
        ByteArrayOutputStream rtcmOut = new ByteArrayOutputStream();
        CountDownLatch connected = new CountDownLatch(1);
        source = new StreamNmeaSource(
                attempt -> new FakeTransport(new BlockingInput(), rtcmOut),
                status -> {
                    if (status.equals("Connected")) {
                        connected.countDown();
                    }
                }, 10);
        source.start(sentence -> { });
        assertTrue(connected.await(5, TimeUnit.SECONDS));

        byte[] rtcm = {(byte) 0xD3, 0, 4, 1, 2, 3, 4};
        source.writeRtcm(rtcm, rtcm.length);
        assertArrayEquals(rtcm, rtcmOut.toByteArray());
    }

    @Test
    public void reconnectsWhenTheLinkStaysOpenButSilent() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        List<String> statuses = new CopyOnWriteArrayList<>();
        CountDownLatch reopened = new CountDownLatch(2);
        source = new StreamNmeaSource(attempt -> {
            opens.incrementAndGet();
            reopened.countDown();
            return new FakeTransport(new BlockingInput(), new ByteArrayOutputStream());
        }, statuses::add, 10, 100);
        source.start(sentence -> { });

        assertTrue(reopened.await(5, TimeUnit.SECONDS));
        assertTrue(statuses.toString(), statuses.contains("Disconnected: No data for 0.1 s"));
    }

    @Test
    public void simulatedTransportProducesParsableNmeaAndCountsRtcm() throws Exception {
        SimulatedTransport transport = new SimulatedTransport();
        try {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(transport.input(), "ISO-8859-1"));
            NmeaParser parser = new NmeaParser();
            GnssFix fix = null;
            while (fix == null) {
                fix = parser.feed(reader.readLine());
            }
            transport.output().write(new byte[10]);
            assertEquals(10, transport.rtcmBytesReceived());
        } finally {
            transport.close();
        }
    }

    @Test
    public void backoffDoublesAndIsBounded() {
        long delay = 1_000;
        for (long expected : new long[] {2_000, 4_000, 8_000, 15_000, 15_000}) {
            delay = StreamNmeaSource.nextBackoff(delay);
            assertEquals(expected, delay);
        }
    }

    @Test
    public void stopCancelsAnInProgressConnectionAndPreventsRetries() throws Exception {
        CountDownLatch connecting = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        AtomicInteger opens = new AtomicInteger();
        source = new StreamNmeaSource(attempt -> {
            opens.incrementAndGet();
            attempt.register(closed::countDown);
            connecting.countDown();
            try {
                closed.await();
            } catch (InterruptedException ignored) {
                // Simulate a connect call that is only unblocked by closing its socket.
                while (closed.getCount() != 0) {
                    Thread.yield();
                }
            }
            throw new IOException("closed");
        }, status -> {
            if (status.equals("Stopped")) stopped.countDown();
        }, 10);
        source.start(sentence -> { });
        assertTrue(connecting.await(5, TimeUnit.SECONDS));
        source.stop();
        assertTrue(closed.await(1, TimeUnit.SECONDS));
        assertTrue(stopped.await(1, TimeUnit.SECONDS));
        assertEquals(1, opens.get());
    }

    @Test
    public void stopInterruptsBackoff() throws Exception {
        CountDownLatch disconnected = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        AtomicInteger opens = new AtomicInteger();
        source = new StreamNmeaSource(attempt -> {
            opens.incrementAndGet();
            throw new IOException("offline");
        }, status -> {
            if (status.startsWith("Disconnected")) disconnected.countDown();
            if (status.equals("Stopped")) stopped.countDown();
        }, 5_000);
        source.start(sentence -> { });
        assertTrue(disconnected.await(5, TimeUnit.SECONDS));
        source.stop();
        assertTrue(stopped.await(1, TimeUnit.SECONDS));
        assertEquals(1, opens.get());
    }

    @Test
    public void cancelledAttemptClosesLateRegisteredSocket() throws Exception {
        StreamNmeaSource.ConnectionAttempt attempt = new StreamNmeaSource.ConnectionAttempt();
        attempt.cancel();
        CountDownLatch closed = new CountDownLatch(1);
        try {
            attempt.register(closed::countDown);
            throw new AssertionError("cancelled attempt accepted a socket");
        } catch (IOException expected) {
            assertTrue(closed.await(1, TimeUnit.SECONDS));
        }
    }

    @Test
    public void tcpReconnectsAfterPeerCloses() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            CountDownLatch received = new CountDownLatch(2);
            Thread peer = new Thread(() -> {
                try {
                    for (int i = 0; i < 2; i++) {
                        try (Socket socket = server.accept()) {
                            socket.getOutputStream().write("$test*00\n".getBytes("ISO-8859-1"));
                        }
                    }
                } catch (IOException ignored) {
                    // Closing the server also ends a pending accept.
                }
            });
            peer.start();
            source = new StreamNmeaSource(
                    attempt -> TcpTransport.open("127.0.0.1", server.getLocalPort(), attempt),
                    status -> { }, 10);
            source.start(sentence -> received.countDown());
            assertTrue(received.await(5, TimeUnit.SECONDS));
            peer.join(1_000);
            assertFalse(peer.isAlive());
        }
    }

    @Test
    public void simulatedTransportRecoversAfterDisconnect() throws Exception {
        CountDownLatch received = new CountDownLatch(2);
        AtomicInteger opens = new AtomicInteger();
        source = new StreamNmeaSource(attempt -> {
            opens.incrementAndGet();
            SimulatedTransport transport = new SimulatedTransport();
            if (opens.get() == 1) {
                transport.close();
            }
            return transport;
        }, status -> { }, 10);
        source.start(sentence -> {
            if (opens.get() >= 2) received.countDown();
        });
        assertTrue(received.await(5, TimeUnit.SECONDS));
        assertTrue(opens.get() >= 2);
    }

    @Test
    public void restartRequestedDuringShutdownIsNotLost() throws Exception {
        CountDownLatch connected = new CountDownLatch(1);
        CountDownLatch restarted = new CountDownLatch(1);
        AtomicInteger opens = new AtomicInteger();
        source = new StreamNmeaSource(attempt -> {
            if (opens.incrementAndGet() == 2) restarted.countDown();
            return new FakeTransport(new BlockingInput(), new ByteArrayOutputStream());
        }, status -> {
            if (status.equals("Connected")) connected.countDown();
            if (status.equals("Stopped") && opens.get() == 1) source.start(sentence -> { });
        }, 10);
        source.start(sentence -> { });
        assertTrue(connected.await(5, TimeUnit.SECONDS));
        source.stop();
        assertTrue(restarted.await(5, TimeUnit.SECONDS));
    }

    private static final class FakeTransport implements GnssTransport {
        private final InputStream in;
        private final OutputStream out;

        FakeTransport(InputStream in, OutputStream out) {
            this.in = in;
            this.out = out;
        }

        @Override
        public InputStream input() {
            return in;
        }

        @Override
        public OutputStream output() {
            return out;
        }

        @Override
        public void close() {
            if (in instanceof BlockingInput) {
                ((BlockingInput) in).release();
            }
        }
    }

    /** Blocks on read until released, like an idle serial link. */
    private static final class BlockingInput extends InputStream {
        private final CountDownLatch released = new CountDownLatch(1);

        void release() {
            released.countDown();
        }

        @Override
        public int read() throws IOException {
            try {
                released.await();
            } catch (InterruptedException e) {
                throw new IOException("interrupted");
            }
            return -1;
        }
    }
}
