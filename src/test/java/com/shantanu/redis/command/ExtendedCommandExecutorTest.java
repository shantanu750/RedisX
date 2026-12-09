
package com.shantanu.redis.command;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.shantanu.redis.RedisStore;

class ExtendedCommandExecutorTest {

    private final RedisStore store = new RedisStore();
    private final CommandExecutor e = new CommandExecutor(store);

    // ---------------- LIST TESTS ----------------

    @Test
    void supportsLists() {
        assertEquals(
                ":2\r\n",
                e.execute(new String[]{"RPUSH", "q", "a", "b"})
        );

        assertEquals(
                "*2\r\n$1\r\na\r\n$1\r\nb\r\n",
                e.execute(new String[]{"LRANGE", "q", "0", "-1"})
        );
    }

    // ---------------- HASH TESTS ----------------

    @Test
    void supportsHashes() {
        assertEquals(
                ":1\r\n",
                e.execute(new String[]{"HSET", "h", "name", "Ada"})
        );

        assertEquals(
                "$3\r\nAda\r\n",
                e.execute(new String[]{"HGET", "h", "name"})
        );
    }

    // ---------------- SET TESTS ----------------

    @Test
    void supportsSets() {
        assertEquals(
                ":2\r\n",
                e.execute(new String[]{"SADD", "s", "a", "b", "a"})
        );

        assertEquals(
                ":1\r\n",
                e.execute(new String[]{"SREM", "s", "a"})
        );
    }

    @Test
    void scardReturnsCorrectMemberCount() {
        e.execute(new String[]{"SADD", "scard1", "Java", "Python", "React"});
        assertEquals(":3\r\n", e.execute(new String[]{"SCARD", "scard1"}));
    }

    @Test
    void scardReturnsZeroForMissingKey() {
        assertEquals(":0\r\n", e.execute(new String[]{"SCARD", "missingScard"}));
    }

    @Test
    void scardDoesNotCountDuplicateMembers() {
        e.execute(new String[]{"SADD", "scard2", "Java", "Python"});
        e.execute(new String[]{"SADD", "scard2", "Java"});
        assertEquals(":2\r\n", e.execute(new String[]{"SCARD", "scard2"}));
    }

    @Test
    void scardReflectsRemovedMembers() {
        e.execute(new String[]{"SADD", "scard3", "Java", "Python", "React"});
        e.execute(new String[]{"SREM", "scard3", "Python"});
        assertEquals(":2\r\n", e.execute(new String[]{"SCARD", "scard3"}));
    }

    @Test
    void scardRejectsWrongDataType() {
        e.execute(new String[]{"SET", "scardString", "hello"});
        assertTrue(e.execute(new String[]{"SCARD", "scardString"}).startsWith("-"));
    }

    @Test
    void scardRejectsWrongNumberOfArguments() {
        assertTrue(e.execute(new String[]{"SCARD"}).startsWith("-"));
        assertTrue(e.execute(new String[]{"SCARD", "s", "extra"}).startsWith("-"));
    }

    // ---------------- SORTED SET TESTS ----------------

    @Test
    void supportsSortedSets() {
        assertEquals(
                ":2\r\n",
                e.execute(new String[]{"ZADD", "z", "2", "b", "1", "a"})
        );

        assertEquals(
                "*2\r\n$1\r\na\r\n$1\r\nb\r\n",
                e.execute(new String[]{"ZRANGE", "z", "0", "-1"})
        );
    }

    @Test
    void zcardReturnsCorrectMemberCount() {
        e.execute(new String[]{"ZADD", "zcard1", "1", "a", "2", "b"});
        assertEquals(":2\r\n", e.execute(new String[]{"ZCARD", "zcard1"}));
    }

    @Test
    void zcardReturnsZeroForMissingKey() {
        assertEquals(":0\r\n", e.execute(new String[]{"ZCARD", "missingZcard"}));
    }

