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

import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.network.Network;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.server.Server;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import com.tenio.core.network.define.TransportKind;

/**
 * Read-only views. Only an explicit pressure query scans the connection snapshot.
 */
public final class ServerInspection {

    /**
     * Number of words in a command with one argument.
     */
    private static final int COMMAND_ARGUMENT_COUNT = 2;

    /**
     * Nanoseconds per microsecond for command latency output.
     */
    private static final int NANOS_PER_MICROSECOND = 1000;

    /**
     * History query range when no duration is supplied.
     */
    private static final int DEFAULT_HISTORY_MINUTES = 60;

    /**
     * Maximum history range accepted in minutes.
     */
    private static final int MAX_HISTORY_MINUTES = 10080;

    /**
     * Seconds per minute for the history query.
     */
    private static final long SECONDS_PER_MINUTE = 60L;

    /**
     * Maximum history points in the inspection view.
     */
    private static final int MAX_HISTORY_POINTS = 50;

    /**
     * Multiplier for expressing queue use as a percentage.
     */
    private static final long PERCENT_SCALE = 100L;

    /**
     * Queue utilization percentage reported as pressure.
     */
    private static final long PRESSURE_THRESHOLD_PERCENT = 80L;

    /**
     * Milliseconds per second for human-readable elapsed times.
     */
    private static final int MILLIS_PER_SECOND = 1000;

    /**
     * Durations shorter than this are reported as just now.
     */
    private static final int SHORT_DURATION_SECONDS = 5;

    /**
     * Number of seconds in a minute.
     */
    private static final int MINUTE_SECONDS = 60;

    /**
     * Number of seconds in an hour.
     */
    private static final int HOUR_SECONDS = 3600;

    /**
     * Number of seconds in a day.
     */
    private static final int DAY_SECONDS = 86400;

    /**
     * Maximum displayed characters of an inspection value.
     */
    private static final int MAX_INSPECTION_TEXT_LENGTH = 240;

    /**
     * Maximum rows included in a compact inspection result.
     */
    private static final int MAX_ROWS = 50;

    private static final DateTimeFormatter EVENT_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS XXX", Locale.ROOT);

    private final Server server;
    private final Network network;
    private final boolean queueDiagnostics;

    /**
     * Creates a local inspector for the running server.
     *
     * @param server  the inspected server
     * @param network the network that supplies transport information
     */
    public ServerInspection(Server server, Network network) {
        this(server, network, false);
    }

    /**
     * Creates a local inspector for the running server.
     *
     * @param server           the inspected server
     * @param network          the network that supplies transport information
     * @param queueDiagnostics whether to include detailed queue metrics
     */
    public ServerInspection(Server server, Network network, boolean queueDiagnostics) {
        this.server = server;
        this.network = network;
        this.queueDiagnostics = queueDiagnostics;
    }

    private static void addQueueDetails(Rows rows, ReliableConnection connection) {
        var queue = ManagedConnection.require(connection).fetchOutboundQueue();
        if (queue != null) {
            var delivery = queue.deliveryStatistics();
            if (delivery != null && delivery.queuedBytes() >= 0) {
                rows.add("Outbound serialized bytes queued", delivery.queuedBytes());
                rows.add("Outbound updates discarded (expired)", delivery.expired());
                rows.add("Outbound updates superseded (newer state)", delivery.replaced());
                rows.add("Outbound best-effort updates dropped (capacity)", delivery.bestEffortDrops());
            }
        }
        var outbound = queue == null ? null : queue.statistics();
        rows.add("Outbound depth", outbound == null ? "unavailable" : outbound.depth());
        rows.add("Outbound capacity", outbound == null || outbound.capacity() < 0
            ? "unavailable" : outbound.capacity() == Integer.MAX_VALUE ? "unlimited" : outbound.capacity());
        rows.add("Outbound high-water mark", outbound == null || outbound.highWater() < 0
            ? "unavailable" : outbound.highWater());
        rows.add("Outbound packets dropped (queue full)", outbound == null || outbound.fullDrops() < 0
            ? "unavailable" : outbound.fullDrops());
        rows.add("Outbound packets dropped (queue policy)", outbound == null || outbound.policyDrops() < 0
            ? "unavailable" : outbound.policyDrops());
    }

