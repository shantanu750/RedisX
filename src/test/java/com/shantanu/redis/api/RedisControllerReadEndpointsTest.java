package com.shantanu.redis.api;

import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Set;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.security.StandaloneSecurityConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@WebMvcTest(RedisController.class)
@Import(StandaloneSecurityConfiguration.class)
class RedisControllerReadEndpointsTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RedisStore store;

    @MockitoBean
    private TcpServerRunner tcpServer;

    @Test
    void keysEndpointShouldReturnStringSnapshot() throws Exception {
        when(store.snapshot()).thenReturn(Map.of(
            "city", "Hyderabad",
            "language", "Java"
        ));

        mockMvc.perform(get("/api/keys"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.city").value("Hyderabad"))
            .andExpect(jsonPath("$.language").value("Java"));

        verify(store).snapshot();
    }

    @Test
    void keyDetailsEndpointShouldReturnMetadata() throws Exception {
        when(store.keyDetails()).thenReturn(Map.of(
            "city", Map.of("type", "string", "ttlSeconds", -1),
            "tasks", Map.of("type", "list", "ttlSeconds", -1)
        ));

        mockMvc.perform(get("/api/key-details"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.city.type").value("string"))
            .andExpect(jsonPath("$.tasks.type").value("list"));
    }

    @Test
    void fullKeyDetailsEndpointShouldReturnValuesAndTypes() throws Exception {
        when(store.keyDetailsWithValues()).thenReturn(Map.of(
            "city", Map.of(
                "type", "string",
                "value", "Hyderabad",
                "ttlSeconds", -1
            ),
            "skills", Map.of(
                "type", "set",
                "value", Set.of("Java", "Redis"),
                "ttlSeconds", -1
            )
        ));

        mockMvc.perform(get("/api/key-details/full"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.city.type").value("string"))
            .andExpect(jsonPath("$.city.value").value("Hyderabad"))
            .andExpect(jsonPath("$.skills.type").value("set"))
            .andExpect(jsonPath("$.skills.value").isArray());
    }

    @Test
    void metricsEndpointShouldReturnStoreMetrics() throws Exception {
        when(store.metrics()).thenReturn(Map.of(
            "commandsProcessed", 12,
            "activeKeys", 3,
            "connectionsAccepted", 2,
            "uptimeSeconds", 40
        ));

        mockMvc.perform(get("/api/metrics"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.commandsProcessed").value(12))
            .andExpect(jsonPath("$.activeKeys").value(3))
            .andExpect(jsonPath("$.connectionsAccepted").value(2));
    }

    @Test
    void healthEndpointShouldReturnUpWhenTcpServerIsRunning() throws Exception {
        when(tcpServer.isRunning()).thenReturn(true);
        when(tcpServer.getState())
            .thenReturn(TcpServerRunner.ListenerState.RUNNING);
        when(tcpServer.getPort()).thenReturn(6380);

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.service").value("RedisX"))
            .andExpect(jsonPath("$.tcpPort").value(6380))
            .andExpect(jsonPath("$.tcpStatus").value("RUNNING"));
    }

    @Test
    void healthEndpointShouldReturnUnavailableWhenTcpServerIsStopped() throws Exception {
        when(tcpServer.isRunning()).thenReturn(false);
        when(tcpServer.getState())
            .thenReturn(TcpServerRunner.ListenerState.STOPPED);
        when(tcpServer.getPort()).thenReturn(6380);
        when(tcpServer.getFailureReason()).thenReturn(null);

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.status").value("DOWN"))
            .andExpect(jsonPath("$.tcpStatus").value("STOPPED"));
    }

    @Test
    void healthEndpointShouldExposeFailureReasonWhenPresent() throws Exception {
        when(tcpServer.isRunning()).thenReturn(false);
        when(tcpServer.getState())
            .thenReturn(TcpServerRunner.ListenerState.FAILED);
        when(tcpServer.getPort()).thenReturn(6380);
        when(tcpServer.getFailureReason()).thenReturn("Address already in use");

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.status").value("DOWN"))
            .andExpect(jsonPath("$.tcpError").value("Address already in use"));
    }
}
