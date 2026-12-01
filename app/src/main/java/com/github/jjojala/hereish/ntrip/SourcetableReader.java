// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Jari Ojala (jari.ojala@iki.fi)

package com.github.jjojala.hereish.ntrip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Reads a bounded, complete sourcetable, including HTTP chunked bodies. */
final class SourcetableReader {
    private static final int MAX_LINE = 16_384;
    private static final int MAX_TABLE = 16 * 1024 * 1024;

    private SourcetableReader() {
    }

    static String read(InputStream input, boolean chunked) throws IOException {
        InputStream body = chunked ? new ChunkedInput(input) : input;
        StringBuilder table = new StringBuilder();
        while (true) {
            String line = readLine(body);
            if (line.equals("ENDSOURCETABLE")) {
                if (chunked) {
                    int trailing = 0;
                    while (body.read() != -1) {
                        if (++trailing > MAX_LINE) throw new IOException("Invalid sourcetable trailer");
                    }
                }
                table.append(line).append('\n');
                return table.toString();
            }
            if (line.startsWith("STR;")) {
                if (SourcetableParser.parseLine(line) == null) {
                    throw new IOException("Malformed sourcetable entry");
                }
            } else if (!line.startsWith("CAS;") && !line.startsWith("NET;")
                    && !line.isEmpty()) {
                throw new IOException("Invalid sourcetable response");
            }
            table.append(line).append('\n');
            if (table.length() > MAX_TABLE) {
                throw new IOException("Caster sourcetable is too large");
            }
        }
    }

    private static String readLine(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = input.read()) != -1) {
            if (b == '\n') return line.toString("ISO-8859-1");
            if (b != '\r') {
                line.write(b);
                if (line.size() > MAX_LINE) throw new IOException("Caster response line is too long");
            }
        }
        throw new IOException("Incomplete sourcetable response");
    }

    private static final class ChunkedInput extends InputStream {
        private final InputStream input;
        private long remaining;
        private boolean first = true;
        private boolean ended;

        ChunkedInput(InputStream input) {
            this.input = input;
        }

        @Override
        public int read() throws IOException {
            if (ended) return -1;
            if (remaining == 0) {
                if (!first && (input.read() != '\r' || input.read() != '\n')) {
                    throw new IOException("Invalid chunk delimiter");
                }
                first = false;
                String size = readLine(input);
                int semicolon = size.indexOf(';');
                if (semicolon >= 0) size = size.substring(0, semicolon);
                try {
                    remaining = Long.parseLong(size.trim(), 16);
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid chunk size", e);
                }
                if (remaining < 0 || remaining > MAX_TABLE) {
                    throw new IOException("Invalid chunk size");
                }
                if (remaining == 0) {
                    int trailers = 0;
                    while (!readLine(input).isEmpty()) {
                        if (++trailers > 100) throw new IOException("Too many chunk trailers");
                    }
                    ended = true;
                    return -1;
                }
            }
            int b = input.read();
            if (b < 0) throw new IOException("Incomplete chunk");
            remaining--;
            return b;
        }
    }
}
