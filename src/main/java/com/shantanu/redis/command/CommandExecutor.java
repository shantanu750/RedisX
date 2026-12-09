package com.shantanu.redis.command;

import java.time.Duration;
import java.util.*;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.response.RedisResponse;
import com.shantanu.redis.pubsub.PubSubBroker;

/**
 * Executes the RedisX-supported RESP command subset.
 */
public class CommandExecutor {

    private final RedisStore redisStore;
    private final PubSubBroker.Client pubSubClient;
    private final List<String[]> transactionQueue = new ArrayList<>();
    private boolean inTransaction;
    private final Map<String, Long> watchedKeyVersions = new LinkedHashMap<>();
    private Long watchedFlushVersion;

    public CommandExecutor(RedisStore redisStore) {
        this(redisStore, null);
    }

    public CommandExecutor(RedisStore redisStore, PubSubBroker.Client pubSubClient) {
        this.redisStore = redisStore;
        this.pubSubClient = pubSubClient;
    }

    public void recordConnection() {
        redisStore.recordConnection();
    }

    public String execute(String[] p) {

        if (p == null || p.length == 0) {
            return RedisResponse.error("empty command");
        }

        redisStore.recordCommand();

        String c = p[0].toUpperCase(Locale.ROOT);

        // Transaction-control commands are handled by this connection's executor.
        switch (c) {
            case "SUBSCRIBE":
                if (inTransaction) return RedisResponse.error("SUBSCRIBE inside MULTI is not allowed");
                return subscribe(p);
            case "UNSUBSCRIBE":
                if (inTransaction) return RedisResponse.error("UNSUBSCRIBE inside MULTI is not allowed");
                return unsubscribe(p);
            case "WATCH":
                if (p.length < 2) {
                    return RedisResponse.error("wrong number of arguments");
                }
                if (inTransaction) {
                    return RedisResponse.error("WATCH inside MULTI is not allowed");
                }
                RedisStore.WatchState newlyWatched =
                    redisStore.captureWatchState(Arrays.asList(p).subList(1, p.length));
                if (watchedFlushVersion == null) {
                    watchedFlushVersion = newlyWatched.flushVersion();
                }
                watchedKeyVersions.putAll(newlyWatched.keyVersions());
                return RedisResponse.simpleString("OK");

            case "UNWATCH":
                if (p.length != 1) {
                    return RedisResponse.error("wrong number of arguments");
                }
                clearWatchState();
                return RedisResponse.simpleString("OK");

            case "MULTI":
                if (p.length != 1) {
                    return RedisResponse.error("wrong number of arguments");
                }
                if (inTransaction) {
                    return RedisResponse.error("MULTI calls can not be nested");
                }
                inTransaction = true;
                transactionQueue.clear();
                return RedisResponse.simpleString("OK");

            case "DISCARD":
                if (p.length != 1) {
                    return RedisResponse.error("wrong number of arguments");
                }
                if (!inTransaction) {
                    return RedisResponse.error("DISCARD without MULTI");
                }
                transactionQueue.clear();
                inTransaction = false;
                clearWatchState();
                return RedisResponse.simpleString("OK");

            case "EXEC":
                if (p.length != 1) {
                    return RedisResponse.error("wrong number of arguments");
                }
                if (!inTransaction) {
                    return RedisResponse.error("EXEC without MULTI");
                }
                return executeTransaction();
            default:
                break;
        }

        if (inTransaction) {
            transactionQueue.add(p.clone());
            return RedisResponse.simpleString("QUEUED");
        }

        return executeDirect(p);
    }

    private String executeTransaction() {
        List<String[]> queued = new ArrayList<>(transactionQueue);
        transactionQueue.clear();
        inTransaction = false;

        RedisStore.WatchState watchState = watchedFlushVersion == null
            ? null
            : new RedisStore.WatchState(
                watchedFlushVersion,
                new LinkedHashMap<>(watchedKeyVersions)
            );
        clearWatchState();

        return redisStore.executeAtomically(() -> {
            if (watchState != null && redisStore.hasWatchChanges(watchState)) {
                // RESP2 null array: EXEC was aborted because a watched key changed.
                return "*-1\r\n";
            }

            List<String> responses = new ArrayList<>(queued.size());
            for (String[] command : queued) {
                responses.add(executeDirect(command));
            }
            return RedisResponse.arrayOfRawResponses(responses);
        });
    }