    @Test
    void zcardDoesNotCountUpdatedMemberTwice() {
        e.execute(new String[]{"ZADD", "zcard2", "1", "a", "2", "b"});
        e.execute(new String[]{"ZADD", "zcard2", "5", "a"});
        assertEquals(":2\r\n", e.execute(new String[]{"ZCARD", "zcard2"}));
    }

    @Test
    void zcardRejectsWrongNumberOfArguments() {
        assertTrue(e.execute(new String[]{"ZCARD"}).startsWith("-"));
        assertTrue(e.execute(new String[]{"ZCARD", "z", "extra"}).startsWith("-"));
    }

    @Test
    void zcardRejectsWrongDataType() {
        e.execute(new String[]{"SET", "zcardString", "hello"});
        assertTrue(e.execute(new String[]{"ZCARD", "zcardString"}).startsWith("-"));
    }


    // ---------------- ADDITIONAL SORTED SET TESTS ----------------

    @Test
    void zrangeOrdersEqualScoresAlphabetically() {
        e.execute(new String[]{
                "ZADD", "equalScores",
                "5", "Charlie",
                "5", "Alice",
                "5", "Bob"
        });

        assertEquals(
                "*3\r\n$5\r\nAlice\r\n$3\r\nBob\r\n$7\r\nCharlie\r\n",
                e.execute(new String[]{"ZRANGE", "equalScores", "0", "-1"})
        );
    }

    @Test
    void zaddUpdatingScoreChangesRangePosition() {
        e.execute(new String[]{
                "ZADD", "updateScore",
                "1", "Alice",
                "2", "Bob"
        });

        e.execute(new String[]{"ZADD", "updateScore", "3", "Alice"});

        assertEquals(
                "*2\r\n$3\r\nBob\r\n$5\r\nAlice\r\n",
                e.execute(new String[]{"ZRANGE", "updateScore", "0", "-1"})
        );
    }

    @Test
    void zrangeHandlesNegativeIndexes() {
        e.execute(new String[]{
                "ZADD", "negativeRange",
                "1", "A",
                "2", "B",
                "3", "C"
        });

        assertEquals(
                "*2\r\n$1\r\nB\r\n$1\r\nC\r\n",
                e.execute(new String[]{"ZRANGE", "negativeRange", "-2", "-1"})
        );
    }

    @Test
    void zrangeReturnsEmptyForOutOfRangeIndexes() {
        e.execute(new String[]{"ZADD", "outsideRange", "1", "A"});

        assertEquals(
                "*0\r\n",
                e.execute(new String[]{"ZRANGE", "outsideRange", "5", "10"})
        );

        assertEquals(
                "*0\r\n",
                e.execute(new String[]{"ZRANGE", "outsideRange", "0", "-5"})
        );
    }

    @Test
    void zrangeReturnsEmptyForMissingKey() {
        assertEquals(
                "*0\r\n",
                e.execute(new String[]{"ZRANGE", "missingSortedSet", "0", "-1"})
        );
    }

    @Test
    void zrangeHandlesExtremeIntegerIndexes() {
        e.execute(new String[]{
                "ZADD", "extremeRange",
                "1", "A",
                "2", "B"
        });

        assertEquals(
                "*0\r\n",
                e.execute(new String[]{
                        "ZRANGE", "extremeRange",
                        "-2147483648", "-2147483648"
                })
        );
    }

    // ---------------- DEL TESTS ----------------

    @Test
    void delSupportsMultipleKeysAndMissingKeys() {
        e.execute(new String[]{"SET", "delA", "one"});
        e.execute(new String[]{"SET", "delB", "two"});

        assertEquals(
                ":2\r\n",
                e.execute(new String[]{"DEL", "delA", "delB", "missing"})
        );

        assertEquals(
                ":0\r\n",
                e.execute(new String[]{"DEL", "delA", "delB"})
        );
    }

