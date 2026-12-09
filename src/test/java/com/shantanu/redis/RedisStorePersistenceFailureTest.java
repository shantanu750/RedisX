package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RedisStorePersistenceFailureTest {

    @TempDir
    Path tempDir;

    @Test
    void failedSnapshotDirectoryCreationMustRollBackMemoryMutation() throws IOException {
        Path parentIsAFile = tempDir.resolve("not-a-directory");
        Files.writeString(parentIsAFile, "blocker");
        RedisStore store = new RedisStore(parentIsAFile.resolve("dump.json"));

        assertThrows(IllegalStateException.class,
            () -> store.set("new-key", "new-value"));

        assertNull(store.get("new-key"));
        assertEquals(0, store.size());
    }

    @Test
    void failedSnapshotReplacementMustRestoreLastPersistedStateAndCleanTempFile()
            throws IOException {
        Path dumpPath = tempDir.resolve("redisx.json");
        RedisStore store = new RedisStore(dumpPath);
        store.set("stable-key", "saved-value");

        Files.delete(dumpPath);
        Files.createDirectory(dumpPath);

        assertThrows(IllegalStateException.class,
            () -> store.set("new-key", "unsaved-value"));

        assertEquals("saved-value", store.get("stable-key"));
        assertNull(store.get("new-key"));

        try (Stream<Path> files = Files.list(tempDir)) {
            List<Path> remaining = files.toList();
            assertEquals(1, remaining.size());
            assertEquals(dumpPath, remaining.get(0));
            assertFalse(Files.isRegularFile(dumpPath));
        }
    }
}