    private void clearWatchState() {
        watchedKeyVersions.clear();
        watchedFlushVersion = null;
    }

    /**
     * Executes a regular command without recording it again. This is used by
     * EXEC so each submitted command contributes to metrics only once.
     */
    private String executeDirect(String[] p) {
        String c = p[0].toUpperCase(Locale.ROOT);

        try {
            return switch (c) {

                // -------------------- CONNECTION --------------------

                case "PING" -> {
                    if (p.length == 1) {
                        yield RedisResponse.simpleString("PONG");
                    }

                    if (p.length == 2) {
                        yield RedisResponse.bulkString(p[1]);
                    }

                    throw wrongArgs();
                }

                case "PUBLISH" -> publish(p);

                // -------------------- STRING COMMANDS --------------------

                case "SET" -> set(p);

                case "GET" -> {
                    require(p, 2);

                    String value = redisStore.get(p[1]);

                    yield value == null
                        ? RedisResponse.nullBulkString()
                        : RedisResponse.bulkString(value);
                }

                case "GETSET" -> getSet(p);

                case "MSET" -> multiSet(p);

                case "MGET" -> multiGet(p);

                case "TYPE" -> {
                    require(p, 2);

                    yield RedisResponse.simpleString(
                        redisStore.typeOf(p[1])
                    );
                }

                case "STRLEN" -> {
                    require(p, 2);

                    yield RedisResponse.integer(
                        redisStore.stringLength(p[1])
                    );
                }

                case "APPEND" -> {
                    require(p, 3);

                    yield RedisResponse.integer(
                        redisStore.append(p[1], p[2])
                    );
                }

                case "INCR" -> {
                    require(p, 2);

                    yield RedisResponse.integer(
                        redisStore.increment(p[1])
                    );
                }

                case "DECR" -> {
                    require(p, 2);

                    yield RedisResponse.integer(
                        redisStore.decrement(p[1])
                    );
                }

                // -------------------- KEY COMMANDS --------------------

                case "DEL" -> del(p);

                case "EXISTS" -> {
                    if (p.length < 2) {
                        throw wrongArgs();
                    }

                    long count = 0;

                    for (int i = 1; i < p.length; i++) {
                        if (redisStore.exists(p[i])) {
                            count++;
                        }
                    }

                    yield RedisResponse.integer(count);
                }

                case "RENAME" -> {
                    require(p, 3);

                    redisStore.rename(p[1], p[2]);

                    yield RedisResponse.simpleString("OK");
                }

                case "RENAMENX" -> {
                    require(p, 3);

                    yield RedisResponse.integer(
                        redisStore.renameIfAbsent(p[1], p[2]) ? 1 : 0
                    );
                }

                case "KEYS" -> {
                    require(p, 2);

                    yield RedisResponse.array(
                        redisStore.keys(p[1])
                    );
                }

                case "EXPIRE" -> {
                    require(p, 3);

                    yield RedisResponse.integer(
                        redisStore.expire(
                            p[1],
                            Duration.ofSeconds(parseLong(p[2]))
                        ) ? 1 : 0
                    );
                }

                case "TTL" -> {
                    require(p, 2);

                    yield RedisResponse.integer(
                        redisStore.ttl(p[1])
                    );
                }

                case "PERSIST" -> {
                    require(p, 2);

                    yield RedisResponse.integer(
                        redisStore.persistKey(p[1]) ? 1 : 0
                    );
                }

                case "DBSIZE" -> {
                    require(p, 1);

                    yield RedisResponse.integer(
                        redisStore.size()
                    );
                }

                case "FLUSHDB" -> {
                    require(p, 1);

                    redisStore.clear();

                    yield RedisResponse.simpleString("OK");
                }

                // -------------------- LIST COMMANDS --------------------

                case "LPUSH" -> listPush(p, true);

                case "RPUSH" -> listPush(p, false);

                case "LPOP" -> listPop(p, true);

                case "RPOP" -> listPop(p, false);

                case "LRANGE" -> listRange(p);

                case "LLEN" -> {
                    require(p, 2);

                    yield RedisResponse.integer(
                        redisStore.listLength(p[1])
                    );
                }

                // -------------------- HASH COMMANDS --------------------

                case "HSET" -> hashSet(p);

                case "HGET" -> {
                    require(p, 3);

                    String value = redisStore.hashGet(p[1], p[2]);

                    yield value == null
                        ? RedisResponse.nullBulkString()
                        : RedisResponse.bulkString(value);
                }

                case "HGETALL" -> {
                    require(p, 2);

                    List<String> result = new ArrayList<>();

                    redisStore.hashGetAll(p[1]).forEach((key, value) -> {
                        result.add(key);
                        result.add(value);
                    });

                    yield RedisResponse.array(result);
                }

                // -------------------- SET COMMANDS --------------------

                case "SADD" -> setAdd(p);

                case "SREM" -> setRemove(p);

                case "SCARD" -> scard(p);

                case "SMEMBERS" -> {
                    require(p, 2);

                    yield RedisResponse.array(
                        redisStore.setMembers(p[1])
                    );
                }

                // -------------------- SORTED SET COMMANDS --------------------

                case "ZADD" -> zadd(p);

                case "ZRANGE" -> zrange(p);

                case "ZCARD" -> zcard(p);

                // -------------------- UNKNOWN COMMAND --------------------

                default -> RedisResponse.error("unknown command");
            };

        } catch (IllegalArgumentException e) {
            return RedisResponse.error(e.getMessage());

        } catch (ArithmeticException e) {
            return RedisResponse.error(
                "value is not an integer or out of range"
            );

        } catch (IllegalStateException e) {
            return RedisResponse.error(
                "storage error: " + e.getMessage()
            );
        }
    }

