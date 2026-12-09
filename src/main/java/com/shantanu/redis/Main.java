package com.shantanu.redis;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Main {
    public static void main(String[] args) {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 6380;
        RedisStore store = new RedisStore();
        ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor();
        try (ServerSocket server = new ServerSocket(port)) {
            System.out.println("RedisX RESP2 server listening on port " + port);
            while (true) {
                Socket socket = server.accept();
                System.out.println("Client connected: " + socket.getRemoteSocketAddress());
                clients.submit(new ClientHandler(socket, store));
            }
        } catch (IOException e) {
            System.err.println("RedisX TCP server failed: " + e.getMessage());
            clients.shutdown();
        }
    }
}
