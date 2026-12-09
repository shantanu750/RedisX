package com.shantanu.redis.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.shantanu.redis.RedisStore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "redisx.persistence.file=target/test-data/redisx-rest-real-store-test.json"
})
@AutoConfigureMockMvc
class RedisControllerRealStoreIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    /*
     * This is the real RedisStore bean created by RedisXApplication.
     * Only the TCP listener is mocked so this test does not bind port 6380.
     */
    @Autowired
    private RedisStore store;

    @MockitoBean
    private TcpServerRunner tcpServer;

    private String key;

    @BeforeEach
    void setUp() {
        key = "rest-integration-" + UUID.randomUUID();
        store.delete(key);
    }

    @AfterEach
    void cleanUp() {
        store.delete(key);
    }

    @Test
    void shouldCreateReadAndDeleteKeyThroughHttpUsingRealStore()
        throws Exception {

        // 1. Create a key through the actual REST endpoint.
        mockMvc.perform(put("/api/keys")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "key": "%s",
                      "value": "RedisX real-store integration"
                    }
                    """.formatted(key)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OK"))
            .andExpect(jsonPath("$.key").value(key));

        // Confirm the controller wrote to the real RedisStore bean.
        org.junit.jupiter.api.Assertions.assertEquals(
            "RedisX real-store integration",
            store.get(key)
        );

        // 2. Read the same key through HTTP.
        mockMvc.perform(get("/api/keys/{key}", key))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.key").value(key))
            .andExpect(jsonPath("$.value")
                .value("RedisX real-store integration"))
            .andExpect(jsonPath("$.ttlSeconds").value(-1));

        // 3. Delete the key through HTTP.
        mockMvc.perform(delete("/api/keys/{key}", key))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deleted").value(true));

        // 4. Verify it is absent from the real store and REST API.
        org.junit.jupiter.api.Assertions.assertNull(store.get(key));

        mockMvc.perform(get("/api/keys/{key}", key))
            .andExpect(status().isNotFound());
    }
}