    private static void addNetworkPressure(Rows rows, List<ReliableConnection> connections, int rowLimit) {
        int outboundCount = 0;
        for (ReliableConnection connection : connections) {
            var queue = ManagedConnection.require(connection).fetchOutboundQueue();
            if (queue != null) {
                var outbound = queue.statistics();
                if (outbound.capacity() != Integer.MAX_VALUE && underPressure(outbound.depth(), outbound.capacity())) {
                    outboundCount++;
                    if (rows.size() < rowLimit) {
                        rows.add("ReliableConnection " + connection.getId() + " outbound", outbound.depth() + "/" + outbound.capacity()
                            + " for " + outbound.pressureAgeMillis() + " ms");
                    }
                }
            }
        }
        rows.add("Matching queues", shown(rows.size(), outboundCount,
            "matching queue rows", "network pressure all"));
        rows.add("Connections under outbound pressure", outboundCount);
    }

    private static String shown(int displayed, long total, String unit, String fullCommand) {
        String summary = String.format(Locale.US, "Showing %,d of %,d %s", displayed, total, unit);
        return displayed < total ? summary + ". Use " + fullCommand + " for the full table." : summary;
    }

    private static boolean underPressure(int depth, int capacity) {
        return capacity > 0 && depth * PERCENT_SCALE >= capacity * PRESSURE_THRESHOLD_PERCENT;
    }

    static String formatUptime(long milliseconds) {
        long seconds = milliseconds / MILLIS_PER_SECOND;
        if (seconds < SHORT_DURATION_SECONDS) {
            return "just now";
        }
        if (seconds < MINUTE_SECONDS) {
            return duration(seconds, "second");
        }
        if (seconds < HOUR_SECONDS) {
            return duration(seconds / MINUTE_SECONDS, "minute");
        }
        if (seconds < DAY_SECONDS) {
            return duration(seconds / HOUR_SECONDS, "hour");
        }
        return duration(seconds / DAY_SECONDS, "day");
    }

    private static String duration(long amount, String unit) {
        return String.format(Locale.US, "%,d %s%s", amount, unit, amount == 1 ? "" : "s");
    }

    private static String age(long time) {
        return time <= 0 ? "unavailable" : Long.toString(Math.max(0, System.currentTimeMillis() - time));
    }

    /**
     * Returns the operator history associated with this inspector.
     *
     * @return the bounded operational history
     */
    public OperationalHistory history() {
        return network.getConnectionManager().getOperationalHistory();
    }

