package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.Test;

class RedisStoreKeyDetailsTest {

    @Test
    void keyDetailsMustIncludeValuesForAllFiveDataTypes() {

        RedisStore store = new RedisStore();

        store.set("city", "Hyderabad");

        store.listPush(
            "queue",
            false,
            List.of("one", "two")
        );

        store.hashSet(
            "user",
            Map.of("name", "Ada", "city", "London")
        );

        store.setAdd(
            "tags",
            List.of("redis", "java")
        );

        store.sortedSetAdd(
            "scores",
            Map.of("Ada", 9.0, "Grace", 10.0)
        );

        Map<String, Object> details =
            store.keyDetailsWithValues();

        assertEquals(5, details.size());

        // String
        Map<?, ?> city = (Map<?, ?>) details.get("city");
        assertEquals("string", city.get("type"));
        assertEquals("Hyderabad", city.get("value"));
        assertEquals(-1L, city.get("ttlSeconds"));

        // List
        Map<?, ?> queue = (Map<?, ?>) details.get("queue");
        assertEquals("list", queue.get("type"));
        assertEquals(
            List.of("one", "two"),
            queue.get("value")
        );

        // Hash
        Map<?, ?> user = (Map<?, ?>) details.get("user");
        assertEquals("hash", user.get("type"));

        Map<?, ?> hashValue = (Map<?, ?>) user.get("value");
        assertEquals("Ada", hashValue.get("name"));
        assertEquals("London", hashValue.get("city"));

        // Set
        Map<?, ?> tags = (Map<?, ?>) details.get("tags");
        assertEquals("set", tags.get("type"));
        assertEquals(
            List.of("java", "redis"),
            new ArrayList<>((Set<?>) tags.get("value"))
        );

        // Sorted set
        Map<?, ?> scores = (Map<?, ?>) details.get("scores");
        assertEquals("zset", scores.get("type"));

        Map<?, ?> sortedValue = (Map<?, ?>) scores.get("value");
        assertEquals(9.0, ((Number) sortedValue.get("Ada")).doubleValue());
        assertEquals(10.0, ((Number) sortedValue.get("Grace")).doubleValue());
    }
}