package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RedisStorePersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void deletedKeyMustNotReturnAfterRestart() {
        Path dumpFile = tempDir.resolve("redisx-del-test.json");
        RedisStore store = new RedisStore(dumpFile);

        store.set("keep", "hello");
        store.set("delete", "remove-me");

        assertTrue(store.delete("delete"));
        assertFalse(store.exists("delete"));

        RedisStore restartedStore = new RedisStore(dumpFile);

        assertEquals("hello", restartedStore.get("keep"));
        assertNull(restartedStore.get("delete"));
    }

    @Test
    void flushDbMustRemainEffectiveAfterRestart() {
        Path dumpFile = tempDir.resolve("redisx-flush-test.json");
        RedisStore store = new RedisStore(dumpFile);

        store.set("stringKey", "value");
        store.listPush("listKey", false, List.of("item"));
        store.hashSet("hashKey", Map.of("field", "value"));
        store.setAdd("setKey", Set.of("member"));
        store.sortedSetAdd("zsetKey", Map.of("member", 10.0));

        assertEquals(5, store.size());

        store.clear();

        assertEquals(0, store.size());

        RedisStore restartedStore = new RedisStore(dumpFile);

        assertEquals(0, restartedStore.size());
        assertNull(restartedStore.get("stringKey"));
        assertFalse(restartedStore.exists("listKey"));
        assertFalse(restartedStore.exists("hashKey"));
        assertFalse(restartedStore.exists("setKey"));
        assertFalse(restartedStore.exists("zsetKey"));
    }

    @Test
    void corruptSnapshotMustBeBackedUpAndStartEmpty() throws IOException {
        Path dumpFile = tempDir.resolve("redisx-corrupt-test.json");

        Files.writeString(dumpFile, "{ invalid json content");

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertBackupExists(dumpFile);
    }

    @Test
    void unsupportedFormatVersionMustBeBackedUpAndStartEmpty()
            throws IOException {
        Path dumpFile = tempDir.resolve("redisx-version-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 99,
              "keys": {}
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertBackupExists(dumpFile);
    }

    @Test
    void nullKeysMapMustBeRejected() throws IOException {
        Path dumpFile = tempDir.resolve("redisx-null-keys-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": null
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertBackupExists(dumpFile);
    }

    @Test
    void invalidRecordMustNotLeavePartiallyLoadedData()
            throws IOException {
        Path dumpFile = tempDir.resolve("redisx-partial-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": {
                "validKey": {
                  "type": "string",
                  "value": "must-not-remain",
                  "expiresAtMillis": 0
                },
                "invalidKey": null
              }
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertNull(store.get("validKey"));
        assertBackupExists(dumpFile);
    }

    @Test
    void unsupportedDataTypeMustBeRejected() throws IOException {
        Path dumpFile = tempDir.resolve("redisx-type-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": {
                "key": {
                  "type": "unknown",
                  "value": "value",
                  "expiresAtMillis": 0
                }
              }
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertBackupExists(dumpFile);
    }

    @Test
    void invalidStringValueShapeMustBeRejected() throws IOException {
        Path dumpFile = tempDir.resolve("redisx-value-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": {
                "key": {
                  "type": "string",
                  "value": ["not", "a", "string"],
                  "expiresAtMillis": 0
                }
              }
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertBackupExists(dumpFile);
    }

    @Test
    void negativeExpiryTimestampMustBeRejected() throws IOException {
        Path dumpFile = tempDir.resolve("redisx-expiry-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": {
                "key": {
                  "type": "string",
                  "value": "value",
                  "expiresAtMillis": -1
                }
              }
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(0, store.size());
        assertBackupExists(dumpFile);
    }

    @Test
    void expiredKeysMustBeDiscardedAndValidKeysMustSurviveRestart()
            throws IOException {
        Path dumpFile = tempDir.resolve("redisx-expired-recovery-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": {
                "expiredKey": {
                  "type": "string",
                  "value": "expired",
                  "expiresAtMillis": 1
                },
                "permanentKey": {
                  "type": "string",
                  "value": "keep-me",
                  "expiresAtMillis": 0
                }
              }
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(1, store.size());
        assertNull(store.get("expiredKey"));
        assertEquals("keep-me", store.get("permanentKey"));
        assertFalse(hasCorruptBackup(dumpFile));

        // size() purges expired entries and persists the cleaned keyspace.
        RedisStore restartedStore = new RedisStore(dumpFile);

        assertEquals(1, restartedStore.size());
        assertNull(restartedStore.get("expiredKey"));
        assertEquals("keep-me", restartedStore.get("permanentKey"));
    }

    @Test
    void allSupportedDataTypesMustSurviveRestart() {
        Path dumpFile = tempDir.resolve("redisx-all-types-test.json");

        RedisStore store = new RedisStore(dumpFile);

        store.set("stringKey", "hello");
        store.listPush("listKey", false, List.of("first", "second"));
        store.hashSet(
            "hashKey",
            Map.of("name", "RedisX", "language", "Java")
        );
        store.setAdd("setKey", Set.of("red", "blue"));
        store.sortedSetAdd(
            "zsetKey",
            Map.of("second", 2.0, "first", 1.0)
        );

        RedisStore restartedStore = new RedisStore(dumpFile);

        assertEquals("hello", restartedStore.get("stringKey"));
        assertEquals(
            List.of("first", "second"),
            restartedStore.listRange("listKey", 0, -1)
        );
        assertEquals(
            Map.of("name", "RedisX", "language", "Java"),
            restartedStore.hashGetAll("hashKey")
        );
        assertEquals(
            Set.of("red", "blue"),
            restartedStore.setMembers("setKey")
        );
        assertEquals(
            List.of("first", "second"),
            restartedStore.sortedSetRange("zsetKey", 0, -1)
        );
        assertEquals(5, restartedStore.size());
    }

    @Test
    void validEmptyStructuresMustSurviveRestart() throws IOException {
        Path dumpFile = tempDir.resolve("redisx-empty-structures-test.json");

        Files.writeString(
            dumpFile,
            """
            {
              "formatVersion": 1,
              "keys": {
                "emptyList": {
                  "type": "list",
                  "value": [],
                  "expiresAtMillis": 0
                },
                "emptySet": {
                  "type": "set",
                  "value": [],
                  "expiresAtMillis": 0
                },
                "emptyHash": {
                  "type": "hash",
                  "value": {},
                  "expiresAtMillis": 0
                },
                "emptySortedSet": {
                  "type": "zset",
                  "value": {},
                  "expiresAtMillis": 0
                }
              }
            }
            """
        );

        RedisStore store = new RedisStore(dumpFile);

        assertEquals(4, store.size());
        assertEquals(List.of(), store.listRange("emptyList", 0, -1));
        assertEquals(Set.of(), store.setMembers("emptySet"));
        assertEquals(Map.of(), store.hashGetAll("emptyHash"));
        assertEquals(
            List.of(),
            store.sortedSetRange("emptySortedSet", 0, -1)
        );
        assertFalse(hasCorruptBackup(dumpFile));

        RedisStore restartedStore = new RedisStore(dumpFile);

        assertEquals(4, restartedStore.size());
        assertEquals("list", restartedStore.typeOf("emptyList"));
        assertEquals("set", restartedStore.typeOf("emptySet"));
        assertEquals("hash", restartedStore.typeOf("emptyHash"));
        assertEquals("zset", restartedStore.typeOf("emptySortedSet"));
    }

    private void assertBackupExists(Path dumpFile) throws IOException {
        assertFalse(
            Files.exists(dumpFile),
            "The invalid original snapshot should be moved"
        );

        assertTrue(
            hasCorruptBackup(dumpFile),
            "A corrupt snapshot backup should exist"
        );
    }

    private boolean hasCorruptBackup(Path dumpFile) throws IOException {
        try (var files = Files.list(tempDir)) {
            return files.anyMatch(path ->
                path.getFileName().toString().startsWith(
                    dumpFile.getFileName() + ".corrupt-"
                )
            );
        }
    }
}
