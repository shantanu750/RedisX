package com.shantanu.redis.api;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.security.StandaloneSecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@WebMvcTest(RedisController.class)
@Import({GlobalExceptionHandler.class, StandaloneSecurityConfiguration.class})
class RedisControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RedisStore store;

    @MockitoBean
    private TcpServerRunner tcpServer;

    @Test
    void putKeyShouldStoreValueAndReturnOk() throws Exception {
        String body = """
            {
              "key": "city",
              "value": "Hyderabad"
            }
            """;

        mockMvc.perform(put("/api/keys")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OK"))
            .andExpect(jsonPath("$.key").value("city"));

        verify(store).set("city", "Hyderabad");
    }

    @Test
    void putKeyShouldRejectBlankKey() throws Exception {
        String body = """
            {
              "key": " ",
              "value": "Hyderabad"
            }
            """;

        mockMvc.perform(put("/api/keys")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isBadRequest());
    }

    @Test
    void putKeyShouldRejectNonPositiveTtl() throws Exception {
        String body = """
            {
              "key": "city",
              "value": "Hyderabad",
              "ttlSeconds": 0
            }
            """;

        mockMvc.perform(put("/api/keys")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isBadRequest());
    }

    @Test
    void getKeyShouldReturnValueAndTtl() throws Exception {
        when(store.get("city")).thenReturn("Hyderabad");
        when(store.ttl("city")).thenReturn(120L);

        mockMvc.perform(get("/api/keys/city"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.key").value("city"))
            .andExpect(jsonPath("$.value").value("Hyderabad"))
            .andExpect(jsonPath("$.ttlSeconds").value(120));
    }

    @Test
    void getMissingKeyShouldReturnNotFound() throws Exception {
        when(store.get("missing")).thenReturn(null);

        mockMvc.perform(get("/api/keys/missing"))
            .andExpect(status().isNotFound());
    }

    @Test
    void deleteKeyShouldReturnDeletionResult() throws Exception {
        when(store.delete("city")).thenReturn(true);

        mockMvc.perform(delete("/api/keys/city"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deleted").value(true));

        verify(store).delete("city");
    }

    @Test
    void commandEndpointShouldExecutePing() throws Exception {
        String body = """
            {
              "args": ["PING"]
            }
            """;

        mockMvc.perform(post("/api/commands")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.response").value(
                org.hamcrest.Matchers.startsWith("+PONG")
            ));
    }

    @Test
    void commandEndpointShouldRejectEmptyArguments() throws Exception {
        String body = """
            {
              "args": []
            }
            """;

        mockMvc.perform(post("/api/commands")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isBadRequest());
    }

    @Test
    void malformedJsonShouldReturnBadRequest() throws Exception {
        mockMvc.perform(put("/api/keys")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ invalid json"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void statsEndpointShouldReturnStoreKeyCount() throws Exception {
        when(store.size()).thenReturn(3);

        mockMvc.perform(get("/api/stats"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.keyCount").value(3))
            .andExpect(jsonPath("$.protocol").value("RESP2"));
    }

    @Test
    void flushEndpointShouldClearDatabase() throws Exception {
        mockMvc.perform(delete("/api/database"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OK"));

        verify(store).clear();
    }
}