    // -------------------- PUB/SUB HELPERS --------------------

    private String subscribe(String[] p) {
        if (p.length < 2) throw wrongArgs();
        if (pubSubClient == null) return RedisResponse.error("Pub/Sub is only available over TCP");
        List<String> frames = new ArrayList<>();
        for (int i = 1; i < p.length; i++) {
            int count = redisStore.pubSubBroker().subscribe(pubSubClient, p[i]);
            frames.add(new String(PubSubBroker.encodeArray(
                Arrays.asList("subscribe", p[i], count)
            ), java.nio.charset.StandardCharsets.UTF_8));
        }
        return String.join("", frames);
    }

    private String unsubscribe(String[] p) {
        if (pubSubClient == null) return RedisResponse.error("Pub/Sub is only available over TCP");
        List<String> channels = p.length == 1
            ? redisStore.pubSubBroker().unsubscribeAll(pubSubClient)
            : Arrays.asList(p).subList(1, p.length);
        if (channels.isEmpty()) {
            return new String(PubSubBroker.encodeArray(
                Arrays.asList("unsubscribe", null, 0)
            ), java.nio.charset.StandardCharsets.UTF_8);
        }
        List<String> frames = new ArrayList<>();
        for (String channel : channels) {
            int count = redisStore.pubSubBroker().unsubscribe(pubSubClient, channel);
            frames.add(new String(PubSubBroker.encodeArray(
                Arrays.asList("unsubscribe", channel, count)
            ), java.nio.charset.StandardCharsets.UTF_8));
        }
        return String.join("", frames);
    }

    private String publish(String[] p) {
        require(p, 3);
        int receivers = redisStore.pubSubBroker().publish(p[1], p[2]);
        return RedisResponse.integer(receivers);
    }

    // -------------------- STRING HELPERS --------------------

    private String set(String[] p) {

        if (p.length != 3 && p.length != 5) {
            throw wrongArgs();
        }

        if (p.length == 3) {
            redisStore.set(p[1], p[2]);

        } else {
            if (!p[3].equalsIgnoreCase("EX")) {
                return RedisResponse.error("syntax error");
            }

            long seconds = parseLong(p[4]);

            if (seconds <= 0) {
                return RedisResponse.error("invalid expire time");
            }

            redisStore.set(
                p[1],
                p[2],
                Duration.ofSeconds(seconds)
            );
        }

        return RedisResponse.simpleString("OK");
    }

    private String getSet(String[] p) {

        require(p, 3);

        String previous = redisStore.getSet(p[1], p[2]);

        return previous == null
            ? RedisResponse.nullBulkString()
            : RedisResponse.bulkString(previous);
    }

    private String multiSet(String[] p) {

        if (p.length < 3 || p.length % 2 == 0) {
            throw wrongArgs();
        }

        Map<String, String> values = new LinkedHashMap<>();

        for (int i = 1; i < p.length; i += 2) {
            values.put(p[i], p[i + 1]);
        }

        redisStore.multiSet(values);

        return RedisResponse.simpleString("OK");
    }

