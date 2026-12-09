
package com.shantanu.redis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import com.shantanu.redis.pubsub.PubSubBroker;

/**
 * Thread-safe Redis-inspired store.
 * Mutations are snapshotted to a local JSON dump.
 */
public class RedisStore {

    /**
     * Runs a group of store operations while holding the store monitor.
     * RedisStore operations are synchronized and Java monitors are reentrant,
     * so commands invoked by the callback cannot interleave with other clients.
     */
    public synchronized <T> T executeAtomically(Supplier<T> operation) {
        Objects.requireNonNull(operation, "operation");
        return operation.get();
    }


    public record Stored(String type, JsonNode value, long expiresAtMillis) {}

    public record Dump(int formatVersion, Map<String, Stored> keys) {}

    /** Snapshot of the key versions observed by one client connection. */
    public record WatchState(long flushVersion, Map<String, Long> keyVersions) {
        public WatchState {
            keyVersions = Map.copyOf(keyVersions);
        }
    }

    private final Map<String, Stored> data = new ConcurrentHashMap<>();
    // Monotonic versions prevent WATCH from missing change-and-restore (ABA) cases.
    private final Map<String, Long> keyVersions = new HashMap<>();
    private long flushVersion;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Path dumpPath;
    /** Last state known to have been written successfully to the dump. */
    private final Map<String, Stored> lastPersistedData = new HashMap<>();
    private final PubSubBroker pubSubBroker = new PubSubBroker();
    private final LongAdder commands = new LongAdder();
    private final LongAdder connections = new LongAdder();
    private final long startedAt = System.currentTimeMillis();

    public RedisStore() {
        this.dumpPath = null;
    }

    public RedisStore(Path dumpPath) {
        this.dumpPath = dumpPath;
        load();
    }

    /** Shared Pub/Sub broker for all TCP clients using this store instance. */
    public PubSubBroker pubSubBroker() {
        return pubSubBroker;
    }

    // -------------------- STRING OPERATIONS --------------------

    public synchronized void set(String key, String value) {
        put(key, "string", mapper.valueToTree(value), 0);
    }

    public synchronized void set(String key, String value, Duration ttl) {
        long expiry = expiryTimestamp(ttl);

        put(key, "string", mapper.valueToTree(value), expiry);
    }

    public synchronized String get(String key) {
        Stored s = live(key);
        ensureType(s, "string");
        return s == null ? null : s.value().asText();
    }

    /** Return previous string value and replace it without retaining its TTL. */
    public synchronized String getSet(String key, String value) {
        Stored current = live(key);
        ensureType(current, "string");

        String previous = current == null ? null : current.value().asText();

        put(key, "string", mapper.valueToTree(value), 0);

        return previous;
    }

    /** Atomically store multiple string key/value pairs. */
    public synchronized void multiSet(Map<String, String> values) {
        for (Map.Entry<String, String> entry : values.entrySet()) {
            data.put(entry.getKey(), new Stored(
                "string",
                mapper.valueToTree(entry.getValue()),
                0
            ));
        }

        persist();
        values.keySet().forEach(this::markKeyChanged);
    }

    /** Missing keys are represented by null. */
    public synchronized List<String> multiGet(List<String> keys) {
        List<String> result = new ArrayList<>(keys.size());

        for (String key : keys) {
            Stored current = live(key);

            result.add(
                current == null || !current.type().equals("string")
                    ? null
                    : current.value().asText()
            );
        }

        return Collections.unmodifiableList(result);
    }

    // -------------------- ADDITIONAL STRING OPERATIONS --------------------

    public synchronized String typeOf(String key) {
        Stored s = live(key);
        return s == null ? "none" : s.type();
    }

    public synchronized long stringLength(String key) {
        Stored s = live(key);

        if (s == null) {
            return 0;
        }

        ensureType(s, "string");

        return s.value().asText()
            .getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }

