package com.shantanu.redis.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

class JwtConfigurationTest {

    private static final byte[] SECRET_BYTES = new byte[32];

    private SecretKey secretKey;
    private JwtDecoder decoder;
    private JwtEncoder encoder;

    @BeforeEach
    void setUp() {
        secretKey = new SecretKeySpec(
            SECRET_BYTES,
            "HmacSHA256"
        );

        JwtConfiguration configuration = new JwtConfiguration();

        decoder = configuration.jwtDecoder(secretKey);
        encoder = new NimbusJwtEncoder(
            new ImmutableSecret<>(secretKey)
        );
    }

    @Test
    void acceptsValidJwt() {
        String token = createToken(
            "redisx",
            List.of("redisx-api"),
            Instant.now().plusSeconds(300),
            MacAlgorithm.HS256
        );

        assertDoesNotThrow(() -> decoder.decode(token));
    }

    @Test
    void rejectsIncorrectIssuer() {
        String token = createToken(
            "another-issuer",
            List.of("redisx-api"),
            Instant.now().plusSeconds(300),
            MacAlgorithm.HS256
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void rejectsMissingAudience() {
        String token = createToken(
            "redisx",
            List.of("another-api"),
            Instant.now().plusSeconds(300),
            MacAlgorithm.HS256
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void rejectsExpiredJwt() {
        String token = createToken(
            "redisx",
            List.of("redisx-api"),
            Instant.now().minusSeconds(300),
            MacAlgorithm.HS256
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void rejectsDifferentSigningAlgorithm() {
        byte[] otherSecret = new byte[64];
        SecretKey otherKey = new SecretKeySpec(
            otherSecret,
            "HmacSHA512"
        );

        JwtEncoder otherEncoder = new NimbusJwtEncoder(
            new ImmutableSecret<>(otherKey)
        );

        String token = createToken(
            otherEncoder,
            "redisx",
            List.of("redisx-api"),
            Instant.now().plusSeconds(300),
            MacAlgorithm.HS512
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    private String createToken(
            String issuer,
            List<String> audience,
            Instant expiresAt,
            MacAlgorithm algorithm) {

        return createToken(
            encoder,
            issuer,
            audience,
            expiresAt,
            algorithm
        );
    }

    private String createToken(
            JwtEncoder tokenEncoder,
            String issuer,
            List<String> audience,
            Instant expiresAt,
            MacAlgorithm algorithm) {

        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("test-user")
            .audience(audience)
            .issuedAt(expiresAt.minusSeconds(600))
            .expiresAt(expiresAt)
            .claim("roles", List.of("USER"))
            .build();

        JwsHeader headers = JwsHeader
            .with(algorithm)
            .type("JWT")
            .build();

        return tokenEncoder.encode(
            JwtEncoderParameters.from(headers, claims)
        ).getTokenValue();
    }
}
