package com.shantanu.redis.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import com.shantanu.redis.api.GlobalExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class AuthControllerRateLimitTest {

    private OracleUserService userService;
    private LoginRateLimiter rateLimiter;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        userService = mock(OracleUserService.class);
        rateLimiter = new LoginRateLimiter();

        when(userService.login(anyString(), anyString()))
            .thenThrow(unauthorized());

        mvc = MockMvcBuilders
            .standaloneSetup(new AuthController(userService, rateLimiter))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
    }

    @Test
    void fifthFailedLoginActivatesLockoutAndNextRequestReturns429()
            throws Exception {

        for (int i = 0; i < 5; i++) {
            performLogin("127.0.0.1", "admin", "wrong")
                .andExpect(status().isUnauthorized());
        }

        performLogin("127.0.0.1", "admin", "wrong")
            .andExpect(status().isTooManyRequests());

        verify(userService, times(5)).login("admin", "wrong");
    }

    @Test
    void lockedClientDoesNotReachUserService() throws Exception {

        for (int i = 0; i < 5; i++) {
            performLogin("127.0.0.1", "admin", "wrong")
                .andExpect(status().isUnauthorized());
        }

        clearInvocations(userService);

        performLogin("127.0.0.1", "admin", "wrong")
            .andExpect(status().isTooManyRequests());

        verifyNoInteractionsAfterReset();
    }

    @Test
    void successfulLoginClearsPreviousFailures() throws Exception {

        for (int i = 0; i < 4; i++) {
            performLogin("127.0.0.1", "admin", "wrong")
                .andExpect(status().isUnauthorized());
        }

        OracleUserService.LoginResponse response =
            new OracleUserService.LoginResponse(
                "test-token",
                "Bearer",
                3600,
                "admin",
                "admin@example.com",
                "ADMIN"
            );

        doReturn(response)
            .when(userService).login("admin", "correct");

        performLogin("127.0.0.1", "admin", "correct")
            .andExpect(status().isOk());

        for (int i = 0; i < 5; i++) {
            performLogin("127.0.0.1", "admin", "wrong")
                .andExpect(status().isUnauthorized());
        }

        performLogin("127.0.0.1", "admin", "wrong")
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void differentClientIpHasIndependentLockout() throws Exception {

        for (int i = 0; i < 5; i++) {
            performLogin("127.0.0.1", "admin", "wrong")
                .andExpect(status().isUnauthorized());
        }

        performLogin("127.0.0.2", "admin", "wrong")
            .andExpect(status().isUnauthorized());

        performLogin("127.0.0.1", "admin", "wrong")
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void differentUsernameHasIndependentLockout() throws Exception {

        for (int i = 0; i < 5; i++) {
            performLogin("127.0.0.1", "admin", "wrong")
                .andExpect(status().isUnauthorized());
        }

        performLogin("127.0.0.1", "another-user", "wrong")
            .andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions performLogin(
            String ip, String username, String password) throws Exception {

        RequestPostProcessor remoteAddress = request -> {
            request.setRemoteAddr(ip);
            return request;
        };

        String json = """
            {
              "username": "%s",
              "password": "%s"
            }
            """.formatted(username, password);

        return mvc.perform(post("/api/auth/login")
            .with(remoteAddress)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
    }

    private ResponseStatusException unauthorized() {
        return new ResponseStatusException(
            org.springframework.http.HttpStatus.UNAUTHORIZED,
            "Invalid username or password"
        );
    }

    private void verifyNoInteractionsAfterReset() {
        verifyNoInteractions(userService);
    }
}