    public synchronized long append(String key, String suffix) {
        Stored s = live(key);
        ensureType(s, "string");

        String current = s == null ? "" : s.value().asText();
        String updated = current + suffix;
        long expiry = s == null ? 0 : s.expiresAtMillis();

        put(key, "string", mapper.valueToTree(updated), expiry);

        return updated.getBytes(
            java.nio.charset.StandardCharsets.UTF_8
        ).length;
    }

    public synchronized long increment(String key) {
        return changeInteger(key, 1);
    }

    public synchronized long decrement(String key) {
        return changeInteger(key, -1);
    }

    private long changeInteger(String key, long delta) {
        Stored s = live(key);
        ensureType(s, "string");

        long current = 0;

        if (s != null) {
            try {
                current = Long.parseLong(s.value().asText());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                    "value is not an integer or out of range"
                );
            }
        }

        long updated = Math.addExact(current, delta);
        long expiry = s == null ? 0 : s.expiresAtMillis();

        put(key, "string", mapper.valueToTree(Long.toString(updated)), expiry);

        return updated;
    }

    // -------------------- KEY OPERATIONS --------------------

    public synchronized boolean delete(String key) {
        live(key);
        boolean removed = data.remove(key) != null;

        if (removed) {
            persist();
            markKeyChanged(key);
        }

        return removed;
    }

    public synchronized boolean exists(String key) {
        return live(key) != null;
    }

    /** Rename a key, replacing an existing destination and preserving source TTL. */
    public synchronized void rename(String source, String destination) {
        Stored value = live(source);

        if (value == null) {
            throw new IllegalArgumentException("no such key");
        }

        if (source.equals(destination)) {
            return;
        }

        live(destination);
        data.put(destination, value);
        data.remove(source);
        persist();
        markKeyChanged(source);
        markKeyChanged(destination);
    }

    /** Rename only when the destination does not exist. */
    public synchronized boolean renameIfAbsent(String source, String destination) {
        Stored value = live(source);

        if (value == null) {
            throw new IllegalArgumentException("no such key");
        }

        if (source.equals(destination) || live(destination) != null) {
            return false;
        }

        data.put(destination, value);
        data.remove(source);
        persist();
        markKeyChanged(source);
        markKeyChanged(destination);

        return true;
    }

    /** Return sorted keys matching Redis-style glob wildcards. */
    public synchronized List<String> keys(String pattern) {
        purgeExpired();

        java.util.regex.Pattern compiled =
            java.util.regex.Pattern.compile(globToRegex(pattern));

        return data.keySet().stream()
            .filter(key -> compiled.matcher(key).matches())
            .sorted()
            .toList();
    }

    private String globToRegex(String glob) {
        StringBuilder regex = new StringBuilder("^");

        for (int i = 0; i < glob.length(); i++) {
            char ch = glob.charAt(i);

            switch (ch) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                case '[' -> {
                    int end = glob.indexOf(']', i + 1);

                    if (end < 0) {
                        regex.append("\\[");
                    } else {
                        String group = glob.substring(i + 1, end);
                        regex.append('[').append(group).append(']');
                        i = end;
                    }
                }
                case '\\' -> {
                    if (i + 1 < glob.length()) {
                        i++;

                        regex.append(
                            java.util.regex.Pattern.quote(
                                String.valueOf(glob.charAt(i))
                            )
                        );
                    } else {
                        regex.append("\\\\");
                    }
                }
                default -> {
                    if (".(){}+$^|\\".indexOf(ch) >= 0) {
                        regex.append('\\');
                    }

                    regex.append(ch);
                }
            }
        }

        return regex.append('$').toString();
    }

    public synchronized long ttl(String key) {
        Stored s = live(key);

        if (s == null) {
            return -2;
        }

        if (s.expiresAtMillis() == 0) {
            return -1;
        }

        return Math.max(
            0,
            (s.expiresAtMillis() - System.currentTimeMillis()) / 1000
        );
    }

    public synchronized boolean expire(String key, Duration ttl) {
        if (ttl == null) {
            throw new IllegalArgumentException("TTL must not be null");
        }

        Stored s = live(key);

        if (s == null) {
            return false;
        }

        if (ttl.isNegative() || ttl.isZero()) {
            data.remove(key);
        } else {
            long expiry = expiryTimestamp(ttl);

            data.put(
                key,
                new Stored(s.type(), s.value(), expiry)
            );
        }

        persist();
        markKeyChanged(key);
        return true;
    }

    public synchronized boolean persistKey(String key) {
        Stored s = live(key);

        if (s == null || s.expiresAtMillis() == 0) {
            return false;
        }

        data.put(key, new Stored(s.type(), s.value(), 0));
        persist();
        markKeyChanged(key);

        return true;
    }

    public synchronized boolean persist(String key) {
        return persistKey(key);
    }

    public synchronized int size() {
        purgeExpired();
        return data.size();
    }

    // -------------------- SNAPSHOT --------------------

    public synchronized Map<String, String> snapshot() {
        purgeExpired();
        Map<String, String> out = new TreeMap<>();

        data.forEach((k, v) -> {
            if (v.type().equals("string")) {
                out.put(k, v.value().asText());
            }
        });

        return Collections.unmodifiableMap(out);
    }

    public synchronized Map<String, Object> keyDetails() {
        purgeExpired();
        Map<String, Object> out = new TreeMap<>();

        data.forEach((k, v) -> {
            out.put(
                k,
                Map.of(
                    "type", v.type(),
                    "ttlSeconds",
                    v.expiresAtMillis() == 0
                        ? -1
                        : Math.max(
                            0,
                            (v.expiresAtMillis() - System.currentTimeMillis()) / 1000
                        )
                )
            );
        });

        return out;
    }

    public synchronized Map<String, Object> keyDetailsWithValues() {
        purgeExpired();

        Map<String, Object> out = new TreeMap<>();
        long now = System.currentTimeMillis();

        data.forEach((key, stored) -> {
            Object value = switch (stored.type()) {
                case "string" -> stored.value().asText();
                case "list" -> readList(stored);
                case "hash" -> new TreeMap<>(readMap(stored));
                case "set" -> new TreeSet<>(readSet(stored));
                case "zset" -> new TreeMap<>(readSorted(stored));
                default -> throw new IllegalStateException(
                    "Unsupported RedisX data type: " + stored.type()
                );
            };

            long ttlSeconds =
                stored.expiresAtMillis() == 0
                    ? -1
                    : Math.max(
                        0,
                        (stored.expiresAtMillis() - now) / 1000
                    );

            Map<String, Object> detail = Map.of(
                "type", stored.type(),
                "value", value,
                "ttlSeconds", ttlSeconds
            );

            out.put(key, detail);
        });

        return Collections.unmodifiableMap(out);
    }

    // -------------------- DATABASE OPERATIONS --------------------

    public synchronized void clear() {
        data.clear();
        persist();
        // FLUSHDB invalidates WATCH even when the database was already empty.
        flushVersion++;
    }

    // -------------------- LIST OPERATIONS --------------------

    public synchronized long listPush(
        String key,
        boolean left,
        List<String> values
    ) {
        List<String> list = listForWrite(key);

        if (left) {
            for (String value : values) {
                list.add(0, value);
            }
        } else {
            list.addAll(values);
        }

        put(
            key,
            "list",
            mapper.valueToTree(list),
            expiryOf(key)
        );

        return list.size();
    }

    public synchronized String listPop(String key, boolean left) {
        Stored s = live(key);

        if (s == null) {
            return null;
        }

        ensureType(s, "list");
        List<String> list = readList(s);

        if (list.isEmpty()) {
            return null;
        }

        String value = left
            ? list.remove(0)
            : list.remove(list.size() - 1);

        if (list.isEmpty()) {
            data.remove(key);
        } else {
            data.put(
                key,
                new Stored("list", mapper.valueToTree(list), s.expiresAtMillis())
            );
        }

        persist();
        markKeyChanged(key);
        return value;
    }

    public synchronized List<String> listRange(
        String key,
        int start,
        int stop
    ) {
        Stored s = live(key);

        if (s == null) {
            return List.of();
        }

        ensureType(s, "list");
        List<String> list = readList(s);

        int n = list.size();
        int from = normalizeStart(start, n);
        int to = normalizeStop(stop, n);

        if (from >= n || to < 0 || from > to) {
            return List.of();
        }

        return List.copyOf(
            list.subList(from, Math.min(n, to + 1))
        );
    }

    public synchronized long listLength(String key) {
        Stored s = live(key);

        if (s == null) {
            return 0;
        }

        ensureType(s, "list");
        return readList(s).size();
    }

    // -------------------- HASH OPERATIONS --------------------

    public synchronized int hashSet(
        String key,
        Map<String, String> fields
    ) {
        Map<String, String> hash = hashForWrite(key);
        int added = 0;

        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (!hash.containsKey(entry.getKey())) {
                added++;
            }

            hash.put(entry.getKey(), entry.getValue());
        }

        put(
            key,
            "hash",
            mapper.valueToTree(hash),
            expiryOf(key)
        );

        return added;
    }

    public synchronized String hashGet(String key, String field) {
        Stored s = live(key);

        if (s == null) {
            return null;
        }

        ensureType(s, "hash");
        return readMap(s).get(field);
    }

    public synchronized Map<String, String> hashGetAll(String key) {
        Stored s = live(key);

        if (s == null) {
            return Map.of();
        }

        ensureType(s, "hash");
        return Map.copyOf(readMap(s));
    }

    // -------------------- SET OPERATIONS --------------------

    public synchronized int setAdd(
        String key,
        Collection<String> members
    ) {
        Set<String> set = setForWrite(key);
        int previousSize = set.size();

        set.addAll(members);

        put(
            key,
            "set",
            mapper.valueToTree(set),
            expiryOf(key)
        );

        return set.size() - previousSize;
    }

    public synchronized int setRemove(
        String key,
        Collection<String> members
    ) {
        Stored s = live(key);

        if (s == null) {
            return 0;
        }

        ensureType(s, "set");
        Set<String> set = readSet(s);
        int previousSize = set.size();

        set.removeAll(members);

        if (set.isEmpty()) {
            data.remove(key);
        } else {
            data.put(
                key,
                new Stored("set", mapper.valueToTree(set), s.expiresAtMillis())
            );
        }

        int removed = previousSize - set.size();
        if (removed > 0) {
            persist();
            markKeyChanged(key);
        }
        return removed;
    }

    public synchronized Set<String> setMembers(String key) {
        Stored s = live(key);

        if (s == null) {
            return Set.of();
        }

        ensureType(s, "set");

        return Collections.unmodifiableSet(new TreeSet<>(readSet(s)));
    }

    public synchronized int setCardinality(String key) {
        Stored s = live(key);

        if (s == null) {
            return 0;
        }

        ensureType(s, "set");
        return readSet(s).size();
    }

    // -------------------- SORTED SET OPERATIONS --------------------

    public synchronized int sortedSetAdd(
        String key,
        Map<String, Double> members
    ) {
        // Validate the complete input before changing the stored sorted set.
        if (members == null || members.isEmpty()) {
            throw new IllegalArgumentException(
                "at least one sorted-set member is required"
            );
        }

        for (Map.Entry<String, Double> entry : members.entrySet()) {
            if (entry == null || entry.getKey() == null) {
                throw new IllegalArgumentException(
                    "sorted-set member must not be null"
                );
            }

            Double score = entry.getValue();

            if (score == null || !Double.isFinite(score)) {
                throw new IllegalArgumentException(
                    "score is not a valid finite number"
                );
            }
        }

        Map<String, Double> sorted = sortedForWrite(key);
        int added = 0;

        for (Map.Entry<String, Double> entry : members.entrySet()) {
            if (!sorted.containsKey(entry.getKey())) {
                added++;
            }

            sorted.put(entry.getKey(), entry.getValue());
        }

        put(
            key,
            "zset",
            mapper.valueToTree(sorted),
            expiryOf(key)
        );

        return added;
    }

    public synchronized List<String> sortedSetRange(
        String key,
        int start,
        int stop
    ) {
        Stored s = live(key);

        if (s == null) {
            return List.of();
        }

        ensureType(s, "zset");
        Map<String, Double> sorted = readSorted(s);

        List<String> ordered = sorted.entrySet()
            .stream()
            .sorted(
                Map.Entry.<String, Double>comparingByValue()
                    .thenComparing(Map.Entry.comparingByKey())
            )
            .map(Map.Entry::getKey)
            .toList();

        int from = normalizeStart(start, ordered.size());
        int to = normalizeStop(stop, ordered.size());

        if (from >= ordered.size() || to < 0 || from > to) {
            return List.of();
        }

        return ordered.subList(
            from,
            Math.min(ordered.size(), to + 1)
        );
    }

    public synchronized int sortedSetCardinality(String key) {
        Stored s = live(key);

        if (s == null) {
            return 0;
        }

        ensureType(s, "zset");

        return readSorted(s).size();
    }


    // -------------------- WATCH / KEY VERSIONING --------------------

    /**
     * Capture versions for the supplied keys. Expired keys are purged first,
     * so a WATCH issued after expiration observes the key as absent.
     */
    public synchronized WatchState captureWatchState(Collection<String> keys) {
        Map<String, Long> versions = new LinkedHashMap<>();
        for (String key : keys) {
            live(key);
            versions.put(key, keyVersions.getOrDefault(key, 0L));
        }
        return new WatchState(flushVersion, versions);
    }

    /**
     * Must be called inside executeAtomically when checking EXEC. Expiration
     * is checked here even if no other command has touched the watched key.
     */
    public synchronized boolean hasWatchChanges(WatchState state) {
        Objects.requireNonNull(state, "state");
        for (String key : state.keyVersions().keySet()) {
            live(key);
        }
        if (state.flushVersion() != flushVersion) {
            return true;
        }
        for (Map.Entry<String, Long> entry : state.keyVersions().entrySet()) {
            if (!Objects.equals(
                    entry.getValue(),
                    keyVersions.getOrDefault(entry.getKey(), 0L))) {
                return true;
            }
        }
        return false;
    }

    private void markKeyChanged(String key) {
        keyVersions.merge(key, 1L, Long::sum);
    }

    // -------------------- METRICS --------------------

    public void recordCommand() {
        commands.increment();
    }

    public void recordConnection() {
        connections.increment();
    }

    public Map<String, Object> metrics() {
        return Map.of(
            "commandsProcessed", commands.sum(),
            "activeKeys", size(),
            "connectionsAccepted", connections.sum(),
            "uptimeSeconds",
            (System.currentTimeMillis() - startedAt) / 1000,
            "memoryUsedBytes",
            Runtime.getRuntime().totalMemory()
                - Runtime.getRuntime().freeMemory(),
            "persistenceFile",
            dumpPath == null
                ? "disabled (test/in-memory mode)"
                : dumpPath.toString()
        );
    }

    // -------------------- INTERNAL METHODS --------------------

    private void put(
        String key,
        String type,
        JsonNode value,
        long expiry
    ) {
        data.put(key, new Stored(type, value, expiry));
        persist();
        markKeyChanged(key);
    }

    private Stored live(String key) {
        Stored s = data.get(key);

        if (s != null
            && s.expiresAtMillis() > 0
            && System.currentTimeMillis() >= s.expiresAtMillis()) {

            if (data.remove(key, s)) {
                persist();
                markKeyChanged(key);
            }
            return null;
        }

        return s;
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis();
        List<String> expiredKeys = data.entrySet().stream()
            .filter(entry -> entry.getValue().expiresAtMillis() > 0
                && now >= entry.getValue().expiresAtMillis())
            .map(Map.Entry::getKey)
            .toList();

        if (!expiredKeys.isEmpty()) {
            expiredKeys.forEach(data::remove);
            persist();
            expiredKeys.forEach(this::markKeyChanged);
        }
    }

    private long expiryOf(String key) {
        Stored s = live(key);
        return s == null ? 0 : s.expiresAtMillis();
    }

    private void ensureType(Stored s, String expected) {
        if (s != null && !s.type().equals(expected)) {
            throw new IllegalArgumentException(
                "WRONGTYPE Operation against a key holding the wrong kind of value"
            );
        }
    }

    private List<String> listForWrite(String key) {
        Stored s = live(key);

        if (s == null) {
            return new ArrayList<>();
        }

        ensureType(s, "list");
        return readList(s);
    }

    private Map<String, String> hashForWrite(String key) {
        Stored s = live(key);

        if (s == null) {
            return new LinkedHashMap<>();
        }

        ensureType(s, "hash");
        return readMap(s);
    }

    private Set<String> setForWrite(String key) {
        Stored s = live(key);

        if (s == null) {
            return new LinkedHashSet<>();
        }

        ensureType(s, "set");
        return readSet(s);
    }

    private Map<String, Double> sortedForWrite(String key) {
        Stored s = live(key);

        if (s == null) {
            return new LinkedHashMap<>();
        }

        ensureType(s, "zset");
        return readSorted(s);
    }

    private List<String> readList(Stored s) {
        return mapper.convertValue(
            s.value(),
            new TypeReference<List<String>>() {}
        );
    }

    private Map<String, String> readMap(Stored s) {
        return mapper.convertValue(
            s.value(),
            new TypeReference<Map<String, String>>() {}
        );
    }

    private Set<String> readSet(Stored s) {
        return mapper.convertValue(
            s.value(),
            new TypeReference<Set<String>>() {}
        );
    }

    private Map<String, Double> readSorted(Stored s) {
        return mapper.convertValue(
            s.value(),
            new TypeReference<Map<String, Double>>() {}
        );
    }

    private int normalizeStart(int index, int size) {
        return index < 0
            ? Math.max(0, size + index)
            : index;
    }

    private int normalizeStop(int index, int size) {
        return index < 0
            ? size + index
            : index;
    }

    /**
     * Safely calculates an absolute expiration timestamp.
     * Rejects null, zero, negative, sub-millisecond and overflowing TTL values.
     */
    private long expiryTimestamp(Duration duration) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException("TTL must be positive");
        }

        try {
            long ttlMillis = duration.toMillis();

            if (ttlMillis <= 0) {
                throw new IllegalArgumentException(
                    "TTL must be at least 1 millisecond"
                );
            }

            return Math.addExact(System.currentTimeMillis(), ttlMillis);

        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("TTL is too large", e);
        }
    }

    // -------------------- PERSISTENCE --------------------

    private void persist() {
        if (dumpPath == null) {
            return;
        }

        Path tmp = null;

        try {
            Path parent = dumpPath.toAbsolutePath().getParent();

            if (parent != null) {
                Files.createDirectories(parent);
            }

            String prefix = dumpPath.getFileName().toString();
            if (prefix.length() < 3) {
                prefix = (prefix + "___").substring(0, 3);
            }

            // Use a unique temp file in the target directory. This avoids
            // collisions with stale temp files and concurrent writers' temp files.
            tmp = Files.createTempFile(parent, prefix + ".", ".tmp");

            mapper.writeValue(
                tmp.toFile(),
                new Dump(1, new TreeMap<>(data))
            );

            try {
                Files.move(
                    tmp,
                    dumpPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                );
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(
                    tmp,
                    dumpPath,
                    StandardCopyOption.REPLACE_EXISTING
                );
            }

            // Advance the rollback point only after the replacement succeeds.
            lastPersistedData.clear();
            lastPersistedData.putAll(data);

        } catch (IOException e) {
            // Public store operations are synchronized, so restoring this
            // snapshot cannot overwrite another operation on this instance.
            data.clear();
            data.putAll(lastPersistedData);

            throw new IllegalStateException(
                "Could not persist RedisX data: " + e.getMessage(),
                e
            );
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException cleanupError) {
                    // Preserve the original persistence result/exception.
                }
            }
        }
    }

    private void validateSnapshot(Dump dump) throws IOException {
        if (dump == null || dump.formatVersion() != 1) {
            throw new IOException(
                "Unsupported or missing dump format version"
            );
        }

        if (dump.keys() == null) {
            throw new IOException("Snapshot keys map is missing");
        }

        for (Map.Entry<String, Stored> entry : dump.keys().entrySet()) {
            String key = entry.getKey();
            Stored stored = entry.getValue();

            if (key == null || stored == null) {
                throw new IOException(
                    "Snapshot contains a null key or record"
                );
            }

            if (stored.type() == null || stored.value() == null) {
                throw new IOException(
                    "Snapshot contains a missing type or value"
                );
            }

            if (stored.expiresAtMillis() < 0) {
                throw new IOException(
                    "Snapshot contains a negative expiry timestamp"
                );
            }

            JsonNode value = stored.value();

            switch (stored.type()) {
                case "string" -> {
                    if (!value.isTextual()) {
                        throw new IOException(
                            "Invalid string value for key: " + key
                        );
                    }
                }

                case "list", "set" -> {
                    if (!value.isArray()) {
                        throw new IOException(
                            "Invalid collection value for key: " + key
                        );
                    }

                    for (JsonNode member : value) {
                        if (!member.isTextual()) {
                            throw new IOException(
                                "Invalid collection member for key: " + key
                            );
                        }
                    }
                }

                case "hash" -> {
                    if (!value.isObject()) {
                        throw new IOException(
                            "Invalid hash value for key: " + key
                        );
                    }

                    for (Map.Entry<String, JsonNode> field : value.properties()) {
                        if (!field.getValue().isTextual()) {
                            throw new IOException(
                                "Invalid hash field for key: " + key
                            );
                        }
                    }
                }

                case "zset" -> {
                    if (!value.isObject()) {
                        throw new IOException(
                            "Invalid sorted-set value for key: " + key
                        );
                    }

                    for (Map.Entry<String, JsonNode> member : value.properties()) {
                        JsonNode score = member.getValue();

                        if (!score.isNumber()
                                || !Double.isFinite(score.doubleValue())) {
                            throw new IOException(
                                "Invalid sorted-set score for key: " + key
                            );
                        }
                    }
                }

                default -> throw new IOException(
                    "Unsupported RedisX data type: " + stored.type()
                );
            }
        }
    }

    private void load() {
        if (dumpPath == null || !Files.exists(dumpPath)) {
            return;
        }

        try {
            Dump dump = mapper.readValue(
                dumpPath.toFile(),
                Dump.class
            );

            // Validate every record before changing the live keyspace.
            validateSnapshot(dump);

            // Recover into a temporary map so a bad record can never
            // leave a partially loaded keyspace.
            Map<String, Stored> recovered = new HashMap<>();
            long now = System.currentTimeMillis();

            dump.keys().forEach((key, stored) -> {
                if (stored.expiresAtMillis() == 0
                        || now < stored.expiresAtMillis()) {
                    recovered.put(key, stored);
                }
            });

            data.clear();
            data.putAll(recovered);
            lastPersistedData.clear();
            lastPersistedData.putAll(data);

        } catch (Exception e) {
            // Recovery starts from a clean keyspace.
            data.clear();
            lastPersistedData.clear();

            try {
                Path backup = dumpPath.resolveSibling(
                    dumpPath.getFileName()
                        + ".corrupt-"
                        + System.currentTimeMillis()
                );

                Files.move(
                    dumpPath,
                    backup,
                    StandardCopyOption.REPLACE_EXISTING
                );

                System.err.println(
                    "RedisX warning: invalid persistence file moved to "
                        + backup
                        + ". Starting with an empty keyspace. Cause: "
                        + e.getMessage()
                );

            } catch (IOException moveError) {
                throw new IllegalStateException(
                    "Could not recover invalid RedisX dump at " + dumpPath,
                    e
                );
            }
        }
    }
}