    /**
     * Evaluates a local inspection request.
     *
     * @param input the requested inspection command
     * @return rows for the selected inspection view
     */
    public InspectionResult query(String input) {
        input = AdminCommands.normalize(input);
        boolean fullList = AdminCommands.opensFullList(input);
        if (fullList) {
            input = input.substring(0, input.length() - " all".length());
        }
        int rowLimit = fullList ? Integer.MAX_VALUE : MAX_ROWS;
        String[] words = input.split(" ");
        if (input.equals("help")) {
            return AdminCommands.help();
        }
        var rows = new Rows();
        var connections = network.getConnectionManager();
        if (fullList && input.equals("info player")) {
            var players = server.getPlayerManager().getSnapshotPlayersList();
            players.forEach(player -> rows.add("Player", player.getIdentity()));
            rows.add("Players", players.size());
        } else if (fullList && input.equals("info room")) {
            var rooms = server.getRoomManager().getSnapshotRoomsList();
            rooms.forEach(room -> rows.add("Room " + room.getId(), room.getName()));
            rows.add("Rooms", rooms.size());
        } else if (words[0].equals("connection") || words[0].equals("room")) {
            if (words.length != COMMAND_ARGUMENT_COUNT) {
                return InspectionResult.message(words[0].equals("room") ? "Usage: room <id> [all]" : "Usage: connection <id>");
            }
            long id;
            try {
                id = Long.parseLong(words[1]);
            } catch (NumberFormatException invalid) {
                return InspectionResult.message("Expected a numeric ID");
            }
            if (words[0].equals("room")) {
                var room = server.getRoomManager().getRoomById(id);
                if (room == null) {
                    return InspectionResult.message("Room no longer exists");
                }
                rows.add("Room ID", room.getId());
                rows.add("Name", room.getName());
                rows.add("Owner", room.getOwner().map(Player::getIdentity).orElse(""));
                rows.add("Players", room.getSnapshotPlayerCount());
                rows.add("Capacity", room.getCapacity());
                var members = room.getSnapshotPlayersList();
                members.stream().limit(rowLimit).forEach(player -> rows.add("Member", player.getIdentity()));
                if (members.size() > rowLimit) {
                    rows.add("Members shown", shown(rowLimit, members.size(), "members", input + " all"));
                }
            } else {
                var connection = connections.getConnectionById(id);
                if (connection == null) {
                    return InspectionResult.message("ReliableConnection no longer exists");
                }
                rows.add("ReliableConnection ID", id);
                var name = connection.getName();
                var player = name == null ? null : server.getPlayerManager().getPlayerByIdentity(name);
                if (player != null && player.getConnection().orElse(null) == connection) {
                    rows.add("Player", name);
                    rows.add("Room ID", player.getCurrentRoom().map(Room::getId).orElse(null));
                }
                rows.add("Transport", connection.getTransportKind());
                rows.add("Datagram attached", connection.getDatagramConnection().isPresent());
                if (connection.getDatagramConnection().isPresent()) {
                    rows.add("Last datagram read age (ms)", "unavailable");
                }
                rows.add("Last read age (ms)", age(connection.getLastReadTime()));
                if ((connection.getTransportKind() == TransportKind.STREAM) || (connection.getTransportKind() == TransportKind.MESSAGE)) {
                    rows.add("Last reliable receive age (ms)", age(connection.getLastReliableReadTime()));
                }
                rows.add("Last write age (ms)", age(connection.getLastWriteTime()));
                if (queueDiagnostics) {
                    addQueueDetails(rows, connection);
                }
            }
        } else if (input.equals("stats") || input.equals("server stats")) {
            rows.add("Uptime", formatUptime(server.getUptime()));
            rows.add("Players", server.getPlayerManager().getSnapshotPlayerCount());
            rows.add("Rooms", server.getRoomManager().getSnapshotRoomCount());
            rows.add("Connections", connections.getSnapshotConnectionCount());
            var reader = network.getNetworkReaderStatistic();
            rows.add("Bytes read", reader.getReadBytes());
            rows.add("Packets read", reader.getReadPackets());
            rows.add("Inbound drops", reader.getReadDroppedPackets());
            var writer = network.getNetworkWriterStatistic();
            rows.add("Bytes written", writer.getWrittenBytes());
            rows.add("Packets written", writer.getWrittenPackets());
            rows.add("Outbound packets dropped due to congestion", writer.getWrittenDroppedPacketsByFull());
            rows.add("Outbound packets rejected by queue policy", writer.getWrittenDroppedPacketsByPolicy());
            var commands = server.getClientCommandManager();
            if (commands != null) {
                var execution = commands.executionStatistics();
                rows.add("Commands executing or queued", execution.outstanding());
                rows.add("Application execution rejections", commands.rejectedCommands());
                rows.add("Command execution failures", execution.failures());
                rows.add("Command execution p95 upper bound (µs)", execution.p95UpperBoundNanos() / NANOS_PER_MICROSECOND);
                rows.add("Command execution maximum (µs)", execution.maximumNanos() / NANOS_PER_MICROSECOND);
            }
        } else if (input.equals("network pressure")) {
            if (!queueDiagnostics) {
                return InspectionResult.message("Network pressure requires the monitor profile.");
            }
            addNetworkPressure(rows, connections.getSnapshotConnectionsList(), rowLimit);
        } else if (input.equals("limits")) {
            var commands = server.getClientCommandManager();
            if (commands == null || !commands.hasLimits()) {
                return InspectionResult.message("Client command limits are disabled.");
            }
            var counts = commands.limitCounts();
            counts.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .limit(rowLimit).forEach(e -> rows.add("Command " + commands.describeCommand(e.getKey(), false),
                    e.getValue().accepted() + " accepted, " + e.getValue().rejected() + " rejected"));
            if (counts.size() > rowLimit) {
                rows.add("Counters shown", shown(rowLimit, counts.size(), "counters", "limits all"));
            }
        } else if (words[0].equals("performance")) {
            var performance = server.getPerformanceHistory();
            if (performance == null) {
                return InspectionResult.message("Performance history is disabled. Add performance to the startup profile.");
            }
            int minutes = DEFAULT_HISTORY_MINUTES;
            try {
                if (words.length > COMMAND_ARGUMENT_COUNT) {
                    throw new IllegalArgumentException();
                }
                if (words.length == COMMAND_ARGUMENT_COUNT) {
                    minutes = Integer.parseInt(words[1]);
                }
                if (minutes < 1 || minutes > MAX_HISTORY_MINUTES) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException invalid) {
                return InspectionResult.message("Usage: performance [minutes], range 1–10080");
            }
            var end = Instant.now();
            try {
                var samples = performance.query(end.minusSeconds(minutes * SECONDS_PER_MINUTE), end, MAX_HISTORY_POINTS);
                for (var sample : samples) {
                    rows.add(
                        EVENT_TIME.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(sample.timestamp())),
                        "players="
                            + sample.players()
                            + ", rooms="
                            + sample.rooms()
                            + ", CPU="
                            + String.format(Locale.ROOT, "%.1f%%", sample.cpuPercent())
                            + ", read="
                            + sample.readBytesPerSecond()
                            + " B/s, written="
                            + sample.writtenBytesPerSecond()
                            + " B/s"
                    );
                }
                rows.add("Performance archive", performance.directory());
                rows.add("Samples lost during export", performance.droppedExports());
            } catch (IOException failure) {
                return InspectionResult.message("Cannot read performance history: " + failure.getMessage());
            }
        } else if (words[0].equals("history")) {
            if (words.length > COMMAND_ARGUMENT_COUNT) {
                return InspectionResult.message("Usage: history [id] [all]");
            }
            Long connectionId;
            try {
                connectionId = words.length == COMMAND_ARGUMENT_COUNT ? Long.valueOf(words[1]) : null;
            } catch (NumberFormatException invalid) {
                return InspectionResult.message("Expected a numeric connection ID");
            }
            var history = connections.getOperationalHistory();
            if (history == null) {
                return InspectionResult.message(
                    "History is disabled. Add history to the configuration profile (for example,"
                        + " monitor,history) and restart TenIO.");
            }
            if (history.file() != null) {
                return InspectionResult.message("History is written to " + history.file().toAbsolutePath());
            }
            var events = history.snapshot().reversed().stream()
                .filter(event -> connectionId == null || connectionId == event.connectionId())
                .toList();
            if (events.isEmpty()) {
                rows.add("History", connectionId == null ? "No events recorded yet."
                    : "No events recorded for connection #" + connectionId + ".");
            }
            var time = EVENT_TIME.withZone(ZoneId.systemDefault());
            for (var event : events.subList(0, Math.min(events.size(), rowLimit))) {
                String label = time.format(Instant.ofEpochMilli(event.timestamp())) + " | ReliableConnection #" + event.connectionId();
                String description = switch (event.kind()) {
                    case DISCONNECT -> "Disconnected";
                    case RECONNECT -> "Reconnect attempt";
                    case PRESSURE_START -> "Outbound queue under pressure";
                    case PRESSURE_END -> "Outbound queue recovered";
                };
                String reason = "EXCEPTION".equals(event.reason()) ? "ReliableConnection error"
                    : Objects.toString(event.reason(), "").replace('_', ' ').toLowerCase(Locale.ROOT);
                String detail = description + " (" + event.transport() + ")";
                rows.add(label, reason.isBlank() ? detail : detail + " — " + reason);
            }
            if (events.size() > rowLimit) {
                rows.add("Events shown", shown(rowLimit, events.size(), "events", input + " all"));
            }
            long dropped = history.droppedExports();
            if (dropped > 0) {
                rows.add("Events lost during export", dropped);
            }
        } else {
            return InspectionResult.message("Commands: " + AdminCommands.shortcuts());
        }
        return rows.result();
    }

    /**
     * Collects labeled inspection rows for rendering and returns a bounded result.
     */
    private static final class Rows {

        private final List<String> labels;
        private final List<String> values;

        /** Creates independent label and value lists for a server inspection. */
        private Rows() {
            this.labels = new ArrayList<>();
            this.values = new ArrayList<>();
        }

        void add(String key, Object value) {
            labels.add(key);
            String text = switch (value) {
                case null -> "unavailable";
                case Integer count -> String.format(Locale.US, "%,d", count);
                case Long count -> String.format(Locale.US, "%,d", count);
                default -> value.toString();
            };
            values.add(text.length() > MAX_INSPECTION_TEXT_LENGTH ? text.substring(0, MAX_INSPECTION_TEXT_LENGTH) : text);
        }

        int size() {
            return labels.size();
        }

        InspectionResult result() {
            return new InspectionResult(labels, values);
        }
    }
}
