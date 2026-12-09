package com.shantanu.redis.api;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.oracle.OracleAuditService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RedisRestExceptionHandlerTest {

    private RedisStore store;
    private TcpServerRunner tcpServer;
    private ObjectProvider<OracleAuditService> audit;
    private MockMvc mvc;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        store = mock(RedisStore.class);
        tcpServer = mock(TcpServerRunner.class);
        audit = mock(ObjectProvider.class);

        RedisController controller = new RedisController(store, audit, tcpServer);
        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
    }

    @Test
    void blankKeyReturnsBadRequest() throws Exception {
        mvc.perform(put("/api/keys")
                .contentType("application/json")
                .content("{\"key\":\"  \",\"value\":\"v\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.path").value("/api/keys"));

        verifyNoInteractions(store);
    }

    @Test
    void malformedJsonReturnsBadRequest() throws Exception {
        mvc.perform(put("/api/keys")
                .contentType("application/json")
                .content("{not-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Malformed or missing JSON request body"));
    }

    @Test
    void nonPositiveTtlReturnsBadRequest() throws Exception {
        mvc.perform(put("/api/keys")
                .contentType("application/json")
                .content("{\"key\":\"name\",\"value\":\"value\",\"ttlSeconds\":0}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("ttlSeconds must be positive"));

        verifyNoInteractions(store);
    }

    @Test
    void missingKeyReturnsNotFound() throws Exception {
        when(store.get("missing")).thenReturn(null);

        mvc.perform(get("/api/keys/missing"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.message").value("Key not found or key is not a string"));
    }

    @Test
    void illegalArgumentReturnsBadRequest() throws Exception {
        doThrow(new IllegalArgumentException("TTL is too large"))
            .when(store).set(eq("name"), eq("value"), any());

        mvc.perform(put("/api/keys")
                .contentType("application/json")
                .content("{\"key\":\"name\",\"value\":\"value\",\"ttlSeconds\":9223372036854775807}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("TTL is too large"));
    }

    @Test
    void storageFailureReturnsSafeInternalServerError() throws Exception {
        doThrow(new IllegalStateException("disk path contains private details"))
            .when(store).set("name", "value");

        mvc.perform(put("/api/keys")
                .contentType("application/json")
                .content("{\"key\":\"name\",\"value\":\"value\"}"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.message").value("A server-side storage or application error occurred"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private details"))));
    }

    @Test
    void unknownRedisCommandKeepsExistingRespResponseContract() throws Exception {
        mvc.perform(post("/api/commands")
                .contentType("application/json")
                .content("{\"args\":[\"NOT_A_COMMAND\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.response").value("-ERR unknown command\r\n"));
    }
}