    @Test
    void delCountsDuplicateKeyOnlyOnce() {
        e.execute(new String[]{"SET", "duplicateKey", "value"});

        assertEquals(
                ":1\r\n",
                e.execute(new String[]{"DEL", "duplicateKey", "duplicateKey"})
        );
    }

    // ---------------- FLUSHDB TESTS ----------------

    @Test
    void flushDbClearsAllTypes() {
        e.execute(new String[]{"SET", "stringKey", "value"});
        e.execute(new String[]{"RPUSH", "listKey", "item"});
        e.execute(new String[]{"HSET", "hashKey", "field", "value"});
        e.execute(new String[]{"SADD", "setKey", "member"});
        e.execute(new String[]{"ZADD", "zsetKey", "10", "member"});

        assertEquals(
                "+OK\r\n",
                e.execute(new String[]{"FLUSHDB"})
        );

        assertEquals(
                ":0\r\n",
                e.execute(new String[]{"DBSIZE"})
        );
    }

    // ---------------- GETSET TEST ----------------

    @Test
    void supportsGetSet() {
        assertEquals(
                "$-1\r\n",
                e.execute(new String[]{"GETSET", "city", "Hyderabad"})
        );

        assertEquals(
                "$9\r\nHyderabad\r\n",
                e.execute(new String[]{"GET", "city"})
        );

        assertEquals(
                "$9\r\nHyderabad\r\n",
                e.execute(new String[]{"GETSET", "city", "Mumbai"})
        );

        assertEquals(
                "$6\r\nMumbai\r\n",
                e.execute(new String[]{"GET", "city"})
        );
    }

    // ---------------- MSET AND MGET TESTS ----------------

