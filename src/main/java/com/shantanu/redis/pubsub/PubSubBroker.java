package com.shantanu.redis.pubsub;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * In-process Pub/Sub broker shared by all TCP clients using one RedisStore.
 * All protocol writes to a client are serialized on that client's output stream.
 */
public final class PubSubBroker {
    private final Map<String, Set<Client>> subscribers = new LinkedHashMap<>();
    private final Map<Client, Set<String>> channelsByClient = new LinkedHashMap<>();

    public Client newClient(OutputStream output) {
        if (output == null) throw new IllegalArgumentException("output must not be null");
        Client client = new Client(output);
        synchronized (this) {
            channelsByClient.put(client, new LinkedHashSet<>());
        }
        return client;
    }

    public synchronized int subscribe(Client client, String channel) {
        requireClient(client);
        subscribers.computeIfAbsent(channel, ignored -> new LinkedHashSet<>()).add(client);
        channelsByClient.get(client).add(channel);
        return channelsByClient.get(client).size();
    }

    /** Returns the remaining subscription count after removing the channel. */
    public synchronized int unsubscribe(Client client, String channel) {
        requireClient(client);
        Set<String> channels = channelsByClient.get(client);
        if (channels.remove(channel)) {
            Set<Client> members = subscribers.get(channel);
            if (members != null) {
                members.remove(client);
                if (members.isEmpty()) subscribers.remove(channel);
            }
        }
        return channels.size();
    }

    public synchronized List<String> unsubscribeAll(Client client) {
        requireClient(client);
        return new ArrayList<>(channelsByClient.get(client));
    }

    public synchronized int subscriptionCount(Client client) {
        requireClient(client);
        return channelsByClient.get(client).size();
    }

    public synchronized boolean isSubscribed(Client client) {
        requireClient(client);
        return !channelsByClient.get(client).isEmpty();
    }

    /** Sends one message to each currently subscribed client; returns successful recipients. */
    public int publish(String channel, String message) {
        List<Client> recipients;
        synchronized (this) {
            Set<Client> current = subscribers.get(channel);
            recipients = current == null ? List.of() : new ArrayList<>(current);
        }
        int delivered = 0;
        List<Client> failed = new ArrayList<>();
        byte[] frame = encodeArray(List.of("message", channel, message));
        for (Client client : recipients) {
            if (client.send(frame)) delivered++;
            else failed.add(client);
        }
        for (Client client : failed) disconnect(client);
        return delivered;
    }

    public synchronized void disconnect(Client client) {
        Set<String> channels = channelsByClient.remove(client);
        if (channels == null) return;
        for (String channel : channels) {
            Set<Client> members = subscribers.get(channel);
            if (members != null) {
                members.remove(client);
                if (members.isEmpty()) subscribers.remove(channel);
            }
        }
        client.close();
    }

    private void requireClient(Client client) {
        if (client == null || !channelsByClient.containsKey(client)) {
            throw new IllegalStateException("client connection is not registered");
        }
    }

    public static byte[] encodeArray(List<?> values) {
        StringBuilder frame = new StringBuilder();
        frame.append('*').append(values.size()).append("\r\n");

        for (Object value : values) {
            if (value == null) {
                frame.append("$-1\r\n");
            } else if (value instanceof Number number) {
                frame.append(':').append(number).append("\r\n");
            } else {
                String text = value.toString();
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                frame.append('$').append(bytes.length).append("\r\n");
                frame.append(text).append("\r\n");
            }
        }

        return frame.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static final class Client {
        private final OutputStream output;
        private volatile boolean closed;

        private Client(OutputStream output) {
            this.output = output;
        }

        public synchronized boolean send(byte[] bytes) {
            if (closed) return false;
            try {
                output.write(bytes);
                output.flush();
                return true;
            } catch (IOException e) {
                closed = true;
                return false;
            }
        }

        private synchronized void close() {
            closed = true;
        }
    }
}
