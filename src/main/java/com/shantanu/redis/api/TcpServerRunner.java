
package com.shantanu.redis.api;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.shantanu.redis.ClientHandler;
import com.shantanu.redis.RedisStore;
import com.shantanu.redis.security.OracleUserService;

@Component
public class TcpServerRunner implements ApplicationRunner {

    public static final int TCP_PORT = 6380;

    public enum ListenerState {
        STARTING,
        RUNNING,
        FAILED,
        STOPPED
    }

    private final RedisStore store;
    private final int tcpPort;
    private final OracleUserService userService;

    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean started = new AtomicBoolean(false);

    private final Object lifecycleLock = new Object();

    private final ExecutorService clients =
        Executors.newVirtualThreadPerTaskExecutor();

    private volatile ServerSocket serverSocket;
    private volatile ListenerState state = ListenerState.STARTING;
    private volatile String failureReason;

    @Autowired
    public TcpServerRunner(
        RedisStore store,
        @Value("${redisx.tcp.port:6380}") int tcpPort,
        ObjectProvider<OracleUserService> userServiceProvider
    ) {
        this(store, tcpPort, userServiceProvider.getIfAvailable());
    }

    // Retains compatibility with direct construction and non-Spring tests.
    public TcpServerRunner(RedisStore store, int tcpPort) {
        this(store, tcpPort, (OracleUserService) null);
    }

    public TcpServerRunner(RedisStore store) {
        this(store, TCP_PORT);
    }

    private TcpServerRunner(
        RedisStore store,
        int tcpPort,
        OracleUserService userService
    ) {
        if (tcpPort < 1 || tcpPort > 65535) {
            throw new IllegalArgumentException(
                "TCP port must be between 1 and 65535"
            );
        }

        this.store = store;
        this.tcpPort = tcpPort;
        this.userService = userService;
    }

    @Override
    public void run(ApplicationArguments args) {

        if (!started.compareAndSet(false, true)) {
            return;
        }

        Thread.ofPlatform()
            .name("redisx-tcp-acceptor")
            .start(this::startListener);
    }

    private void startListener() {

        try (ServerSocket server = new ServerSocket()) {

            server.setReuseAddress(false);
            server.bind(new InetSocketAddress(tcpPort));

            synchronized (lifecycleLock) {

                serverSocket = server;

                if (!running.get()) {
                    state = ListenerState.STOPPED;
                    return;
                }

                failureReason = null;
                state = ListenerState.RUNNING;
            }

            System.out.println(
                "RedisX RESP2 TCP listener started on port " + tcpPort
            );

            while (running.get()) {

                Socket client = server.accept();

                if (!running.get()) {
                    client.close();
                    break;
                }

                clients.submit(
                    new ClientHandler(client, store, userService)
                );
            }

        } catch (IOException e) {

            if (running.get()) {

                failureReason = e.getMessage();
                state = ListenerState.FAILED;

                System.err.println(
                    "RedisX TCP listener stopped: " + failureReason
                );
            }

        } catch (RuntimeException e) {

            if (running.get()) {

                failureReason = e.getMessage();
                state = ListenerState.FAILED;

                System.err.println(
                    "RedisX TCP listener failed: " + failureReason
                );
            }

        } finally {

            synchronized (lifecycleLock) {

                serverSocket = null;

                if (!running.get()) {
                    state = ListenerState.STOPPED;
                }
            }
        }
    }

    public ListenerState getState() {
        return state;
    }

    public boolean isRunning() {
        return state == ListenerState.RUNNING;
    }

    public int getPort() {
        return tcpPort;
    }

    public String getFailureReason() {
        return failureReason;
    }

    @EventListener(ContextClosedEvent.class)
    public void shutdown() {

        running.set(false);

        synchronized (lifecycleLock) {

            ServerSocket currentServer = serverSocket;

            if (currentServer != null) {
                try {
                    currentServer.close();
                } catch (IOException ignored) {
                    // Socket may already be closed.
                }
            }

            state = ListenerState.STOPPED;
        }

        clients.shutdownNow();

        System.out.println("RedisX TCP listener stopped");
    }
}
