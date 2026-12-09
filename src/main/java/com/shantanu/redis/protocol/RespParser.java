
package com.shantanu.redis.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * RESP2 request parser for arrays of bulk strings.
 *
 * Supports the RedisX text-command subset of RESP2.
 * Enforces limits on array elements, bulk strings, lines,
 * and total bytes per request.
 */
public class RespParser {

    private static final int MAX_ARRAY_ELEMENTS = 1024;
    private static final int MAX_BULK_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LINE_BYTES = 64 * 1024;
    private static final long MAX_REQUEST_BYTES = 32L * 1024 * 1024;

    public String[] parse(InputStream input) throws IOException {

        if (input == null) {
            throw new IllegalArgumentException("Input stream cannot be null");
        }

        RequestBudget budget = new RequestBudget(MAX_REQUEST_BYTES);

        String header = readLine(input, budget);

        if (header == null) {
            return null;
        }

        if (!header.startsWith("*")) {
            throw new IOException("Expected RESP array header");
        }

        int count = parseNumber(header.substring(1), "array length");

        if (count < 1 || count > MAX_ARRAY_ELEMENTS) {
            throw new IOException("RESP array length out of range");
        }

        String[] args = new String[count];

        for (int i = 0; i < count; i++) {

            String bulkHeader = readLine(input, budget);

            if (bulkHeader == null || !bulkHeader.startsWith("$")) {
                throw new IOException("Expected RESP bulk string header");
            }

            int length = parseNumber(
                bulkHeader.substring(1),
                "bulk string length"
            );

            if (length < 0 || length > MAX_BULK_BYTES) {
                throw new IOException("RESP bulk string length out of range");
            }

            budget.ensureAvailable((long) length + 2);

            byte[] bytes = input.readNBytes(length);
            budget.consume(bytes.length);

            if (bytes.length != length) {
                throw new IOException("Incomplete RESP bulk string");
            }

            int cr = readByte(input, budget);
            int lf = readByte(input, budget);

            if (cr != '\r' || lf != '\n') {
                throw new IOException("Invalid RESP bulk string terminator");
            }

            args[i] = new String(bytes, StandardCharsets.UTF_8);
        }

        return args;
    }

    private int parseNumber(String value, String label) throws IOException {

        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid RESP " + label, e);
        }
    }

    private String readLine(
        InputStream input,
        RequestBudget budget
    ) throws IOException {

        StringBuilder line = new StringBuilder();

        while (true) {

            int b = readByte(input, budget);

            if (b == -1) {

                if (line.length() == 0) {
                    return null;
                }

                throw new IOException("Incomplete RESP line");
            }

            if (b == '\r') {

                int next = readByte(input, budget);

                if (next != '\n') {
                    throw new IOException("Invalid RESP line terminator");
                }

                return line.toString();
            }

            if (b == '\n') {
                throw new IOException("Invalid RESP line terminator");
            }

            if (line.length() >= MAX_LINE_BYTES) {
                throw new IOException("RESP line too long");
            }

            line.append((char) (b & 0xff));
        }
    }

    private int readByte(
        InputStream input,
        RequestBudget budget
    ) throws IOException {

        // Read first so EOF can be detected even at the exact budget limit.
        int value = input.read();

        if (value != -1) {
            budget.consume(1);
        }

        return value;
    }

    private static class RequestBudget {

        private final long maximum;
        private long consumed;

        private RequestBudget(long maximum) {
            this.maximum = maximum;
        }

        private void ensureAvailable(long bytes) throws IOException {

            if (bytes < 0 || bytes > maximum - consumed) {
                throw new IOException("RESP request exceeds maximum size");
            }
        }

        private void consume(long bytes) throws IOException {

            ensureAvailable(bytes);
            consumed += bytes;
        }
    }
}