    private String multiGet(String[] p) {

        if (p.length < 2) {
            throw wrongArgs();
        }

        List<String> keys = Arrays.asList(p).subList(1, p.length);

        List<String> values = redisStore.multiGet(keys);

        return RedisResponse.array(values);
    }

    // -------------------- KEY HELPERS --------------------

    private String del(String[] p) {

        if (p.length < 2) {
            throw wrongArgs();
        }

        long count = 0;

        for (int i = 1; i < p.length; i++) {
            if (redisStore.delete(p[i])) {
                count++;
            }
        }

        return RedisResponse.integer(count);
    }

    // -------------------- LIST HELPERS --------------------

    private String listPush(String[] p, boolean left) {

        if (p.length < 3) {
            throw wrongArgs();
        }

        return RedisResponse.integer(
            redisStore.listPush(
                p[1],
                left,
                Arrays.asList(p).subList(2, p.length)
            )
        );
    }

    private String listPop(String[] p, boolean left) {

        require(p, 2);

        String value = redisStore.listPop(p[1], left);

        return value == null
            ? RedisResponse.nullBulkString()
            : RedisResponse.bulkString(value);
    }

    private String listRange(String[] p) {

        require(p, 4);

        return RedisResponse.array(
            redisStore.listRange(
                p[1],
                toInt(p[2]),
                toInt(p[3])
            )
        );
    }

    // -------------------- HASH HELPERS --------------------

    private String hashSet(String[] p) {

        if (p.length < 4 || p.length % 2 != 0) {
            throw wrongArgs();
        }

        Map<String, String> values = new LinkedHashMap<>();

        for (int i = 2; i < p.length; i += 2) {
            values.put(p[i], p[i + 1]);
        }

        return RedisResponse.integer(
            redisStore.hashSet(p[1], values)
        );
    }

    // -------------------- SET HELPERS --------------------

    private String setAdd(String[] p) {

        if (p.length < 3) {
            throw wrongArgs();
        }

        return RedisResponse.integer(
            redisStore.setAdd(
                p[1],
                Arrays.asList(p).subList(2, p.length)
            )
        );
    }

    private String setRemove(String[] p) {

        if (p.length < 3) {
            throw wrongArgs();
        }

        return RedisResponse.integer(
            redisStore.setRemove(
                p[1],
                Arrays.asList(p).subList(2, p.length)
            )
        );
    }

    private String scard(String[] p) {
        require(p, 2);
        return RedisResponse.integer(
            redisStore.setCardinality(p[1])
        );
    }

    // -------------------- SORTED SET HELPERS --------------------

    private String zadd(String[] p) {

        if (p.length < 4 || p.length % 2 != 0) {
            throw wrongArgs();
        }

        Map<String, Double> values = new LinkedHashMap<>();

        for (int i = 2; i < p.length; i += 2) {

            double score;

            try {
                score = Double.parseDouble(p[i]);

            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                    "score is not a valid float"
                );
            }

            if (!Double.isFinite(score)) {
                throw new IllegalArgumentException(
                    "score is not a valid float"
                );
            }

            values.put(p[i + 1], score);
        }

        return RedisResponse.integer(
            redisStore.sortedSetAdd(p[1], values)
        );
    }

    private String zrange(String[] p) {

        require(p, 4);

        return RedisResponse.array(
            redisStore.sortedSetRange(
                p[1],
                toInt(p[2]),
                toInt(p[3])
            )
        );
    }

    private String zcard(String[] p) {
        require(p, 2);

        return RedisResponse.integer(
            redisStore.sortedSetCardinality(p[1])
        );
    }


    // -------------------- VALIDATION HELPERS --------------------

    private static void require(String[] p, int expected) {

        if (p.length != expected) {
            throw wrongArgs();
        }
    }

    private static IllegalArgumentException wrongArgs() {

        return new IllegalArgumentException(
            "wrong number of arguments"
        );
    }

    private static long parseLong(String value) {

        try {
            return Long.parseLong(value);

        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                "value is not an integer or out of range"
            );
        }
    }

    private static int toInt(String value) {

        try {
            return Math.toIntExact(parseLong(value));

        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(
                "value is not an integer or out of range"
            );
        }
    }
}