package com.shantanu.redis.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.shantanu.redis.RedisStore;

class CommandExecutorTest {

    private CommandExecutor executor;

    @BeforeEach
    void setUp() {
        RedisStore store = new RedisStore();
        executor = new CommandExecutor(store);
    }

    // -------------------- STRING COMMAND TESTS --------------------

    @Test
    void testGetSet() {
        assertEquals(
            "$-1\r\n",
            executor.execute(new String[]{"GETSET", "city", "Hyderabad"})
        );

        assertEquals(
            "$9\r\nHyderabad\r\n",
            executor.execute(new String[]{"GET", "city"})
        );

        assertEquals(
            "$9\r\nHyderabad\r\n",
            executor.execute(new String[]{"GETSET", "city", "Mumbai"})
        );

        assertEquals(
            "$6\r\nMumbai\r\n",
            executor.execute(new String[]{"GET", "city"})
        );
    }

    @Test
    void testMultiSetAndMultiGet() {
        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "MSET",
                "name", "Shantanu",
                "city", "Hyderabad",
                "language", "Java"
            })
        );

        assertEquals(
            "*3\r\n"
                + "$8\r\nShantanu\r\n"
                + "$9\r\nHyderabad\r\n"
                + "$4\r\nJava\r\n",
            executor.execute(new String[]{
                "MGET", "name", "city", "language"
            })
        );
    }

    @Test
    void testTypeAndStrlen() {
        executor.execute(new String[]{"SET", "name", "Shantanu"});

        assertEquals(
            "+string\r\n",
            executor.execute(new String[]{"TYPE", "name"})
        );

        assertEquals(
            ":8\r\n",
            executor.execute(new String[]{"STRLEN", "name"})
        );

        assertEquals(
            "+none\r\n",
            executor.execute(new String[]{"TYPE", "missing"})
        );

        assertEquals(
            ":0\r\n",
            executor.execute(new String[]{"STRLEN", "missing"})
        );
    }

    @Test
    void testAppend() {
        executor.execute(new String[]{"SET", "message", "Hello"});

        assertEquals(
            ":11\r\n",
            executor.execute(new String[]{
                "APPEND", "message", " World"
            })
        );

        assertEquals(
            "$11\r\nHello World\r\n",
            executor.execute(new String[]{"GET", "message"})
        );
    }

    @Test
    void testIncrementAndDecrement() {
        assertEquals(
            ":1\r\n",
            executor.execute(new String[]{"INCR", "counter"})
        );

        assertEquals(
            ":2\r\n",
            executor.execute(new String[]{"INCR", "counter"})
        );

        assertEquals(
            ":1\r\n",
            executor.execute(new String[]{"DECR", "counter"})
        );

        assertEquals(
            "$1\r\n1\r\n",
            executor.execute(new String[]{"GET", "counter"})
        );
    }

    // -------------------- KEY COMMAND TESTS --------------------

    @Test
    void testRename() {
        executor.execute(new String[]{"SET", "oldkey", "RedisX"});

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "RENAME", "oldkey", "newkey"
            })
        );

        assertEquals(
            "$-1\r\n",
            executor.execute(new String[]{"GET", "oldkey"})
        );

        assertEquals(
            "$6\r\nRedisX\r\n",
            executor.execute(new String[]{"GET", "newkey"})
        );
    }

    @Test
    void testRenameNx() {
        executor.execute(new String[]{"SET", "source", "One"});
        executor.execute(new String[]{"SET", "destination", "Two"});

        assertEquals(
            ":0\r\n",
            executor.execute(new String[]{
                "RENAMENX", "source", "destination"
            })
        );

        assertEquals(
            "$3\r\nOne\r\n",
            executor.execute(new String[]{"GET", "source"})
        );

        assertEquals(
            "$3\r\nTwo\r\n",
            executor.execute(new String[]{"GET", "destination"})
        );
    }

    @Test
    void testKeys() {
        executor.execute(new String[]{"SET", "user:1", "A"});
        executor.execute(new String[]{"SET", "user:2", "B"});
        executor.execute(new String[]{"SET", "product:1", "C"});

        assertEquals(
            "*2\r\n"
                + "$6\r\nuser:1\r\n"
                + "$6\r\nuser:2\r\n",
            executor.execute(new String[]{"KEYS", "user:*"})
        );
    }

    // -------------------- LIST COMMAND TEST --------------------

    @Test
    void testListLength() {
        executor.execute(new String[]{
            "RPUSH", "fruits", "Apple", "Banana"
        });

        assertEquals(
            ":2\r\n",
            executor.execute(new String[]{"LLEN", "fruits"})
        );

        assertEquals(
            ":0\r\n",
            executor.execute(new String[]{"LLEN", "missing"})
        );
    }
}