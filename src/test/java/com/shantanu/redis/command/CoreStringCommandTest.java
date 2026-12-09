
package com.shantanu.redis.command;

import com.shantanu.redis.RedisStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoreStringCommandTest {

    private CommandExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new CommandExecutor(new RedisStore());
    }

    @Test
    void typeReturnsCorrectTypeAndNoneForMissingKey() {
        executor.execute(new String[]{"SET", "name", "Shantanu"});

        assertEquals("+string\r\n",
            executor.execute(new String[]{"TYPE", "name"}));

        assertEquals("+none\r\n",
            executor.execute(new String[]{"TYPE", "missing"}));
    }

    @Test
    void strlenReturnsUtf8ByteLengthAndZeroForMissingKey() {
        executor.execute(new String[]{"SET", "city", "Hyderabad"});

        assertEquals(":9\r\n",
            executor.execute(new String[]{"STRLEN", "city"}));

        assertEquals(":0\r\n",
            executor.execute(new String[]{"STRLEN", "missing"}));

        executor.execute(new String[]{"SET", "unicode", "é"});

        assertEquals(":2\r\n",
            executor.execute(new String[]{"STRLEN", "unicode"}));
    }

    @Test
    void appendUpdatesExistingValueAndCreatesMissingKey() {
        executor.execute(new String[]{"SET", "city", "Hyd"});

        assertEquals(":9\r\n",
            executor.execute(new String[]{"APPEND", "city", "erabad"}));

        assertEquals("$9\r\nHyderabad\r\n",
            executor.execute(new String[]{"GET", "city"}));

        assertEquals(":5\r\n",
            executor.execute(new String[]{"APPEND", "newkey", "Hello"}));

        assertEquals("$5\r\nHello\r\n",
            executor.execute(new String[]{"GET", "newkey"}));
    }

    @Test
    void incrementAndDecrementWorkForExistingAndMissingKeys() {
        assertEquals(":1\r\n",
            executor.execute(new String[]{"INCR", "counter"}));

        assertEquals(":2\r\n",
            executor.execute(new String[]{"INCR", "counter"}));

        assertEquals(":1\r\n",
            executor.execute(new String[]{"DECR", "counter"}));

        assertEquals("$1\r\n1\r\n",
            executor.execute(new String[]{"GET", "counter"}));

        assertEquals(":-1\r\n",
            executor.execute(new String[]{"DECR", "negative"}));
    }

    @Test
    void integerCommandsRejectInvalidValuesAndOverflow() {
        executor.execute(new String[]{"SET", "invalid", "hello"});

        assertTrue(executor.execute(
            new String[]{"INCR", "invalid"}).startsWith("-ERR "));

        executor.execute(new String[]{
            "SET", "maximum", "9223372036854775807"
        });

        assertTrue(executor.execute(
            new String[]{"INCR", "maximum"}).startsWith("-ERR "));

        executor.execute(new String[]{
            "SET", "minimum", "-9223372036854775808"
        });

        assertTrue(executor.execute(
            new String[]{"DECR", "minimum"}).startsWith("-ERR "));
    }

    @Test
    void failedIntegerOperationsDoNotModifyStoredValues() {

        executor.execute(new String[]{"SET", "invalid", "hello"});

        executor.execute(new String[]{
            "SET", "maximum", "9223372036854775807"
        });

        executor.execute(new String[]{
            "SET", "minimum", "-9223372036854775808"
        });

        // Invalid integer must not change the original value
        assertTrue(executor.execute(
            new String[]{"INCR", "invalid"}
        ).startsWith("-ERR "));

        assertEquals("$5\r\nhello\r\n",
            executor.execute(new String[]{"GET", "invalid"}));

        // INCR overflow must not change Long.MAX_VALUE
        assertTrue(executor.execute(
            new String[]{"INCR", "maximum"}
        ).startsWith("-ERR "));

        assertEquals("$19\r\n9223372036854775807\r\n",
            executor.execute(new String[]{"GET", "maximum"}));

        // DECR underflow must not change Long.MIN_VALUE
        assertTrue(executor.execute(
            new String[]{"DECR", "minimum"}
        ).startsWith("-ERR "));

        assertEquals("$20\r\n-9223372036854775808\r\n",
            executor.execute(new String[]{"GET", "minimum"}));
    }

    @Test
    void stringCommandsRejectWrongTypes() {
        executor.execute(new String[]{"RPUSH", "items", "Java"});

        assertTrue(executor.execute(
            new String[]{"STRLEN", "items"}).startsWith("-ERR "));

        assertTrue(executor.execute(
            new String[]{"APPEND", "items", "Redis"}).startsWith("-ERR "));

        assertTrue(executor.execute(
            new String[]{"INCR", "items"}).startsWith("-ERR "));
    }

    @Test
    void commandsValidateArgumentCounts() {
        assertTrue(executor.execute(
            new String[]{"TYPE"}).startsWith("-ERR "));

        assertTrue(executor.execute(
            new String[]{"STRLEN"}).startsWith("-ERR "));

        assertTrue(executor.execute(
            new String[]{"APPEND", "key"}).startsWith("-ERR "));

        assertTrue(executor.execute(
            new String[]{"INCR", "key", "extra"}).startsWith("-ERR "));

        assertTrue(executor.execute(
            new String[]{"DECR", "key", "extra"}).startsWith("-ERR "));
    }

    @Test
    void appendIncrementAndDecrementPreserveExistingTTL() {

        // APPEND must preserve TTL
        executor.execute(
            new String[]{"SET", "append_ttl", "Hello", "EX", "60"}
        );

        executor.execute(
            new String[]{"APPEND", "append_ttl", " World"}
        );

        long appendTtl = getTtl("append_ttl");

        assertTrue(
            appendTtl > 0 && appendTtl <= 60,
            "APPEND should preserve the existing TTL"
        );

        // INCR must preserve TTL
        executor.execute(
            new String[]{"SET", "incr_ttl", "10", "EX", "60"}
        );

        executor.execute(
            new String[]{"INCR", "incr_ttl"}
        );

        long incrTtl = getTtl("incr_ttl");

        assertTrue(
            incrTtl > 0 && incrTtl <= 60,
            "INCR should preserve the existing TTL"
        );

        // DECR must preserve TTL
        executor.execute(
            new String[]{"SET", "decr_ttl", "10", "EX", "60"}
        );

        executor.execute(
            new String[]{"DECR", "decr_ttl"}
        );

        long decrTtl = getTtl("decr_ttl");

        assertTrue(
            decrTtl > 0 && decrTtl <= 60,
            "DECR should preserve the existing TTL"
        );
    }

    private long getTtl(String key) {
        String response = executor.execute(
            new String[]{"TTL", key}
        );

        return Long.parseLong(
            response.substring(1).trim()
        );
    }
}
