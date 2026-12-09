
package com.shantanu.redis.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.api.TcpServerRunner.ListenerState;

class TcpServerRunnerLifecycleTest {

    @Test
    void listenerShouldStartAcceptConnectionsAndStop() throws Exception {

        int port = findAvailablePort();

        TcpServerRunner runner =
            new TcpServerRunner(mock(RedisStore.class), port);

        try {
            runner.run(new DefaultApplicationArguments());

            assertTrue(
                awaitState(runner, ListenerState.RUNNING, Duration.ofSeconds(5)),
                "TCP listener did not start"
            );

            assertEquals(port, runner.getPort());
            assertTrue(runner.isRunning());

            try (Socket client = new Socket("127.0.0.1", port)) {
                assertTrue(client.isConnected());
            }

        } finally {
            runner.shutdown();
        }

        assertTrue(
            awaitState(runner, ListenerState.STOPPED, Duration.ofSeconds(5)),
            "TCP listener did not stop"
        );

        assertTrue(
            awaitPortAvailable(port, Duration.ofSeconds(5)),
            "TCP port was not released after shutdown"
        );
    }

    @Test
    void listenerShouldReportFailureWhenPortIsAlreadyOccupied()
        throws Exception {

        int port = findAvailablePort();

        try (ServerSocket occupiedSocket = new ServerSocket(port)) {

            TcpServerRunner runner =
                new TcpServerRunner(mock(RedisStore.class), port);

            try {
                runner.run(new DefaultApplicationArguments());

                assertTrue(
                    awaitState(
                        runner,
                        ListenerState.FAILED,
                        Duration.ofSeconds(5)
                    ),
                    "Listener did not report port conflict"
                );

                assertEquals(false, runner.isRunning());
                assertNotNull(runner.getFailureReason());

            } finally {
                runner.shutdown();
            }
        }
    }

    private int findAvailablePort() throws IOException {

        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private boolean awaitState(
        TcpServerRunner runner,
        ListenerState expected,
        Duration timeout
    ) throws InterruptedException {

        long deadline = System.nanoTime() + timeout.toNanos();

        while (System.nanoTime() < deadline) {

            if (runner.getState() == expected) {
                return true;
            }

            Thread.sleep(25);
        }

        return runner.getState() == expected;
    }

    private boolean awaitPortAvailable(
        int port,
        Duration timeout
    ) throws InterruptedException {

        long deadline = System.nanoTime() + timeout.toNanos();

        while (System.nanoTime() < deadline) {

            try (ServerSocket socket = new ServerSocket(port)) {
                return true;
            } catch (IOException ignored) {
                Thread.sleep(25);
            }
        }

        return false;
    }
}
