
package com.shantanu.redis.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.shantanu.redis.RedisStore;

class TransactionCommandTest {

    private RedisStore store;
    private CommandExecutor executor;

    @BeforeEach
    void setUp() {
        store = new RedisStore();
        executor = new CommandExecutor(store);
    }

    @Test
    void multiQueuesCommandsAndExecReturnsNestedRespReplies() {
        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"SET", "city", "Hyderabad"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"GET", "city"})
        );

        assertEquals(
            "*2\r\n+OK\r\n$9\r\nHyderabad\r\n",
            executor.execute(new String[]{"EXEC"})
        );

        assertEquals("Hyderabad", store.get("city"));
    }

    @Test
    void discardDropsQueuedCommands() {
        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"SET", "discarded", "yes"})
        );

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"DISCARD"})
        );

        assertEquals(null, store.get("discarded"));

        assertEquals(
            "-ERR EXEC without MULTI\r\n",
            executor.execute(new String[]{"EXEC"})
        );
    }

    @Test
    void execOutsideMultiReturnsError() {
        assertEquals(
            "-ERR EXEC without MULTI\r\n",
            executor.execute(new String[]{"EXEC"})
        );
    }

    @Test
    void discardOutsideMultiReturnsError() {
        assertEquals(
            "-ERR DISCARD without MULTI\r\n",
            executor.execute(new String[]{"DISCARD"})
        );
    }

    @Test
    void nestedMultiIsRejectedWithoutDroppingOriginalQueue() {
        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "-ERR MULTI calls can not be nested\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"SET", "kept", "yes"})
        );

        assertEquals(
            "*1\r\n+OK\r\n",
            executor.execute(new String[]{"EXEC"})
        );

        assertEquals("yes", store.get("kept"));
    }

    @Test
    void runtimeCommandErrorIsReturnedAsAnExecArrayElementAndLaterCommandsRun() {

        // Store a non-numeric value before starting the transaction.
        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"SET", "not-an-integer", "abc"})
        );

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"INCR", "not-an-integer"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"SET", "after-error", "yes"})
        );

        String result = executor.execute(new String[]{"EXEC"});

        assertEquals(
            "*2\r\n-ERR value is not an integer or out of range\r\n+OK\r\n",
            result
        );

        // The second queued command must execute even after INCR fails.
        assertEquals("yes", store.get("after-error"));
    }

    @Test
    void transactionStateIsScopedToExecutorConnection() {
        CommandExecutor secondConnection = new CommandExecutor(store);

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"SET", "private-queue", "value"})
        );

        assertEquals(
            "$-1\r\n",
            secondConnection.execute(new String[]{"GET", "private-queue"})
        );

        assertEquals(
            "*1\r\n+OK\r\n",
            executor.execute(new String[]{"EXEC"})
        );

        assertEquals(
            "$5\r\nvalue\r\n",
            secondConnection.execute(new String[]{"GET", "private-queue"})
        );
    }
}
