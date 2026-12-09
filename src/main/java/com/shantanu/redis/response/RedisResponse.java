
package com.shantanu.redis.response;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Objects;

public class RedisResponse {

    public static String simpleString(String value) {

        Objects.requireNonNull(value, "Simple string cannot be null");
        rejectLineBreaks(value);

        return "+" + value + "\r\n";
    }

    public static String error(String message) {

        Objects.requireNonNull(message, "Error message cannot be null");
        rejectLineBreaks(message);

        return "-ERR " + message + "\r\n";
    }

    public static String bulkString(String value) {

        if (value == null) {
            return nullBulkString();
        }

        int length = value.getBytes(StandardCharsets.UTF_8).length;

        return "$" + length + "\r\n" + value + "\r\n";
    }

    public static String nullBulkString() {
        return "$-1\r\n";
    }

    public static String integer(long value) {
        return ":" + value + "\r\n";
    }

    public static String array(Collection<String> values) {

        Objects.requireNonNull(values, "Array values cannot be null");

        StringBuilder response = new StringBuilder()
            .append("*")
            .append(values.size())
            .append("\r\n");

        for (String value : values) {
            response.append(bulkString(value));
        }

        return response.toString();
    }

    private static void rejectLineBreaks(String value) {

        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(
                "RESP simple strings and errors cannot contain CR or LF"
            );
        }
    }

    /**
     * Builds a RESP array whose elements are already encoded RESP responses.
     * Unlike array(Collection), this does not wrap each response as a bulk string.
     */
    public static String arrayOfRawResponses(Collection<String> responses) {
        Objects.requireNonNull(responses, "responses");
        StringBuilder result = new StringBuilder("*")
            .append(responses.size()).append("\r\n");
        for (String response : responses) {
            result.append(Objects.requireNonNull(response, "response"));
        }
        return result.toString();
    }
}
