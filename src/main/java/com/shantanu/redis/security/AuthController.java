package com.shantanu.redis.security;


import java.nio.charset.StandardCharsets;

import org.springframework.context.annotation.Profile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Profile("oracle")
public class AuthController {

    private final OracleUserService userService;
    private final LoginRateLimiter loginRateLimiter;

    public AuthController(
            OracleUserService userService,
            LoginRateLimiter loginRateLimiter) {
        this.userService = userService;
        this.loginRateLimiter = loginRateLimiter;
    }

    public record RegisterRequest(
        @NotBlank
        @Size(min = 3, max = 50)
        String username,

        @NotBlank
        @Email
        @Size(max = 254)
        String email,

        @NotBlank
        @Size(min = 12, max = 72)
        String password
    ) {
        @AssertTrue(message = "Password must not exceed 72 UTF-8 bytes")
        public boolean isPasswordWithinBcryptByteLimit() {
            return password == null
                || password.getBytes(StandardCharsets.UTF_8).length <= 72;
        }
    }

    public record LoginRequest(
        @NotBlank
        String username,

        @NotBlank
        String password
    ) {}

    @PostMapping("/register")
    public OracleUserService.RegistrationResponse register(
            @Valid @RequestBody RegisterRequest request) {

        return userService.register(
            request.username(),
            request.email(),
            request.password()
        );
    }

    @PostMapping("/login")
    public OracleUserService.LoginResponse login(
            @Valid @RequestBody LoginRequest request,
            jakarta.servlet.http.HttpServletRequest httpRequest) {

        String clientIp = httpRequest.getRemoteAddr();
        String username = request.username().trim();

        java.time.Duration remaining =
            loginRateLimiter.remainingLockout(clientIp, username);

        if (!remaining.isZero()) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                "Too many failed login attempts. Try again later."
            );
        }

        try {
            OracleUserService.LoginResponse response =
                userService.login(username, request.password());

            loginRateLimiter.recordSuccess(clientIp, username);
            return response;

        } catch (org.springframework.web.server.ResponseStatusException exception) {
            if (exception.getStatusCode().value()
                    == org.springframework.http.HttpStatus.UNAUTHORIZED.value()) {
                loginRateLimiter.recordFailure(clientIp, username);
            }
            throw exception;
        }
    }
}
