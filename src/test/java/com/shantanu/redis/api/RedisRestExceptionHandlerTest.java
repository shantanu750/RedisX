package com.shantanu.redis.api;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.oracle.OracleAuditService;
import java.util.function.Consumer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;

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

    @Test
    void databaseUnavailableReturnsServiceUnavailable() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/auth/login");

        var response = handler.handleDatabaseUnavailable(
            new DataAccessResourceFailureException("private database connection detail"),
            request
        );

        org.junit.jupiter.api.Assertions.assertEquals(
            HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode()
        );
        org.junit.jupiter.api.Assertions.assertEquals(
            "Database service is temporarily unavailable",
            response.getBody().message()
        );
        org.junit.jupiter.api.Assertions.assertFalse(
            response.getBody().message().contains("private database connection detail")
        );
    }

    @Test
    void auditFailureDoesNotBreakRedisCommand() throws Exception {
        OracleAuditService auditService = mock(OracleAuditService.class);
        doAnswer(invocation -> {
            Consumer<OracleAuditService> callback = invocation.getArgument(0);
            callback.accept(auditService);
            return null;
        }).when(audit).ifAvailable(any());
        doThrow(new RuntimeException("simulated Oracle outage"))
            .when(auditService).record("PING");

        mvc.perform(post("/api/commands")
                .contentType("application/json")
                .content("{\"args\":[\"PING\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.response").value(org.hamcrest.Matchers.startsWith("+PONG")));

        verify(auditService).record("PING");
    }
}
