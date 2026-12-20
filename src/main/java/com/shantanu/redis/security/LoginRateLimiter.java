package com.shantanu.redis.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class LoginRateLimiter {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int MAX_TRACKED_ENTRIES = 10_000;
    private static final Duration COOLDOWN = Duration.ofMinutes(2);

    private final Clock clock;

    private final Map<AttemptKey, AttemptState> attempts =
        new LinkedHashMap<>(128, 0.75f, true);

    public LoginRateLimiter() {
        this(Clock.systemUTC());
    }

    LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized Duration remainingLockout(
            String clientIp, String username) {

        AttemptKey key = createKey(clientIp, username);
        AttemptState state = attempts.get(key);

        if (state == null || state.blockedUntil == null) {
            return Duration.ZERO;
        }

        Duration remaining = Duration.between(
            clock.instant(),
            state.blockedUntil
        );

        if (remaining.isZero() || remaining.isNegative()) {
            attempts.remove(key);
            return Duration.ZERO;
        }

        return remaining;
    }

    public synchronized void recordFailure(
            String clientIp, String username) {

        AttemptKey key = createKey(clientIp, username);
        AttemptState state = attempts.get(key);

        if (state == null) {
            makeRoomIfNecessary();
            state = new AttemptState();
            attempts.put(key, state);
        }

        // Do not extend an active lockout.
        if (state.blockedUntil != null
                && clock.instant().isBefore(state.blockedUntil)) {
            return;
        }

        state.failedAttempts++;

        if (state.failedAttempts >= MAX_FAILED_ATTEMPTS) {
            state.blockedUntil = clock.instant().plus(COOLDOWN);
        }
    }

    public synchronized void recordSuccess(
            String clientIp, String username) {

        attempts.remove(createKey(clientIp, username));
    }

    private AttemptKey createKey(String clientIp, String username) {
        if (clientIp == null || clientIp.isBlank()) {
            throw new IllegalArgumentException("Client IP is required");
        }

        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username is required");
        }

        return new AttemptKey(
            clientIp,
            username.trim().toLowerCase(Locale.ROOT)
        );
    }

    private void makeRoomIfNecessary() {
        if (attempts.size() < MAX_TRACKED_ENTRIES) {
            return;
        }

        Instant now = clock.instant();
        Iterator<Map.Entry<AttemptKey, AttemptState>> iterator =
            attempts.entrySet().iterator();

        while (iterator.hasNext()) {
            AttemptState state = iterator.next().getValue();

            boolean expiredLockout =
                state.blockedUntil != null
                && !now.isBefore(state.blockedUntil);

            boolean notCurrentlyLocked = state.blockedUntil == null;

            // Never evict an active lockout.
            if (expiredLockout || notCurrentlyLocked) {
                iterator.remove();
                return;
            }
        }

        // Fail closed if all tracked entries are actively locked.
        throw new ResponseStatusException(
            HttpStatus.TOO_MANY_REQUESTS,
            "Login rate limiter capacity reached. Try again later."
        );
    }

    private record AttemptKey(String clientIp, String username) {}

    private static class AttemptState {
        private int failedAttempts;
        private Instant blockedUntil;
    }
}
