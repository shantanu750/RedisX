
package com.shantanu.redis.command;

public class CommandParser {

    public String[] parse(String command) {

        // Check for empty input
        if (command == null || command.trim().isEmpty()) {
            return new String[0];
        }

        // Remove unnecessary spaces
        String cleanedCommand = command.trim();

        // Split command into maximum three parts
        return cleanedCommand.split("\\s+", 3);
    }
}
