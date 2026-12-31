/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.core.admin;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Usage and routing for built-in inspection commands.
 */
final class AdminCommands {

    /**
     * Separate the command word from the remainder of its usage.
     */
    private static final int COMMAND_SPLIT_LIMIT = 2;

    /**
     * Pattern for a command name followed by an argument placeholder.
     */
    private static final Pattern COMMAND_NAME_SEPARATOR = Pattern.compile(" [<\\[]");
    /**
     * Pattern for whitespace normalization of admin command input.
     */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /**
     * Pattern for a room or history command requesting all entries.
     */
    private static final Pattern FULL_LIST = Pattern.compile("(room|history) [^ ]+ all");

    private static final List<Command> COMMANDS = List.of(
        new Command("stats", "Refresh the statistics table."),
        new Command("room <id>", "Show room details and up to 50 members. Use room <id> all for the full table."),
        new Command("connection <id>", "Show connection and queue details. Example: connection 7"),
        new Command("network pressure", "Show up to 50 queues at least 80% full. Use network pressure all for the full table."),
        new Command("limits", "Show up to 50 rate-limit counters. Use limits all for the full table."),
        new Command("history [id]", "Show up to 50 recent events. Use history all or history <id> all for the full table. Requires history."),
        new Command("performance [minutes]", "Show retained performance samples (1–10080 minutes). Requires performance."),
        new Command("clear", "Clear the local console output."));

    private static final List<String> COMMAND_NAMES = COMMANDS.stream()
        .map(command -> COMMAND_NAME_SEPARATOR.split(command.usage(), COMMAND_SPLIT_LIMIT)[0]).toList();
    /**
     * Static shortcut labels for the built-in command catalogue.
     */
    private static final String SHORTCUTS = "help | " + COMMANDS.stream()
        .map(Command::usage).collect(Collectors.joining(" | "));
    private static final InspectionResult HELP = new InspectionResult(
        COMMANDS.stream().map(Command::usage).toList(),
        COMMANDS.stream().map(Command::description).toList());

    private AdminCommands() {
    }

    static String shortcuts() {
        return SHORTCUTS;
    }

    static InspectionResult help() {
        return HELP;
    }

    static boolean handles(String input) {
        String normalized = normalize(input);
        return opensFullList(normalized) || normalized.equals("server stats") || COMMAND_NAMES.stream()
            .anyMatch(name -> normalized.equals(name) || normalized.startsWith(name + " "));
    }

    static boolean opensFullList(String input) {
        return input.equals("help all") || input.equals("network pressure all") || input.equals("limits all")
            || input.equals("history all") || input.equals("info player all") || input.equals("info room all")
            || FULL_LIST.matcher(input).matches();
    }

    static String normalize(String input) {
        return WHITESPACE.matcher(input.strip()).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    /**
     * Describes the usage and purpose of an administrative command.
     */
    private record Command(String usage, String description) {
    }
}
