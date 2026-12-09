package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class RedisStoreTtlTest {

    @Test
    void persistentKeyReportsMinusOne() {
        RedisStore store = new RedisStore();

        store.set("a", "b");

        assertEquals(-1, store.ttl("a"));
    }

    @Test
    void missingKeyReportsMinusTwo() {
        assertEquals(-2, new RedisStore().ttl("missing"));
    }

    @Test
    void expiresKey() throws Exception {
        RedisStore store = new RedisStore();

        store.set("short", "v", Duration.ofMillis(100));

        Thread.sleep(200);

        assertNull(store.get("short"));
        assertEquals(-2, store.ttl("short"));
    }

    @Test
    void persistRemovesExpiration() {
        RedisStore store = new RedisStore();

        store.set("a", "b", Duration.ofSeconds(30));

        assertTrue(store.persist("a"));
        assertEquals(-1, store.ttl("a"));
    }

    @Test
    void rejectsSubMillisecondTtl() {
        RedisStore store = new RedisStore();

        assertThrows(
            IllegalArgumentException.class,
            () -> store.set("tiny", "value", Duration.ofNanos(1))
        );

        assertFalse(store.exists("tiny"));
    }

    @Test
    void rejectsExtremelyLargeTtl() {
        RedisStore store = new RedisStore();

        assertThrows(
            IllegalArgumentException.class,
            () -> store.set(
                "huge",
                "value",
                Duration.ofSeconds(Long.MAX_VALUE)
            )
        );

        assertFalse(store.exists("huge"));
    }

    @Test
    void rejectsTtlTimestampOverflow() {
        RedisStore store = new RedisStore();

        assertThrows(
            IllegalArgumentException.class,
            () -> store.set(
                "overflow",
                "value",
                Duration.ofMillis(Long.MAX_VALUE)
            )
        );

        assertFalse(store.exists("overflow"));
    }

    @Test
    void failedExpireDoesNotChangeExistingKey() {
        RedisStore store = new RedisStore();

        store.set("existing", "value");

        assertThrows(
            IllegalArgumentException.class,
            () -> store.expire(
                "existing",
                Duration.ofMillis(Long.MAX_VALUE)
            )
        );

        assertEquals("value", store.get("existing"));
        assertEquals(-1, store.ttl("existing"));
    }

    @Test
    void zeroTtlRemovesExistingKey() {
        RedisStore store = new RedisStore();

        store.set("existing", "value");

        assertTrue(store.expire("existing", Duration.ZERO));
        assertFalse(store.exists("existing"));
    }

    @Test
    void negativeTtlRemovesExistingKey() {
        RedisStore store = new RedisStore();

        store.set("existing", "value");

        assertTrue(store.expire("existing", Duration.ofSeconds(-1)));
        assertFalse(store.exists("existing"));
    }

    @Test
    void expireReturnsFalseForMissingKey() {
        RedisStore store = new RedisStore();

        assertFalse(store.expire("missing", Duration.ofSeconds(5)));
        assertEquals(-2, store.ttl("missing"));
    }

    @Test
    void persistReturnsFalseForMissingOrPersistentKey() {
        RedisStore store = new RedisStore();

        assertFalse(store.persist("missing"));

        store.set("persistent", "value");

        assertFalse(store.persist("persistent"));
        assertEquals(-1, store.ttl("persistent"));
    }

    @Test
    void positiveExpireSetsOrRefreshesExpiration() {
        RedisStore store = new RedisStore();

        store.set("key", "value");

        assertTrue(store.expire("key", Duration.ofSeconds(20)));

        long ttl = store.ttl("key");
        assertTrue(ttl >= 18 && ttl <= 20, "Unexpected TTL: " + ttl);
    }

    @Test
    void stringMutationsPreserveExistingTtl() {
        RedisStore store = new RedisStore();

        store.set("append", "a", Duration.ofSeconds(20));
        store.set("increment", "1", Duration.ofSeconds(20));

        assertEquals(2, store.append("append", "b"));
        assertEquals(2, store.increment("increment"));

        assertTrue(store.ttl("append") > 0);
        assertTrue(store.ttl("increment") > 0);
    }

    @Test
    void collectionMutationsPreserveExistingTtl() {
        RedisStore store = new RedisStore();

        store.set("list", "placeholder", Duration.ofSeconds(20));
        store.set("hash", "placeholder", Duration.ofSeconds(20));
        store.set("set", "placeholder", Duration.ofSeconds(20));
        store.set("zset", "placeholder", Duration.ofSeconds(20));

        // Replace each value with its collection type, then assign a TTL.
        store.delete("list");
        store.delete("hash");
        store.delete("set");
        store.delete("zset");

        store.listPush("list", false, List.of("one"));
        store.hashSet("hash", Map.of("field", "value"));
        store.setAdd("set", Set.of("member"));
        store.sortedSetAdd("zset", Map.of("member", 1.0));

        assertTrue(store.expire("list", Duration.ofSeconds(20)));
        assertTrue(store.expire("hash", Duration.ofSeconds(20)));
        assertTrue(store.expire("set", Duration.ofSeconds(20)));
        assertTrue(store.expire("zset", Duration.ofSeconds(20)));

        store.listPush("list", false, List.of("two"));
        store.hashSet("hash", Map.of("field2", "value2"));
        store.setAdd("set", Set.of("member2"));
        store.sortedSetAdd("zset", Map.of("member2", 2.0));

        assertTrue(store.ttl("list") > 0);
        assertTrue(store.ttl("hash") > 0);
        assertTrue(store.ttl("set") > 0);
        assertTrue(store.ttl("zset") > 0);
    }

    @Test
    void expiredCollectionKeyIsRemovedWhenAccessed() throws Exception {
        RedisStore store = new RedisStore();

        store.listPush("list", false, List.of("value"));
        assertTrue(store.expire("list", Duration.ofMillis(100)));

        Thread.sleep(200);

        assertEquals(List.of(), store.listRange("list", 0, -1));
        assertEquals(-2, store.ttl("list"));
    }
}