    @Test
    void supportsMultiSetAndMultiGet() {
        assertEquals(
                "+OK\r\n",
                e.execute(new String[]{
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
                e.execute(new String[]{
                        "MGET", "name", "city", "language"
                })
        );
    }

    // ---------------- RENAME TEST ----------------

    @Test
    void supportsRename() {
        e.execute(new String[]{"SET", "oldkey", "RedisX"});

        assertEquals(
                "+OK\r\n",
                e.execute(new String[]{"RENAME", "oldkey", "newkey"})
        );

        assertEquals(
                "$-1\r\n",
                e.execute(new String[]{"GET", "oldkey"})
        );

        assertEquals(
                "$6\r\nRedisX\r\n",
                e.execute(new String[]{"GET", "newkey"})
        );
    }

    // ---------------- RENAMENX TEST ----------------

    @Test
    void supportsRenameNx() {
        e.execute(new String[]{"SET", "source", "One"});
        e.execute(new String[]{"SET", "destination", "Two"});

        assertEquals(
                ":0\r\n",
                e.execute(new String[]{"RENAMENX", "source", "destination"})
        );

        assertEquals(
                "$3\r\nOne\r\n",
                e.execute(new String[]{"GET", "source"})
        );

        assertEquals(
                "$3\r\nTwo\r\n",
                e.execute(new String[]{"GET", "destination"})
        );

        assertEquals(
                ":1\r\n",
                e.execute(new String[]{"RENAMENX", "source", "newDestination"})
        );
    }

    // ---------------- KEYS TEST ----------------

    @Test
    void supportsKeysPattern() {
        e.execute(new String[]{"SET", "user:1", "A"});
        e.execute(new String[]{"SET", "user:2", "B"});
        e.execute(new String[]{"SET", "product:1", "C"});

        assertEquals(
                "*2\r\n"
                        + "$6\r\nuser:1\r\n"
                        + "$6\r\nuser:2\r\n",
                e.execute(new String[]{"KEYS", "user:*"})
        );
    }

    // ---------------- WRONG TYPE TESTS ----------------

    @Test
    void wrongTypeCommandsShouldReturnErrorsWithoutChangingStoredValues() {

        String wrongTypeError =
                "-ERR WRONGTYPE Operation against a key holding the wrong kind of value\r\n";

        // Create one key of each supported data type.
        e.execute(new String[]{"SET", "stringKey", "value"});
        e.execute(new String[]{"RPUSH", "listKey", "item"});
        e.execute(new String[]{"HSET", "hashKey", "name", "Ada"});
        e.execute(new String[]{"SADD", "setKey", "member"});
        e.execute(new String[]{"ZADD", "zsetKey", "10", "member"});

        // Try commands that do not match the key's data type.
        assertEquals(
                wrongTypeError,
                e.execute(new String[]{"LPUSH", "stringKey", "item"})
        );

        assertEquals(
                wrongTypeError,
                e.execute(new String[]{"GET", "listKey"})
        );

        assertEquals(
                wrongTypeError,
                e.execute(new String[]{"SADD", "hashKey", "member"})
        );

        assertEquals(
                wrongTypeError,
                e.execute(new String[]{"ZADD", "setKey", "1", "member"})
        );

        assertEquals(
                wrongTypeError,
                e.execute(new String[]{"HGETALL", "zsetKey"})
        );

        // Verify that failed commands did not change the original values.
        assertEquals(
                "$5\r\nvalue\r\n",
                e.execute(new String[]{"GET", "stringKey"})
        );

        assertEquals(
                "*1\r\n$4\r\nitem\r\n",
                e.execute(new String[]{"LRANGE", "listKey", "0", "-1"})
        );

        assertEquals(
                "$3\r\nAda\r\n",
                e.execute(new String[]{"HGET", "hashKey", "name"})
        );

        assertEquals(
                "*1\r\n$6\r\nmember\r\n",
                e.execute(new String[]{"SMEMBERS", "setKey"})
        );

        assertEquals(
                "*1\r\n$6\r\nmember\r\n",
                e.execute(new String[]{"ZRANGE", "zsetKey", "0", "-1"})
        );
    }

    // ---------------- SORTED SET EDGE CASE TESTS ----------------

    @Test
    void zaddRejectsNaNAndInfinityScores() {

        assertTrue(e.execute(
                new String[]{"ZADD", "z", "NaN", "nan"}
        ).startsWith("-ERR "));

        assertTrue(e.execute(
                new String[]{"ZADD", "z", "Infinity", "positive"}
        ).startsWith("-ERR "));

        assertTrue(e.execute(
                new String[]{"ZADD", "z", "-Infinity", "negative"}
        ).startsWith("-ERR "));

        // Verify that no member was inserted.
        assertEquals(
                "*0\r\n",
                e.execute(new String[]{"ZRANGE", "z", "0", "-1"})
        );
    }

    @Test
    void zaddRejectsInvalidScoreWithoutChangingExistingData() {

        e.execute(new String[]{"ZADD", "z", "10", "existing"});

        assertTrue(e.execute(
                new String[]{"ZADD", "z", "20", "new", "NaN", "invalid"}
        ).startsWith("-ERR "));

        // Existing member must remain; invalid command must not add "new".
        assertEquals(
                "*1\r\n$8\r\nexisting\r\n",
                e.execute(new String[]{"ZRANGE", "z", "0", "-1"})
        );
    }

    @Test
    void zaddAcceptsVeryLargeAndVerySmallFiniteScores() {

        assertEquals(
                ":2\r\n",
                e.execute(new String[]{
                        "ZADD", "z",
                        "1.7976931348623157E308", "large",
                        "4.9E-324", "small"
                })
        );

        assertEquals(
                "*2\r\n$5\r\nsmall\r\n$5\r\nlarge\r\n",
                e.execute(new String[]{"ZRANGE", "z", "0", "-1"})
        );
    }

    @Test
    void zaddRejectsMalformedNumericScore() {

        assertTrue(e.execute(
                new String[]{"ZADD", "z", "abc", "member"}
        ).startsWith("-ERR "));

        // Verify that the invalid score did not insert a member.
        assertEquals(
                "*0\r\n",
                e.execute(new String[]{"ZRANGE", "z", "0", "-1"})
        );
    }
}
