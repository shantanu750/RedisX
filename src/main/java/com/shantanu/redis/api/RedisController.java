
package com.shantanu.redis.api;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.command.CommandExecutor;
import com.shantanu.redis.oracle.OracleAuditService;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "http://localhost:5173")
public class RedisController {
    private static final Logger log =
        LoggerFactory.getLogger(RedisController.class);


    private final RedisStore store;

    private final CommandExecutor executor;

    private final ObjectProvider<OracleAuditService> audit;

    private final TcpServerRunner tcpServer;

    public RedisController(
        RedisStore store,
        ObjectProvider<OracleAuditService> audit,
        TcpServerRunner tcpServer
    ) {
        this.store = store;
        this.executor = new CommandExecutor(store);
        this.audit = audit;
        this.tcpServer = tcpServer;
    }

    // -------------------- REQUEST / RESPONSE DTOs --------------------

    public record SetRequest(
        @NotBlank String key,
        @NotNull String value,
        Long ttlSeconds
    ) {}

    public record ValueResponse(
        String key,
        String value,
        long ttlSeconds
    ) {}

    public record CommandRequest(
        @NotNull String[] args
    ) {}

    // -------------------- HEALTH --------------------

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {

        boolean tcpRunning = tcpServer.isRunning();

        Map<String, Object> health = new LinkedHashMap<>();

        health.put(
            "status",
            tcpRunning ? "UP" :
                tcpServer.getState() == TcpServerRunner.ListenerState.STARTING
                    ? "STARTING"
                    : "DOWN"
        );

        health.put("service", "RedisX");

        health.put("tcpPort", tcpServer.getPort());

        health.put(
            "tcpStatus",
            tcpServer.getState().name()
        );

        if (tcpServer.getFailureReason() != null) {
            health.put(
                "tcpError",
                tcpServer.getFailureReason()
            );
        }

        HttpStatus httpStatus = tcpRunning
            ? HttpStatus.OK
            : HttpStatus.SERVICE_UNAVAILABLE;

        return ResponseEntity
            .status(httpStatus)
            .body(health);
    }

    // -------------------- STRING KEY OPERATIONS --------------------

    @PutMapping("/keys")
    public Map<String, String> set(
        @Valid @RequestBody SetRequest request
    ) {

        if (request.ttlSeconds() != null) {

            if (request.ttlSeconds() <= 0) {
                throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "ttlSeconds must be positive"
                );
            }

            store.set(
                request.key(),
                request.value(),
                Duration.ofSeconds(request.ttlSeconds())
            );

        } else {

            store.set(
                request.key(),
                request.value()
            );
        }

        return Map.of(
            "status", "OK",
            "key", request.key()
        );
    }

    @GetMapping("/keys/{key}")
    public ValueResponse get(
        @PathVariable String key
    ) {

        String value = store.get(key);

        if (value == null) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Key not found or key is not a string"
            );
        }

        return new ValueResponse(
            key,
            value,
            store.ttl(key)
        );
    }

    @DeleteMapping("/keys/{key}")
    public Map<String, Boolean> delete(
        @PathVariable String key
    ) {

        return Map.of(
            "deleted",
            store.delete(key)
        );
    }

    // -------------------- KEY BROWSER --------------------

    /**
     * Returns only string keys and their values.
     * Existing endpoint retained for backward compatibility.
     */
    @GetMapping("/keys")
    public Map<String, String> keys() {

        return store.snapshot();
    }

    /**
     * Returns metadata for all keys:
     * type and TTL.
     */
    @GetMapping("/key-details")
    public Map<String, Object> keyDetails() {

        return store.keyDetails();
    }

    /**
     * Returns complete details for all five data types:
     * string, list, hash, set and sorted set.
     *
     * Each key includes:
     * type, value and ttlSeconds.
     */
    @GetMapping("/key-details/full")
    public Map<String, Object> keyDetailsWithValues() {

        return store.keyDetailsWithValues();
    }

    // -------------------- STATISTICS --------------------

    @GetMapping("/stats")
    public Map<String, Object> stats() {

        return Map.of(
            "keyCount",
            store.size(),

            "engine",
            "in-memory + JSON snapshot persistence",

            "protocol",
            "RESP2",

            "dataTypes",
            new String[]{
                "string",
                "list",
                "hash",
                "set",
                "zset"
            }
        );
    }

    // -------------------- METRICS --------------------

    @GetMapping("/metrics")
    public Map<String, Object> metrics() {

        return store.metrics();
    }

    // -------------------- COMMAND EXECUTION --------------------

    @PostMapping("/commands")
    public Map<String, String> command(
        @Valid @RequestBody CommandRequest request
    ) {

        if (
            request.args() == null ||
            request.args().length == 0
        ) {

            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "args must not be empty"
            );
        }

        String response = executor.execute(request.args());

        // Optional Oracle audit integration
        audit.ifAvailable(a -> {

            try {

                a.record(
                    request.args()[0].toUpperCase(Locale.ROOT)
                );

            } catch (Exception ex) {

                log.error(
                    "Oracle audit write failed; Redis command completed but audit record was not persisted",
                    ex
                );
            }
        });

        return Map.of(
            "response",
            response
        );
    }

    // -------------------- DATABASE OPERATIONS --------------------

    @DeleteMapping("/database")
    public Map<String, String> flush() {

        store.clear();

        return Map.of(
            "status",
            "OK"
        );
    }
}
