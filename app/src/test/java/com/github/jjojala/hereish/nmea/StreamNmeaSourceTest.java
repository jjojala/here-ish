package com.github.jjojala.hereish.nmea;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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

        source = new StreamNmeaSource(() -> {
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
                () -> new FakeTransport(new BlockingInput(), rtcmOut),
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
        source = new StreamNmeaSource(() -> {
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
