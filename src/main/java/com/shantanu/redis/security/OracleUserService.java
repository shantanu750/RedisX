package com.shantanu.redis.security;


import org.springframework.context.annotation.Profile;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("oracle")
public class OracleUserService {

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final long expirationMinutes;

    public OracleUserService(
            JdbcTemplate jdbc,
            PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder,
            @Value("${redisx.security.jwt.expiration-minutes:60}")
            long expirationMinutes) {

        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.expirationMinutes = expirationMinutes;

        if (expirationMinutes < 1) {
            throw new IllegalArgumentException(
                "JWT expiration must be at least one minute"
            );
        }
    }

    public RegistrationResponse register(
            String username,
            String email,
            String password) {

        String normalizedUsername = username.trim();
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

        String passwordHash = passwordEncoder.encode(password);

        try {
            jdbc.update("""
                INSERT INTO REDISX_USERS
                    (USERNAME, EMAIL, PASSWORD_HASH, ROLE, ENABLED)
                VALUES (?, ?, ?, 'USER', 'Y')
                """,
                normalizedUsername,
                normalizedEmail,
                passwordHash
            );
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Username or email is already registered"
            );
        }

        return new RegistrationResponse(
            normalizedUsername,
            normalizedEmail,
            "USER",
            "Registration successful"
        );
    }

    public LoginResponse login(String username, String password) {

        List<UserAccount> users = jdbc.query("""
            SELECT USER_ID, USERNAME, EMAIL,
                   PASSWORD_HASH, ROLE, ENABLED
            FROM REDISX_USERS
            WHERE LOWER(USERNAME) = LOWER(?)
            """,
            (rs, rowNum) -> new UserAccount(
                rs.getLong("USER_ID"),
                rs.getString("USERNAME"),
                rs.getString("EMAIL"),
                rs.getString("PASSWORD_HASH"),
                rs.getString("ROLE"),
                rs.getString("ENABLED")
            ),
            username.trim()
        );

        if (users.isEmpty()) {
            throw invalidCredentials();
        }

        UserAccount user = users.get(0);

        if (!"Y".equalsIgnoreCase(user.enabled())
                || !passwordEncoder.matches(
                    password,
                    user.passwordHash())) {
            throw invalidCredentials();
        }

        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(
            expirationMinutes * 60
        );

        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer("redisx")
            .audience(List.of("redisx-api"))
            .subject(user.username())
            .issuedAt(issuedAt)
            .expiresAt(expiresAt)
            .claim("roles", List.of(user.role()))
            .claim("userId", user.id())
            .build();

        JwsHeader headers = JwsHeader
            .with(MacAlgorithm.HS256)
            .type("JWT")
            .build();

        String token = jwtEncoder.encode(
            JwtEncoderParameters.from(headers, claims)
        ).getTokenValue();

        return new LoginResponse(
            token,
            "Bearer",
            expirationMinutes * 60,
            user.username(),
            user.email(),
            user.role()
        );
    }

    private ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(
            HttpStatus.UNAUTHORIZED,
            "Invalid username or password"
        );
    }

    
    public TcpIdentity authenticateTcp(String username, String password) {

        if (username == null || username.isBlank()
                || password == null || password.isBlank()) {
            throw invalidCredentials();
        }

        List<UserAccount> users = jdbc.query("""
            SELECT USER_ID, USERNAME, EMAIL,
                   PASSWORD_HASH, ROLE, ENABLED
            FROM REDISX_USERS
            WHERE LOWER(USERNAME) = LOWER(?)
            """,
            (rs, rowNum) -> new UserAccount(
                rs.getLong("USER_ID"),
                rs.getString("USERNAME"),
                rs.getString("EMAIL"),
                rs.getString("PASSWORD_HASH"),
                rs.getString("ROLE"),
                rs.getString("ENABLED")
            ),
            username.trim()
        );

        if (users.isEmpty()) {
            throw invalidCredentials();
        }

        UserAccount user = users.get(0);

        if (!"Y".equalsIgnoreCase(user.enabled())
                || !passwordEncoder.matches(
                    password, user.passwordHash())) {
            throw invalidCredentials();
        }

        return new TcpIdentity(
            user.id(),
            user.username(),
            user.role()
        );
    }

    public record TcpIdentity(
        long userId,
        String username,
        String role
    ) {}

    private record UserAccount(
        long id,
        String username,
        String email,
        String passwordHash,
        String role,
        String enabled
    ) {}

    public record RegistrationResponse(
        String username,
        String email,
        String role,
        String message
    ) {}

    public record LoginResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String username,
        String email,
        String role
    ) {}
}
