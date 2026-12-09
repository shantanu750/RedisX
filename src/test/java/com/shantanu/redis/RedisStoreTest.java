
package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class RedisStoreTest {

    private RedisStore redisStore;

    @BeforeEach
    void setUp() {
        redisStore = new RedisStore();
    }

    // ---------------- BASIC STRING TESTS ----------------

    @Test
    void shouldStoreKeyValuePair() {
        redisStore.set("name", "Shantanu");

        assertEquals("Shantanu", redisStore.get("name"));
    }

    @Test
    void shouldRetrieveExistingValue() {
        redisStore.set("city", "Hyderabad");

        String result = redisStore.get("city");

        assertEquals("Hyderabad", result);
    }

    @Test
    void shouldReturnNullForMissingKey() {
        String result = redisStore.get("unknown");

        assertNull(result);
    }

    @Test
    void shouldDeleteExistingKey() {
        redisStore.set("name", "Shantanu");

        boolean result = redisStore.delete("name");

        assertTrue(result);
        assertNull(redisStore.get("name"));
    }

    @Test
    void shouldReturnFalseWhenDeletingMissingKey() {
        boolean result = redisStore.delete("unknown");

        assertFalse(result);
    }

    @Test
    void shouldOverwriteExistingValue() {
        redisStore.set("language", "Python");
        redisStore.set("language", "Java");

        assertEquals("Java", redisStore.get("language"));
    }

    @Test
    void shouldStoreMultipleIndependentKeys() {
        redisStore.set("city", "Hyderabad");
        redisStore.set("country", "India");

        assertEquals("Hyderabad", redisStore.get("city"));
        assertEquals("India", redisStore.get("country"));
    }

    // ---------------- CONCURRENCY TEST ----------------

    @Test
    void shouldHandleConcurrentWritesAndReads() throws Exception {

        int numberOfThreads = 8;
        int keysPerThread = 500;

        ExecutorService executor =
                Executors.newFixedThreadPool(numberOfThreads);

        List<Future<?>> futures = new ArrayList<>();

        try {

            for (int threadNumber = 0;
                 threadNumber < numberOfThreads;
                 threadNumber++) {

                final int currentThread = threadNumber;

                Future<?> future = executor.submit(() -> {

                    for (int i = 0; i < keysPerThread; i++) {

                        String key =
                                "thread-" + currentThread + "-key-" + i;

                        String value =
                                "value-" + currentThread + "-" + i;

                        redisStore.set(key, value);

                        String actualValue = redisStore.get(key);

                        if (!value.equals(actualValue)) {
                            throw new AssertionError(
                                    "Incorrect value for key: " + key
                            );
                        }
                    }
                });

                futures.add(future);
            }

            // Wait for all threads to finish.
            for (Future<?> future : futures) {
                future.get();
            }

            // Verify all 4,000 stored values.
            for (int threadNumber = 0;
                 threadNumber < numberOfThreads;
                 threadNumber++) {

                for (int i = 0; i < keysPerThread; i++) {

                    String key =
                            "thread-" + threadNumber + "-key-" + i;

                    String expectedValue =
                            "value-" + threadNumber + "-" + i;

                    assertEquals(expectedValue, redisStore.get(key));
                }
            }

        } finally {
            executor.shutdownNow();
        }
    }

    // ---------------- KEYS PATTERN TEST ----------------

    @Test
    void shouldSupportNegatedCharacterClassInKeysPattern() {
        redisStore.set("apple", "fruit");
        redisStore.set("banana", "fruit");
        redisStore.set("cherry", "fruit");

        assertEquals(
                List.of("banana", "cherry"),
                redisStore.keys("[^a]*")
        );
    }

    // ---------------- SORTED SET TESTS ----------------

    @Test
    void shouldSortMembersByScoreAndThenByMemberName() {

        redisStore.sortedSetAdd(
                "scores",
                Map.of(
                        "beta", 5.0,
                        "alpha", 5.0,
                        "gamma", 1.0
                )
        );

        assertEquals(
                List.of("gamma", "alpha", "beta"),
                redisStore.sortedSetRange("scores", 0, -1)
        );
    }

    @Test
    void shouldUpdateExistingSortedSetMemberScore() {

        redisStore.sortedSetAdd(
                "scores",
                Map.of(
                        "alpha", 10.0,
                        "beta", 20.0
                )
        );

        // Updating an existing member should not increase the member count.
        assertEquals(
                0,
                redisStore.sortedSetAdd(
                        "scores",
                        Map.of("alpha", 5.0)
                )
        );

        assertEquals(
                List.of("alpha", "beta"),
                redisStore.sortedSetRange("scores", 0, -1)
        );
    }

    @Test
    void shouldPersistAndReloadSortedSet(@TempDir Path tempDir) {

        Path dumpPath = tempDir.resolve("redisx-dump.json");

        RedisStore originalStore = new RedisStore(dumpPath);

        originalStore.sortedSetAdd(
                "scores",
                Map.of(
                        "beta", 20.0,
                        "alpha", 10.0,
                        "gamma", 30.0
                )
        );

        // Simulate restarting RedisX by creating another store
        // using the same persistence file.
        RedisStore restartedStore = new RedisStore(dumpPath);

        assertEquals(
                List.of("alpha", "beta", "gamma"),
                restartedStore.sortedSetRange("scores", 0, -1)
        );
    }

    // ---------------- SORTED SET VALIDATION TESTS ----------------

    @Test
    void sortedSetShouldRejectNonFiniteScores() {

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd(
                        "scores",
                        Map.of("nan", Double.NaN)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd(
                        "scores",
                        Map.of("infinity", Double.POSITIVE_INFINITY)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd(
                        "scores",
                        Map.of("negative-infinity", Double.NEGATIVE_INFINITY)
                )
        );
    }

    @Test
    void sortedSetShouldRejectNullMemberAndNullScore() {

        Map<String, Double> nullMember = new LinkedHashMap<>();
        nullMember.put(null, 10.0);

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd("scores", nullMember)
        );

        Map<String, Double> nullScore = new LinkedHashMap<>();
        nullScore.put("member", null);

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd("scores", nullScore)
        );
    }

    @Test
    void sortedSetShouldRejectNullAndEmptyInput() {

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd("scores", null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd("scores", Map.of())
        );
    }

    @Test
    void invalidSortedSetInputShouldNotPartiallyModifyExistingData() {

        redisStore.sortedSetAdd(
                "scores",
                Map.of("existing", 10.0)
        );

        Map<String, Double> invalidEntries = new LinkedHashMap<>();
        invalidEntries.put("new-member", 20.0);
        invalidEntries.put("invalid-member", Double.NaN);

        assertThrows(
                IllegalArgumentException.class,
                () -> redisStore.sortedSetAdd("scores", invalidEntries)
        );

        assertEquals(
                List.of("existing"),
                redisStore.sortedSetRange("scores", 0, -1)
        );
    }
}
