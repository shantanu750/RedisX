
package com.shantanu.redis.api;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.api.TcpServerRunner.ListenerState;

class RedisTcpIntegrationTest {

    private TcpServerRunner runner;
    private int port;

    @BeforeEach
    void startTcpServer() throws Exception {
        port = findAvailablePort();

        // In-memory mode: tests cannot modify the real persistence dump.
        RedisStore store = new RedisStore();

        runner = new TcpServerRunner(store, port);
        runner.run(new DefaultApplicationArguments());

        assertTrue(
            awaitRunning(),
            "TCP listener did not start"
        );
    }

    @AfterEach
    void stopTcpServer() {
        if (runner != null) {
            runner.shutdown();
        }
    }

    @Test
    void shouldExecutePingSetAndGetOverOneConnection() throws Exception {

        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            writeCommand(output, "PING");
            assertEquals("PONG", readResponse(input));

            writeCommand(output, "SET", "city", "Hyderabad");
            assertEquals("OK", readResponse(input));

            writeCommand(output, "GET", "city");
            assertEquals("Hyderabad", readResponse(input));
        }
    }

    @Test
    void shouldProcessPipelinedCommandsInOrder() throws Exception {

        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            ByteArrayOutputStream pipeline = new ByteArrayOutputStream();

            appendCommand(pipeline, "SET", "pipeline_key", "RedisX");
            appendCommand(pipeline, "GET", "pipeline_key");
            appendCommand(pipeline, "PING");

            // Send all three requests together.
            output.write(pipeline.toByteArray());
            output.flush();

            assertEquals("OK", readResponse(input));
            assertEquals("RedisX", readResponse(input));
            assertEquals("PONG", readResponse(input));
        }
    }

    @Test
    void shouldReturnNullBulkValuesForMissingMgetKeys() throws Exception {

        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            writeCommand(output, "SET", "mget_one", "Java");
            assertEquals("OK", readResponse(input));

            writeCommand(output, "SET", "mget_three", "RedisX");
            assertEquals("OK", readResponse(input));

            writeCommand(
                output,
                "MGET",
                "mget_one",
                "mget_missing",
                "mget_three"
            );

            Object response = readResponse(input);

            assertEquals(
                Arrays.asList("Java", null, "RedisX"),
                response
            );
        }
    }

    @Test
    void shouldShareDataBetweenIndependentClientConnections()
        throws Exception {

        try (Socket firstClient = connect()) {
            writeCommand(
                firstClient.getOutputStream(),
                "SET",
                "shared_key",
                "shared_value"
            );

            assertEquals(
                "OK",
                readResponse(firstClient.getInputStream())
            );
        }

        try (Socket secondClient = connect()) {
            writeCommand(
                secondClient.getOutputStream(),
                "GET",
                "shared_key"
            );

            assertEquals(
                "shared_value",
                readResponse(secondClient.getInputStream())
            );
        }
    }

    @Test
    void malformedClientRequestShouldNotStopTcpListener()
        throws Exception {

        try (Socket malformedClient = connect()) {
            malformedClient.setSoTimeout(3000);

            OutputStream output = malformedClient.getOutputStream();

            // RESP2 commands must be arrays of bulk strings.
            output.write(
                "PING\r\n".getBytes(StandardCharsets.UTF_8)
            );
            output.flush();

            assertEquals(
                -1,
                malformedClient.getInputStream().read(),
                "Malformed connection should be closed"
            );
        }

        assertEquals(ListenerState.RUNNING, runner.getState());

        // A new client must still be able to use the server.
        try (Socket healthyClient = connect()) {
            writeCommand(healthyClient.getOutputStream(), "PING");

            assertEquals(
                "PONG",
                readResponse(healthyClient.getInputStream())
            );
        }
    }

    @Test
    void oversizedArrayRequestShouldCloseOnlyThatConnection()
        throws Exception {

        try (Socket oversizedClient = connect()) {
            oversizedClient.setSoTimeout(3000);

            oversizedClient.getOutputStream().write(
                "*1025\r\n".getBytes(StandardCharsets.UTF_8)
            );
            oversizedClient.getOutputStream().flush();

            assertEquals(
                -1,
                oversizedClient.getInputStream().read(),
                "Oversized request should cause client disconnection"
            );
        }

        assertEquals(ListenerState.RUNNING, runner.getState());

        try (Socket healthyClient = connect()) {
            writeCommand(healthyClient.getOutputStream(), "PING");

            assertEquals(
                "PONG",
                readResponse(healthyClient.getInputStream())
            );
        }
    }

    @Test
    void shouldHandleMultipleConcurrentClients() throws Exception {

        int clientCount = 8;

        ExecutorService executor =
            Executors.newFixedThreadPool(clientCount);

        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();

            for (int i = 0; i < clientCount; i++) {
                final int clientNumber = i;

                tasks.add(() -> {
                    String key = "concurrent_key_" + clientNumber;
                    String value = "value_" + clientNumber;

                    try (Socket socket = connect()) {
                        InputStream input = socket.getInputStream();
                        OutputStream output = socket.getOutputStream();

                        writeCommand(output, "SET", key, value);

                        if (!"OK".equals(readResponse(input))) {
                            return false;
                        }

                        writeCommand(output, "GET", key);

                        return value.equals(readResponse(input));
                    }
                });
            }

            List<Future<Boolean>> results = executor.invokeAll(tasks);

            for (Future<Boolean> result : results) {
                assertTrue(
                    result.get(),
                    "A concurrent client failed"
                );
            }

        } finally {
            executor.shutdownNow();
        }

        assertEquals(ListenerState.RUNNING, runner.getState());
    }


    @Test
    void shouldExecuteMultiExecTransactionOverTcpConnection() throws Exception {
        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            writeCommand(output, "MULTI");
            assertEquals("OK", readResponse(input));

            writeCommand(output, "SET", "transaction_city", "Hyderabad");
            assertEquals("QUEUED", readResponse(input));

            writeCommand(output, "GET", "transaction_city");
            assertEquals("QUEUED", readResponse(input));

            writeCommand(output, "EXEC");
            assertEquals(
                Arrays.asList("OK", "Hyderabad"),
                readResponse(input)
            );
        }
    }

    @Test
    void shouldDiscardQueuedCommandsOverTcp() throws Exception {
        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            writeCommand(output, "MULTI");
            assertEquals("OK", readResponse(input));

            writeCommand(output, "SET", "discarded_tcp", "value");
            assertEquals("QUEUED", readResponse(input));

            writeCommand(output, "DISCARD");
            assertEquals("OK", readResponse(input));

            writeCommand(output, "GET", "discarded_tcp");
            assertNull(readResponse(input));
        }
    }

    @Test
    void transactionQueueShouldBeIsolatedPerTcpConnection() throws Exception {
        try (Socket first = connect(); Socket second = connect()) {
            writeCommand(first.getOutputStream(), "MULTI");
            assertEquals("OK", readResponse(first.getInputStream()));

            writeCommand(first.getOutputStream(), "SET", "connection_scope", "value");
            assertEquals("QUEUED", readResponse(first.getInputStream()));

            writeCommand(second.getOutputStream(), "GET", "connection_scope");
            assertNull(readResponse(second.getInputStream()));

            writeCommand(first.getOutputStream(), "EXEC");
            assertEquals(Arrays.asList("OK"), readResponse(first.getInputStream()));

            writeCommand(second.getOutputStream(), "GET", "connection_scope");
            assertEquals("value", readResponse(second.getInputStream()));
        }
    }


    @Test
    void watchedKeyChangedByAnotherClientShouldAbortExec() throws Exception {
        try (Socket watcher = connect(); Socket writer = connect()) {
            InputStream watcherInput = watcher.getInputStream();
            OutputStream watcherOutput = watcher.getOutputStream();

            writeCommand(writer.getOutputStream(), "SET", "watched_city", "Pune");
            assertEquals("OK", readResponse(writer.getInputStream()));

            writeCommand(watcherOutput, "WATCH", "watched_city");
            assertEquals("OK", readResponse(watcherInput));

            writeCommand(watcherOutput, "MULTI");
            assertEquals("OK", readResponse(watcherInput));
            writeCommand(watcherOutput, "SET", "transaction_result", "should-not-run");
            assertEquals("QUEUED", readResponse(watcherInput));

            writeCommand(writer.getOutputStream(), "SET", "watched_city", "Hyderabad");
            assertEquals("OK", readResponse(writer.getInputStream()));

            writeCommand(watcherOutput, "EXEC");
            assertNull(readResponse(watcherInput));

            writeCommand(writer.getOutputStream(), "GET", "transaction_result");
            assertNull(readResponse(writer.getInputStream()));
        }
    }

    @Test
    void watchedKeyUnchangedShouldAllowExec() throws Exception {
        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            writeCommand(output, "WATCH", "stable_key");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "MULTI");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "SET", "stable_result", "committed");
            assertEquals("QUEUED", readResponse(input));
            writeCommand(output, "EXEC");
            assertEquals(Arrays.asList("OK"), readResponse(input));
        }
    }

    @Test
    void expiredWatchedKeyShouldAbortExec() throws Exception {
        try (Socket socket = connect()) {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            writeCommand(output, "SET", "short_lived_watch", "value", "EX", "1");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "WATCH", "short_lived_watch");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "MULTI");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "SET", "expiry_result", "should-not-run");
            assertEquals("QUEUED", readResponse(input));

            Thread.sleep(1200);

            writeCommand(output, "EXEC");
            assertNull(readResponse(input));
            writeCommand(output, "GET", "expiry_result");
            assertNull(readResponse(input));
        }
    }

    @Test
    void unwatchShouldAllowExecAfterKeyChanges() throws Exception {
        try (Socket watcher = connect(); Socket writer = connect()) {
            InputStream input = watcher.getInputStream();
            OutputStream output = watcher.getOutputStream();

            writeCommand(output, "WATCH", "unwatched_key");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "UNWATCH");
            assertEquals("OK", readResponse(input));

            writeCommand(writer.getOutputStream(), "SET", "unwatched_key", "changed");
            assertEquals("OK", readResponse(writer.getInputStream()));

            writeCommand(output, "MULTI");
            assertEquals("OK", readResponse(input));
            writeCommand(output, "SET", "unwatch_result", "committed");
            assertEquals("QUEUED", readResponse(input));
            writeCommand(output, "EXEC");
            assertEquals(Arrays.asList("OK"), readResponse(input));
        }
    }

    @Test
    void shouldDeliverPublishedMessageToSubscriberOverAnotherConnection() throws Exception {
        try (Socket subscriber = connect(); Socket publisher = connect()) {
            InputStream subscriberInput = subscriber.getInputStream();
            OutputStream subscriberOutput = subscriber.getOutputStream();

            writeCommand(subscriberOutput, "SUBSCRIBE", "announcements");
            assertEquals(Arrays.asList("subscribe", "announcements", 1L),
                readResponse(subscriberInput));

            writeCommand(publisher.getOutputStream(), "PUBLISH", "announcements", "RedisX is running");
            assertEquals(1L, readResponse(publisher.getInputStream()));

            assertEquals(Arrays.asList("message", "announcements", "RedisX is running"),
                readResponse(subscriberInput));
        }
    }

    @Test
    void shouldSupportMultipleSubscribersAndUnsubscribe() throws Exception {
        try (Socket first = connect(); Socket second = connect(); Socket publisher = connect()) {
            writeCommand(first.getOutputStream(), "SUBSCRIBE", "updates");
            assertEquals(Arrays.asList("subscribe", "updates", 1L), readResponse(first.getInputStream()));

            writeCommand(second.getOutputStream(), "SUBSCRIBE", "updates");
            assertEquals(Arrays.asList("subscribe", "updates", 1L), readResponse(second.getInputStream()));

            writeCommand(publisher.getOutputStream(), "PUBLISH", "updates", "v1");
            assertEquals(2L, readResponse(publisher.getInputStream()));
            assertEquals(Arrays.asList("message", "updates", "v1"), readResponse(first.getInputStream()));
            assertEquals(Arrays.asList("message", "updates", "v1"), readResponse(second.getInputStream()));

            writeCommand(first.getOutputStream(), "UNSUBSCRIBE", "updates");
            assertEquals(Arrays.asList("unsubscribe", "updates", 0L), readResponse(first.getInputStream()));

            writeCommand(publisher.getOutputStream(), "PUBLISH", "updates", "v2");
            assertEquals(1L, readResponse(publisher.getInputStream()));
            assertEquals(Arrays.asList("message", "updates", "v2"), readResponse(second.getInputStream()));
        }
    }

    @Test
    void unsubscribeWithoutChannelsShouldRemoveAllSubscriptions() throws Exception {
        try (Socket subscriber = connect()) {
            InputStream input = subscriber.getInputStream();
            OutputStream output = subscriber.getOutputStream();

            writeCommand(output, "SUBSCRIBE", "channel-a", "channel-b");
            assertEquals(Arrays.asList("subscribe", "channel-a", 1L), readResponse(input));
            assertEquals(Arrays.asList("subscribe", "channel-b", 2L), readResponse(input));

            writeCommand(output, "UNSUBSCRIBE");
            assertEquals(Arrays.asList("unsubscribe", "channel-a", 1L), readResponse(input));
            assertEquals(Arrays.asList("unsubscribe", "channel-b", 0L), readResponse(input));
        }
    }

    private Socket connect() throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(5000);
        return socket;
    }

    private int findAvailablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private boolean awaitRunning() throws InterruptedException {

        long deadline = System.nanoTime()
            + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);

        while (System.nanoTime() < deadline) {
            if (runner.getState() == ListenerState.RUNNING) {
                return true;
            }

            if (runner.getState() == ListenerState.FAILED
                || runner.getState() == ListenerState.STOPPED) {
                return false;
            }

            Thread.sleep(25);
        }

        return runner.getState() == ListenerState.RUNNING;
    }

    private void writeCommand(
        OutputStream output,
        String... arguments
    ) throws IOException {

        ByteArrayOutputStream request = new ByteArrayOutputStream();
        appendCommand(request, arguments);

        output.write(request.toByteArray());
        output.flush();
    }

    private void appendCommand(
        ByteArrayOutputStream output,
        String... arguments
    ) throws IOException {

        output.write(
            ("*" + arguments.length + "\r\n")
                .getBytes(StandardCharsets.UTF_8)
        );

        for (String argument : arguments) {
            byte[] bytes = argument.getBytes(StandardCharsets.UTF_8);

            output.write(
                ("$" + bytes.length + "\r\n")
                    .getBytes(StandardCharsets.UTF_8)
            );

            output.write(bytes);
            output.write("\r\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private Object readResponse(InputStream input) throws IOException {

        String header = readLine(input);

        if (header == null || header.isEmpty()) {
            throw new EOFException("TCP connection closed unexpectedly");
        }

        char type = header.charAt(0);
        String payload = header.substring(1);

        return switch (type) {
            case '+' -> payload;
            case '-' -> throw new AssertionError(
                "Redis returned an error: " + payload
            );
            case ':' -> Long.parseLong(payload);
            case '$' -> readBulkString(input, Integer.parseInt(payload));
            case '*' -> readArray(input, Integer.parseInt(payload));
            default -> throw new IOException(
                "Unknown RESP response type: " + type
            );
        };
    }

    private Object readBulkString(
        InputStream input,
        int length
    ) throws IOException {

        if (length == -1) {
            return null;
        }

        if (length < -1) {
            throw new IOException("Invalid bulk string length");
        }

        byte[] bytes = input.readNBytes(length);

        if (bytes.length != length) {
            throw new EOFException("Incomplete bulk string");
        }

        expectCrlf(input);

        return new String(bytes, StandardCharsets.UTF_8);
    }

    private List<Object> readArray(
        InputStream input,
        int length
    ) throws IOException {

        if (length == -1) {
            return null;
        }

        if (length < -1) {
            throw new IOException("Invalid array length");
        }

        List<Object> values = new ArrayList<>(length);

        for (int i = 0; i < length; i++) {
            values.add(readResponse(input));
        }

        return values;
    }

    private String readLine(InputStream input) throws IOException {

        ByteArrayOutputStream line = new ByteArrayOutputStream();

        while (true) {
            int value = input.read();

            if (value == -1) {
                if (line.size() == 0) {
                    return null;
                }

                throw new EOFException("Incomplete RESP line");
            }

            if (value == '\r') {
                int next = input.read();

                if (next != '\n') {
                    throw new IOException("Invalid RESP line terminator");
                }

                return line.toString(StandardCharsets.UTF_8);
            }

            if (value == '\n') {
                throw new IOException("Invalid RESP line terminator");
            }

            line.write(value);
        }
    }

    private void expectCrlf(InputStream input) throws IOException {

        int carriageReturn = input.read();
        int lineFeed = input.read();

        if (carriageReturn != '\r' || lineFeed != '\n') {
            throw new IOException("Invalid bulk string terminator");
        }
    }
}
