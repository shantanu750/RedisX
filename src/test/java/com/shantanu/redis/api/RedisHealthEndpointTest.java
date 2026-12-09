
package com.shantanu.redis.api;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.api.TcpServerRunner.ListenerState;
import com.shantanu.redis.oracle.OracleAuditService;

class RedisHealthEndpointTest {

    private MockMvc mockMvc;

    private TcpServerRunner tcpServer;

    @BeforeEach
    void setUp() {

        RedisStore store = mock(RedisStore.class);

        @SuppressWarnings("unchecked")
        ObjectProvider<OracleAuditService> audit =
            mock(ObjectProvider.class);

        tcpServer = mock(TcpServerRunner.class);

        RedisController controller =
            new RedisController(store, audit, tcpServer);

        mockMvc = MockMvcBuilders
            .standaloneSetup(controller)
            .build();
    }

    @Test
    void healthShouldReturnUpWhenTcpListenerIsRunning()
            throws Exception {

        when(tcpServer.isRunning()).thenReturn(true);
        when(tcpServer.getState()).thenReturn(ListenerState.RUNNING);
        when(tcpServer.getPort()).thenReturn(6380);
        when(tcpServer.getFailureReason()).thenReturn(null);

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.service").value("RedisX"))
            .andExpect(jsonPath("$.tcpPort").value(6380))
            .andExpect(jsonPath("$.tcpStatus").value("RUNNING"))
            .andExpect(jsonPath("$.tcpError").doesNotExist());
    }

    @Test
    void healthShouldReturnStartingWhenTcpListenerIsStarting()
            throws Exception {

        when(tcpServer.isRunning()).thenReturn(false);
        when(tcpServer.getState()).thenReturn(ListenerState.STARTING);
        when(tcpServer.getPort()).thenReturn(6380);
        when(tcpServer.getFailureReason()).thenReturn(null);

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.status").value("STARTING"))
            .andExpect(jsonPath("$.service").value("RedisX"))
            .andExpect(jsonPath("$.tcpPort").value(6380))
            .andExpect(jsonPath("$.tcpStatus").value("STARTING"))
            .andExpect(jsonPath("$.tcpError").doesNotExist());
    }

    @Test
    void healthShouldReturnDownWhenTcpListenerFails()
            throws Exception {

        when(tcpServer.isRunning()).thenReturn(false);
        when(tcpServer.getState()).thenReturn(ListenerState.FAILED);
        when(tcpServer.getPort()).thenReturn(6380);
        when(tcpServer.getFailureReason())
            .thenReturn("Address already in use");

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.status").value("DOWN"))
            .andExpect(jsonPath("$.service").value("RedisX"))
            .andExpect(jsonPath("$.tcpPort").value(6380))
            .andExpect(jsonPath("$.tcpStatus").value("FAILED"))
            .andExpect(jsonPath("$.tcpError")
                .value("Address already in use"));
    }

    @Test
    void healthShouldReturnDownWhenTcpListenerIsStopped()
            throws Exception {

        when(tcpServer.isRunning()).thenReturn(false);
        when(tcpServer.getState()).thenReturn(ListenerState.STOPPED);
        when(tcpServer.getPort()).thenReturn(6380);
        when(tcpServer.getFailureReason()).thenReturn(null);

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.status").value("DOWN"))
            .andExpect(jsonPath("$.service").value("RedisX"))
            .andExpect(jsonPath("$.tcpPort").value(6380))
            .andExpect(jsonPath("$.tcpStatus").value("STOPPED"))
            .andExpect(jsonPath("$.tcpError").doesNotExist());
    }
}
