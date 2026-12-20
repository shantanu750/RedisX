package com.shantanu.redis.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.shantanu.redis.RedisStore;
import com.shantanu.redis.command.CommandExecutor;

class CommandExecutorAuthenticationTest {

    private RedisStore store;
    private OracleUserService userService;

    @BeforeEach
    void setUp() {
        store = new RedisStore();
        userService = mock(OracleUserService.class);
    }

    private CommandExecutor newExecutor() {
        return new CommandExecutor(store, null, userService);
    }

    @Test
    void rejectsCommandsBeforeAuthentication() {
        CommandExecutor executor = newExecutor();

        assertEquals(
            "-ERR NOAUTH Authentication required.\r\n",
            executor.execute(new String[]{"PING"})
        );

        assertEquals(
            "-ERR NOAUTH Authentication required.\r\n",
            executor.execute(new String[]{"SET", "secret:key", "value"})
        );

        assertNull(store.get("secret:key"));
    }

    @Test
    void acceptsValidAuthenticationAndAllowsCommands() {
        when(userService.authenticateTcp("test-user", "test-password"))
            .thenReturn(new OracleUserService.TcpIdentity(
                10L, "test-user", "USER"
            ));

        CommandExecutor executor = newExecutor();

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "AUTH", "test-user", "test-password"
            })
        );

        assertEquals(
            "+PONG\r\n",
            executor.execute(new String[]{"PING"})
        );

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"SET", "city", "Hyderabad"})
        );

        assertEquals("Hyderabad", store.get("city"));
    }

    @Test
    void failedAuthenticationDoesNotLeaveConnectionAuthenticated() {
        when(userService.authenticateTcp("valid-user", "valid-password"))
            .thenReturn(new OracleUserService.TcpIdentity(
                11L, "valid-user", "USER"
            ));

        when(userService.authenticateTcp("invalid-user", "wrong-password"))
            .thenThrow(new ResponseStatusException(
                HttpStatus.UNAUTHORIZED, "Invalid credentials"
            ));

        CommandExecutor executor = newExecutor();

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "AUTH", "valid-user", "valid-password"
            })
        );

        assertEquals(
            "-ERR invalid username or password\r\n",
            executor.execute(new String[]{
                "AUTH", "invalid-user", "wrong-password"
            })
        );

        assertEquals(
            "-ERR NOAUTH Authentication required.\r\n",
            executor.execute(new String[]{"PING"})
        );
    }

    @Test
    void authenticationIsIsolatedPerConnection() {
        when(userService.authenticateTcp("user-one", "password-one"))
            .thenReturn(new OracleUserService.TcpIdentity(
                12L, "user-one", "USER"
            ));

        CommandExecutor firstConnection = newExecutor();
        CommandExecutor secondConnection = newExecutor();

        assertEquals(
            "+OK\r\n",
            firstConnection.execute(new String[]{
                "AUTH", "user-one", "password-one"
            })
        );

        assertEquals(
            "+PONG\r\n",
            firstConnection.execute(new String[]{"PING"})
        );

        assertEquals(
            "-ERR NOAUTH Authentication required.\r\n",
            secondConnection.execute(new String[]{"PING"})
        );
    }

    @Test
    void userCannotFlushDatabase() {
        when(userService.authenticateTcp("normal-user", "password"))
            .thenReturn(new OracleUserService.TcpIdentity(
                13L, "normal-user", "USER"
            ));

        store.set("keep:key", "keep-value");

        CommandExecutor executor = newExecutor();

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "AUTH", "normal-user", "password"
            })
        );

        assertEquals(
            "-ERR NOPERM Administrator permission required.\r\n",
            executor.execute(new String[]{"FLUSHDB"})
        );

        assertEquals("keep-value", store.get("keep:key"));
    }

    @Test
    void userCannotQueueFlushDatabaseInsideTransaction() {
        when(userService.authenticateTcp("normal-user", "password"))
            .thenReturn(new OracleUserService.TcpIdentity(
                14L, "normal-user", "USER"
            ));

        store.set("keep:key", "keep-value");

        CommandExecutor executor = newExecutor();

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "AUTH", "normal-user", "password"
            })
        );

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "-ERR NOPERM Administrator permission required.\r\n",
            executor.execute(new String[]{"FLUSHDB"})
        );

        assertEquals(
            "-ERR EXECABORT Transaction discarded because of previous errors.\r\n",
            executor.execute(new String[]{"EXEC"})
        );

        assertEquals("keep-value", store.get("keep:key"));
    }

    @Test
    void adminCanFlushDatabaseInsideTransaction() {
        when(userService.authenticateTcp("admin-user", "admin-password"))
            .thenReturn(new OracleUserService.TcpIdentity(
                15L, "admin-user", "ADMIN"
            ));

        store.set("remove:key", "remove-value");

        CommandExecutor executor = newExecutor();

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{
                "AUTH", "admin-user", "admin-password"
            })
        );

        assertEquals(
            "+OK\r\n",
            executor.execute(new String[]{"MULTI"})
        );

        assertEquals(
            "+QUEUED\r\n",
            executor.execute(new String[]{"FLUSHDB"})
        );

        assertEquals(
            "*1\r\n+OK\r\n",
            executor.execute(new String[]{"EXEC"})
        );

        assertNull(store.get("remove:key"));
    }

    @Test
    void standaloneModeRejectsAuthWithoutBreakingRedisCommands() {
        CommandExecutor executor = new CommandExecutor(new RedisStore());

        assertEquals(
            "-ERR AUTH is not supported in standalone mode\r\n",
            executor.execute(new String[]{"AUTH", "test-user", "test-password"})
        );

        assertEquals(
            "+PONG\r\n",
            executor.execute(new String[]{"PING"})
        );
    }

}
