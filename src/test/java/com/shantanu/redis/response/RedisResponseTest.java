package com.shantanu.redis.response;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class RedisResponseTest {

    @Test
    void shouldEncodeSimpleString() {
        assertEquals("+OK\r\n", RedisResponse.simpleString("OK"));
    }

    @Test
    void shouldEncodeError() {
        assertEquals("-ERR something went wrong\r\n",
                RedisResponse.error("something went wrong"));
    }

    @Test
    void shouldEncodeInteger() {
        assertEquals(":100\r\n", RedisResponse.integer(100));
    }

    @Test
    void shouldEncodeNullBulkString() {
        assertEquals("$-1\r\n", RedisResponse.nullBulkString());
        assertEquals("$-1\r\n", RedisResponse.bulkString(null));
    }

    @Test
    void shouldCalculateUtf8ByteLength() {
        assertEquals("$5\r\ncafé\r\n", RedisResponse.bulkString("café"));
    }

    @Test
    void shouldEncodeEmptyBulkString() {
        assertEquals("$0\r\n\r\n", RedisResponse.bulkString(""));
    }

    @Test
    void shouldEncodeArrayWithNullElements() {
        List<String> values = Arrays.asList("Java", null, "RedisX");

        assertEquals(
                "*3\r\n$4\r\nJava\r\n$-1\r\n$6\r\nRedisX\r\n",
                RedisResponse.array(values)
        );
    }

    @Test
    void shouldEncodeEmptyArray() {
        assertEquals("*0\r\n", RedisResponse.array(List.of()));
    }

    @Test
    void shouldAllowLineBreaksInsideBulkStrings() {
        assertEquals("$7\r\nhello\r\n\r\n",
                RedisResponse.bulkString("hello\r\n"));
    }

    @Test
    void shouldRejectLineBreaksInSimpleStrings() {
        assertThrows(IllegalArgumentException.class,
                () -> RedisResponse.simpleString("OK\r\nINJECTED"));
    }

    @Test
    void shouldRejectLineBreaksInErrors() {
        assertThrows(IllegalArgumentException.class,
                () -> RedisResponse.error("error\r\nINJECTED"));
    }

    @Test
    void shouldRejectNullArrayCollection() {
        assertThrows(NullPointerException.class,
                () -> RedisResponse.array(null));
    }
}