
package com.shantanu.redis.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class CommandParserTest {

    private CommandParser commandParser;

    @BeforeEach
    void setUp() {
        commandParser = new CommandParser();
    }

    @Test
    void shouldParsePingCommand() {
        String[] result = commandParser.parse("PING");

        assertArrayEquals(
            new String[]{"PING"},
            result
        );
    }

    @Test
    void shouldParseSetCommand() {
        String[] result = commandParser.parse("SET name Shantanu");

        assertArrayEquals(
            new String[]{"SET", "name", "Shantanu"},
            result
        );
    }

    @Test
    void shouldHandleValueWithSpaces() {
        String[] result = commandParser.parse(
            "SET city Hyderabad Telangana"
        );

        assertArrayEquals(
            new String[]{"SET", "city", "Hyderabad Telangana"},
            result
        );
    }

    @Test
    void shouldIgnoreExtraSpaces() {
        String[] result = commandParser.parse(
            "   SET    name    Shantanu   "
        );

        assertArrayEquals(
            new String[]{"SET", "name", "Shantanu"},
            result
        );
    }

    @Test
    void shouldReturnEmptyArrayForEmptyCommand() {
        String[] result = commandParser.parse("");

        assertArrayEquals(new String[0], result);
    }

    @Test
    void shouldReturnEmptyArrayForNullCommand() {
        String[] result = commandParser.parse(null);

        assertArrayEquals(new String[0], result);
    }
}
