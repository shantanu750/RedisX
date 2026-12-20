package com.shantanu.redis.security;

import org.springframework.test.context.ContextConfiguration;
import com.shantanu.redis.api.RedisXApplication;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.api.GlobalExceptionHandler;
import com.shantanu.redis.api.RedisController;
import com.shantanu.redis.api.TcpServerRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@ContextConfiguration(classes = RedisXApplication.class)
@AutoConfigureMockMvc
@WebMvcTest(
    controllers = RedisController.class,
    properties = {
        "spring.profiles.active=oracle",
        "REDISX_JWT_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    }
)
@Import({OracleSecurityConfiguration.class, GlobalExceptionHandler.class})
class OracleHttpSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtAuthenticationConverter jwtAuthenticationConverter;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private RedisStore store;

    @MockitoBean
    private TcpServerRunner tcpServer;

    @Test
    void healthEndpointIsPublic() throws Exception {
        when(tcpServer.isRunning()).thenReturn(true);
        when(tcpServer.getState())
            .thenReturn(TcpServerRunner.ListenerState.RUNNING);
        when(tcpServer.getPort()).thenReturn(TcpServerRunner.TCP_PORT);
        when(tcpServer.getFailureReason()).thenReturn(null);

        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk());
    }

    @Test
    void protectedEndpointRejectsMissingBearerToken() throws Exception {
        mockMvc.perform(get("/api/stats"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpointRejectsInvalidBearerToken() throws Exception {
        doThrow(new BadJwtException("Invalid test token"))
            .when(jwtDecoder).decode("invalid-token");

        mockMvc.perform(get("/api/stats")
                .header("Authorization", "Bearer invalid-token"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void userCanAccessProtectedReadEndpoint() throws Exception {
        when(store.size()).thenReturn(3);

        mockMvc.perform(get("/api/stats").with(jwt()
                .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
            .andExpect(status().isOk());
    }

    @Test
    void userCannotDeleteDatabase() throws Exception {
        mockMvc.perform(delete("/api/database").with(jwt()
                .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
            .andExpect(status().isForbidden());
    }

    @Test
    void adminCanDeleteDatabase() throws Exception {
        mockMvc.perform(delete("/api/database").with(jwt()
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
            .andExpect(status().isOk());

        verify(store).clear();
    }

    @Test
    void jwtRolesClaimIsMappedToRoleAuthorities() {
        Jwt userJwt = Jwt.withTokenValue("user-token")
            .header("alg", "none")
            .subject("ordinary-user")
            .claim("roles", List.of("USER"))
            .build();

        Jwt adminJwt = Jwt.withTokenValue("admin-token")
            .header("alg", "none")
            .subject("administrator")
            .claim("roles", List.of("ADMIN"))
            .build();

        AbstractAuthenticationToken userAuthentication =
            jwtAuthenticationConverter.convert(userJwt);

        AbstractAuthenticationToken adminAuthentication =
            jwtAuthenticationConverter.convert(adminJwt);

        org.junit.jupiter.api.Assertions.assertNotNull(userAuthentication);
        org.junit.jupiter.api.Assertions.assertNotNull(adminAuthentication);

        org.junit.jupiter.api.Assertions.assertTrue(
            userAuthentication.getAuthorities().contains(
                new SimpleGrantedAuthority("ROLE_USER")));

        org.junit.jupiter.api.Assertions.assertTrue(
            adminAuthentication.getAuthorities().contains(
                new SimpleGrantedAuthority("ROLE_ADMIN")));
    }
}
