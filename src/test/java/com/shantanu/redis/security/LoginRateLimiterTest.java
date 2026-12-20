package com.shantanu.redis.security;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginRateLimiterTest {

    private AtomicReference<Instant> currentTime;
    private LoginRateLimiter limiter;

    @BeforeEach
    void setUp() {
        currentTime = new AtomicReference<>(
            Instant.parse("2026-12-11T10:00:00Z")
        );

        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentTime.get();
            }
        };

        limiter = new LoginRateLimiter(clock);
    }

    @Test
    void fourFailuresDoNotCauseLockout() {
        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        assertEquals(
            Duration.ZERO,
            limiter.remainingLockout("127.0.0.1", "admin")
        );
    }

    @Test
    void fifthFailureStartsTwoMinuteLockout() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        assertEquals(
            Duration.ofMinutes(2),
            limiter.remainingLockout("127.0.0.1", "admin")
        );
    }

    @Test
    void lockoutExpiresAfterTwoMinutes() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        currentTime.set(currentTime.get().plus(Duration.ofMinutes(2)));

        assertEquals(
            Duration.ZERO,
            limiter.remainingLockout("127.0.0.1", "admin")
        );
    }

    @Test
    void successClearsFailedAttempts() {
        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        limiter.recordSuccess("127.0.0.1", "admin");

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        assertEquals(
            Duration.ZERO,
            limiter.remainingLockout("127.0.0.1", "admin")
        );
    }

    @Test
    void usernameIsNormalizedCaseInsensitively() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("127.0.0.1", "Admin");
        }

        assertEquals(
            Duration.ofMinutes(2),
            limiter.remainingLockout("127.0.0.1", " admin ")
        );
    }

    @Test
    void differentIpHasIndependentCounter() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        assertEquals(
            Duration.ZERO,
            limiter.remainingLockout("127.0.0.2", "admin")
        );
    }

    @Test
    void differentUsernameHasIndependentCounter() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        assertEquals(
            Duration.ZERO,
            limiter.remainingLockout("127.0.0.1", "other")
        );
    }

    @Test
    void repeatedFailuresDoNotExtendActiveLockout() {
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        currentTime.set(currentTime.get().plusSeconds(30));

        limiter.recordFailure("127.0.0.1", "admin");

        assertEquals(
            Duration.ofSeconds(90),
            limiter.remainingLockout("127.0.0.1", "admin")
        );
    }
}
