package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class RedisStoreConcurrencyTest {

    @Test
    void concurrentIncrementsMustNotLoseUpdates() throws Exception {
        RedisStore store = new RedisStore();

        int workerCount = 12;
        int incrementsPerWorker = 300;
        int expectedValue = workerCount * incrementsPerWorker;

        runConcurrently(workerCount, worker -> {
            for (int i = 0; i < incrementsPerWorker; i++) {
                store.increment("shared-counter");
            }
        });

        assertEquals(Integer.toString(expectedValue), store.get("shared-counter"));
    }

    @Test
    void concurrentIndependentKeyWritesMustRemainIsolated() throws Exception {
        RedisStore store = new RedisStore();

        int workerCount = 12;
        int writesPerWorker = 100;

        runConcurrently(workerCount, worker -> {
            String key = "worker-" + worker;
            for (int i = 0; i < writesPerWorker; i++) {
                store.set(key, "value-" + i);
            }
        });

        assertEquals(workerCount, store.size());

        for (int worker = 0; worker < workerCount; worker++) {
            assertEquals(
                "value-" + (writesPerWorker - 1),
                store.get("worker-" + worker),
                "Unexpected final value for worker " + worker
            );
        }
    }

    private void runConcurrently(int workerCount, WorkerTask task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int worker = 0; worker < workerCount; worker++) {
                int workerId = worker;
                futures.add(executor.submit(() -> {
                    ready.countDown();

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                            "Timed out waiting for concurrent test start"
                        );
                    }

                    task.run(workerId);
                    return null;
                }));
            }

            assertTrue(
                ready.await(10, TimeUnit.SECONDS),
                "Workers did not become ready in time"
            );
            start.countDown();

            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(
                executor.awaitTermination(10, TimeUnit.SECONDS),
                "Executor did not terminate"
            );
        }
    }

    @FunctionalInterface
    private interface WorkerTask {
        void run(int workerId) throws Exception;
    }
}
