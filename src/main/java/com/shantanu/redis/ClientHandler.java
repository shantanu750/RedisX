package com.shantanu.redis;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import com.shantanu.redis.command.CommandExecutor;
import com.shantanu.redis.protocol.RespParser;
import com.shantanu.redis.pubsub.PubSubBroker;
import com.shantanu.redis.security.OracleUserService;

public class ClientHandler implements Runnable {
    private final Socket clientSocket;
    private final RedisStore redisStore;
    private final OracleUserService userService;
    private final RespParser respParser = new RespParser();

    // Standalone compatibility: no Oracle authentication service.
    public ClientHandler(Socket socket, RedisStore store) {
        this(socket, store, null);
    }

    public ClientHandler(
            Socket socket,
            RedisStore store,
            OracleUserService userService) {
        this.clientSocket = socket;
        this.redisStore = store;
        this.userService = userService;
    }

    @Override
    public void run() {
        String thread = Thread.currentThread().getName();
        PubSubBroker.Client pubSubClient = null;

        try (Socket socket = clientSocket;
             InputStream input = socket.getInputStream()) {

            socket.setSoTimeout(120_000);
            pubSubClient = redisStore.pubSubBroker().newClient(socket.getOutputStream());
            CommandExecutor commandExecutor =
                new CommandExecutor(redisStore, pubSubClient, userService);
            commandExecutor.recordConnection();

            while (!socket.isClosed()) {
                // Pub/Sub connections are intentionally long-lived while subscribed.
                socket.setSoTimeout(
                    redisStore.pubSubBroker().isSubscribed(pubSubClient) ? 0 : 120_000
                );
                String[] args = respParser.parse(input);
                if (args == null) break;

                String response = commandExecutor.execute(args);
                if (!pubSubClient.send(response.getBytes(StandardCharsets.UTF_8))) {
                    break;
                }
            }
        } catch (IOException e) {
            System.out.println(thread + " client disconnected/protocol error: " + e.getMessage());
        } finally {
            if (pubSubClient != null) {
                redisStore.pubSubBroker().disconnect(pubSubClient);
            }
            System.out.println(thread + " finished");
        }
    }
}
