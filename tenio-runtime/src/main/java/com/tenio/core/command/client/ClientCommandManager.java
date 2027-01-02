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

package com.tenio.core.command.client;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.logger.SystemLogger;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.bootstrap.injector.ComponentAnnotations;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.Binding;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.exception.AddedDuplicatedClientCommandException;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.server.player.PlayerLifecycleManager;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The commands' management class.
 *
 * @since 0.5.0
 */
public final class ClientCommandManager extends SystemLogger {

    /**
     * Default maximum outstanding work for one Player lane.
     */
    public static final int DEFAULT_PLAYER_MAILBOX_CAPACITY = 100;
    /**
     * Default maximum outstanding work for one Room lane.
     */
    public static final int DEFAULT_ROOM_MAILBOX_CAPACITY = 64;
    private final Map<Short, AbstractClientCommandHandler<Player, DataCollection>> commands;
    private final Map<Short, AbstractClientCommandHandler<Player, DataCollection>> handlerView;
    private final Map<Short, CommandMetadata> metadata;
    private final ComponentAnnotations annotations;
    private volatile CommandLimits limits;
    private volatile CommandDispatcher dispatcher;
    private volatile CommandTiming timing;
    private volatile boolean executionFeatures;
    private int playerLaneCapacity;
    private int roomLaneCapacity;
    private boolean inboundDispatchEnabled;

    /**
     * Creates a manager that reads TenIO annotations through Java reflection.
     */
    public ClientCommandManager() {
        this(ComponentAnnotations.REFLECTION);
    }

    /**
     * Creates a manager using the host's component annotation resolver.
     *
     * @param annotations resolver for command metadata
     */
    public ClientCommandManager(ComponentAnnotations annotations) {
        this.commands = new HashMap<>();
        this.handlerView = Collections.unmodifiableMap(commands);
        this.metadata = new HashMap<>();
        this.playerLaneCapacity = DEFAULT_PLAYER_MAILBOX_CAPACITY;
        this.roomLaneCapacity = DEFAULT_ROOM_MAILBOX_CAPACITY;
        this.annotations = annotations;
    }

    private static CommandMetadata commandMetadata(AbstractClientCommandHandler<Player, DataCollection> handler, ClientCommand binding) {
        var type = handler.getClass();
        String name = binding == null ? "" : binding.name().strip();
        if (name.isEmpty()) {
            name = type.getSimpleName();
            if (name.isEmpty()) {
                name = type.getName();
            }
        }
        String description = binding == null ? "" : binding.description().strip();
        return new CommandMetadata(handler, binding == null ? ExecutionMode.INLINE : binding.execution(),
            name.replaceAll("\\s+", " "), description.replaceAll("\\s+", " "));
    }

    private static void runWithOwner(InvocationOwner owner, Player player, Runnable work) {
        if (owner == null) {
            work.run();
        } else {
            AuthenticatedCommandScope.run(player, owner.binding(), work);
        }
    }

    /**
     * Registers a command handler and resolves its immutable metadata during setup.
     *
     * @param code    The command code
     * @param command The command handler
     */
    public void registerCommand(Short code, AbstractClientCommandHandler<Player, DataCollection> command) {
        // checks availability
        if (commands.containsKey(code)) {
            throw new AddedDuplicatedClientCommandException(code, commands.get(code));
        }

        // gets command data
        var binding = annotations.find(command.getClass(), ClientCommand.class);
        var registered = commandMetadata(command, binding);
        if (binding != null) {
            if (registered.mode() != ExecutionMode.INLINE && dispatcher == null) {
                dispatcher = new CommandDispatcher(CommandDispatcher.DEFAULT_MAX_COMMANDS, CommandDispatcher.DEFAULT_MAX_LANES);
                executionFeatures = true;
            }
            int rate = binding.requestsPerSecond();
            int burst = binding.burst();
            if (rate < 0 || burst < 0) {
                throw new IllegalArgumentException("Command rate and burst cannot be negative");
            }
            if (rate > 0) {
                getLimits().configure(code, rate, burst == 0 ? rate : burst);
            }
        }
        commands.put(code, command);
        metadata.put(code, registered);
    }

    /**
     * Formats a command code and its display metadata for diagnostics.
     *
     * @param code               the command code
     * @param includeDescription whether to include the optional description
     * @return the code and available display metadata
     */
    public String describeCommand(Short code, boolean includeDescription) {
        var display = metadata.get(code);
        if (display == null) {
            return String.valueOf(code);
        }
        String label = code + " | " + display.name();
        return includeDescription && !display.description().isEmpty()
            ? label + " | " + display.description() : label;
    }

    /**
     * Returns a list of all registered commands.
     *
     * @return all command handlers as a list
     */
    public List<AbstractClientCommandHandler<Player, DataCollection>> getHandlersAsList() {
        return new LinkedList<>(commands.values());
    }

    /**
     * Retrieves a read-only view of all registered commands. Use registration to add handlers,
     * so execution metadata and rate limits cannot be bypassed.
     *
     * @return an unmodifiable view of the registered commands
     */
    public Map<Short, AbstractClientCommandHandler<Player, DataCollection>> getHandlers() {
        return handlerView;
    }

    /**
     * Returns a handler by its code
     *
     * @param code The command code
     * @return the command handler
     */
    public AbstractClientCommandHandler<Player, DataCollection> getHandler(Short code) {
        return commands.get(code);
    }

    /**
     * Returns an immutable snapshot of accepted and rejected requests by command code.
     *
     * @return counts for configured commands, or an empty map if no limits are configured
     */
    public Map<Short, CommandLimits.Counts> limitCounts() {
        var active = limits;
        return active == null ? Map.of() : active.counts();
    }

    /**
     * Checks whether any client command has a configured rate limit.
     *
     * @return {@code true} if at least one rate limit is configured
     */
    public boolean hasLimits() {
        var active = limits;
        return active != null && active.enabled();
    }

    /**
     * Removes the connection-scoped rate-limit state when a physical connection closes.
     *
     * @param connectionId the ID used by {@link CommandLimits#allowConnection(short, long)}
     * @since 2.0.0
     */
    public void releaseConnection(long connectionId) {
        var active = limits;
        if (active != null && active.enabled()) {
            active.releaseConnection(connectionId);
        }
    }

    /**
     * Returns the rate limiter, creating it on first access.
     * Configure application-defined rules during startup through
     * {@link CommandLimits#configure(short, int, int)}.
     *
     * @return the rate limiter owned by this command manager
     */
    public synchronized CommandLimits getLimits() {
        if (limits == null) {
            limits = new CommandLimits();
        }
        return limits;
    }

    /**
     * Invokes a command handler deliberately from server-side application code. For inbound network
     * traffic, use the authenticated invocation entry point.
     *
     * @param code    The messaged used to invoke the command
     * @param player  The receiver which gets command from its client
     * @param message The message as command
     * @return false only when the command rate limit rejects the request; not a completion receipt
     */
    public boolean invoke(Short code, Player player, DataCollection message) {
        return invokeInternal(code, player, message, null);
    }

    /**
     * Admits a network command using the ownership generation captured from its actual sending
     * connection. Queued work is checked again on execution, and PLAYER lanes use the stable
     * connection identity, including across physical reconnects. A running handler is not
     * retroactively interrupted and remains responsible for application-level atomic state changes.
     *
     * @param code       the registered command code
     * @param player     the authenticated player
     * @param message    the decoded command payload
     * @param manager    the runtime connection authority
     * @param connection the actual sending connection
     * @param binding    the exact authenticated ownership generation captured on admission
     * @return false only when the command rate limit rejects the request; not a completion receipt
     * @since 2.0.0
     */
    public boolean invokeAuthenticated(Short code, Player player, DataCollection message, PlayerLifecycleManager manager,
                                       ReliableConnection connection, Binding binding) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(manager, "manager");
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(binding, "binding");
        return invokeInternal(code, player, message, new InvocationOwner(manager, connection, binding));
    }

    private boolean invokeInternal(Short code, Player player, DataCollection message, InvocationOwner owner) {
        var registered = metadata.get(code);
        if (registered == null || (owner != null && !owner.current(player))) {
            return true;
        }
        var activeLimits = limits;
        if (activeLimits != null && activeLimits.enabled()
            && !activeLimits.allow(code, player == null ? null : player.getIdentity())) {
            return false;
        }
        if (executionFeatures) {
            dispatch(code, registered, player, message, owner);
        } else if (owner == null || owner.current(player)) {
            runWithOwner(owner, player, () -> registered.handler().execute(player, message));
        }
        return true;
    }

    /**
     * Configures the outstanding-work limits for every ordered execution lane of each scope.
     * Call once during server setup, before processing requests. The shared dispatcher still
     * enforces its independent global capacity and worker limit.
     *
     * @param playerCapacity positive queued plus running limit for each Player
     * @param roomCapacity   positive queued plus running limit for each Room
     * @throws IllegalArgumentException if either capacity is not positive
     * @throws IllegalStateException    if inbound dispatch has already started
     * @since 2.0.0
     */
    public void configureMailboxCapacities(int playerCapacity, int roomCapacity) {
        if (playerCapacity <= 0 || roomCapacity <= 0) {
            throw new IllegalArgumentException("Player and Room mailbox capacities must be positive");
        }
        if (inboundDispatchEnabled) {
            throw new IllegalStateException("Mailbox capacities cannot change after inbound dispatch starts");
        }
        playerLaneCapacity = playerCapacity;
        roomLaneCapacity = roomCapacity;
    }

    /**
     * Starts the shared application execution dispatcher before listeners activate.
     * Received events and commands use the same bounded execution service.
     */
    public void enableInboundDispatch() {
        inboundDispatchEnabled = true;
        if (dispatcher == null) {
            dispatcher = new CommandDispatcher(CommandDispatcher.DEFAULT_MAX_COMMANDS, CommandDispatcher.DEFAULT_MAX_LANES);
        }
        executionFeatures = true;
    }

    /**
     * Admits decoded client work into the Player incarnation lane before application code runs.
     * The caller supplies generation validation; no provider callback waits for application code.
     *
     * @param player     authenticated Player at admission
     * @param connection actual sending connection
     * @param work       the validated processing callback
     * @throws CommandMailboxFullException if admission is full or the dispatcher is stopped
     */
    public void submitInbound(Player player, ReliableConnection connection, Runnable work) {
        submitInbound(player, connection, 0, work);
    }

    /**
     * Submits an authenticated ingress callback with its logical serialized payload charge.
     *
     * @param player authenticated player
     * @param connection exact reliable owner
     * @param bytes logical serialized byte charge
     * @param work callback to execute in order
     */
    public void submitInbound(Player player, ReliableConnection connection, int bytes, Runnable work) {
        var active = dispatcher;
        var incarnation = PlayerOwnership.incarnationOf(player).orElse(null);
        if (active == null || !active.submit(new Lane(ExecutionMode.PLAYER,
            incarnation == null ? connection.getId() : incarnation), playerLaneCapacity, bytes, work)) {
            throw new CommandMailboxFullException("Player execution mailbox is full or stopped");
        }
    }

    /**
     * Counts pending and active invocations.
     *
     * @return opted-in queued plus running invocations, or zero when dispatch is disabled
     */
    public int outstandingCommands() {
        var active = dispatcher;
        return active == null ? 0 : active.outstanding();
    }

    /**
     * Counts rejections since the current dispatcher started.
     *
     * @return cumulative bounded execution rejections for the current dispatcher
     */
    public long rejectedCommands() {
        var active = dispatcher;
        return active == null ? 0 : active.rejected();
    }

    /**
     * Sets global execution limits before network activation. Per-Player and per-Room
     * mailbox limits and the shared logical byte ceiling remain independent.
     *
     * @param maximumCommands maximum outstanding commands across all lanes
     * @param maximumLanes maximum simultaneously admitted lanes
     */
    public void configureExecutionCapacity(int maximumCommands, int maximumLanes) {
        if (inboundDispatchEnabled) {
            throw new IllegalStateException("Execution capacity cannot change after inbound dispatch starts");
        }
        if (dispatcher == null) {
            dispatcher = new CommandDispatcher(maximumCommands, maximumLanes);
        } else {
            dispatcher.configureCapacity(maximumCommands, maximumLanes);
        }
    }

    /**
     * Configures the shared logical command byte capacity before inbound work is admitted.
     *
     * @param maximumBytes positive serialized payload capacity
     */
    public void configureMailboxBytes(int maximumBytes) {
        if (dispatcher == null) {
            dispatcher = new CommandDispatcher(CommandDispatcher.DEFAULT_MAX_COMMANDS, CommandDispatcher.DEFAULT_MAX_LANES);
        }
        dispatcher.configureByteCapacity(maximumBytes);
    }

    private void execute(
        AbstractClientCommandHandler<Player, DataCollection> handler,
        Player player,
        DataCollection message
    ) {
        var monitor = timing;
        if (monitor == null) {
            handler.execute(player, message);
            return;
        }
        long started = System.nanoTime();
        boolean successful = false;
        try {
            handler.execute(player, message);
            successful = true;
        } finally {
            monitor.record(System.nanoTime() - started, successful);
        }
    }

    private void dispatch(
        Short code,
        CommandMetadata registered,
        Player player,
        DataCollection message,
        InvocationOwner owner) {
        var active = dispatcher;
        var handler = registered.handler();
        var mode = registered.mode();
        if (active == null || mode == ExecutionMode.INLINE) {
            if (owner == null || owner.current(player)) {
                runWithOwner(owner, player, () -> execute(handler, player, message));
            }
            return;
        }
        var connection = owner == null ? (player == null ? null : player.getConnection().orElse(null))
            : owner.connection();
        var room = mode == ExecutionMode.ROOM && player != null ? player.getCurrentRoom().orElse(null) : null;
        if ((mode == ExecutionMode.PLAYER && connection == null)
            || (mode == ExecutionMode.ROOM && (room == null || connection == null))) {
            if (isDebugEnabled()) {
                debug("CLIENT_COMMAND", "Rejected command ", code,
                    ": required connection/room context is unavailable for ", mode);
            }
            return;
        }
        Object key = switch (mode) {
            case PLAYER -> {
                var logicalLane = owner == null ? PlayerOwnership.incarnationOf(player).orElse(null)
                    : owner.binding().incarnation();
                yield new Lane(mode, logicalLane == null ? connection.getId() : logicalLane);
            }
            case ROOM -> new Lane(mode, room.getId());
            default -> null;
        };
        if (active.isExecuting(key)) {
            if (owner == null || owner.current(player)) {
                runWithOwner(owner, player, () -> execute(handler, player, message));
            }
            return;
        }
        // Detach the input before it crosses threads; retain its wire type.

        int laneCapacity = switch (mode) {
            case PLAYER -> playerLaneCapacity;
            case ROOM -> roomLaneCapacity;
            default -> 1; // Independent concurrent work has its own unique lane.
        };
        boolean accepted = active.submitPrepared(key, laneCapacity, active.currentPayloadBytes(), () -> {
            var bytes = message == null ? null : message.toBinaries();
            var dataType = message == null ? null : message.getType();
            return new CommandDispatcher.Prepared(bytes == null ? 0 : bytes.length, () -> {
                // A replacement connection or room change invalidates previously admitted mutations.
                if ((owner != null && !owner.current(player)) || (player != null
                    && ((connection != null
                    && (!connection.isActivated()
                    || player.getConnection().orElse(null) != connection))
                    || (mode == ExecutionMode.ROOM
                    && player.getCurrentRoom().orElse(null) != room)))) {
                    return;
                }
                var detached = bytes == null ? null : DataUtility.binariesToCollection(dataType, bytes);
                runWithOwner(owner, player, () -> execute(handler, player, detached));
            });
        });
        if (!accepted) {
            throw new CommandMailboxFullException("Client command mailbox is full");
        }
    }

    /**
     * Enables optional command timing before accepting requests; does not start a thread.
     */
    public void enableExecutionMonitoring() {
        timing = new CommandTiming();
        executionFeatures = true;
    }

    /**
     * Reads accumulated command execution timings.
     *
     * @return lifetime timing snapshot, or zero durations when diagnostics are disabled
     */
    public ExecutionStatistics executionStatistics() {
        var active = timing;
        return active == null
            ? new ExecutionStatistics(0, 0, 0, 0, 0, outstandingCommands())
            : active.snapshot(outstandingCommands());
    }

    /**
     * Stops opted-in admission/work before application teardown; inline behavior is unchanged.
     */
    public void stopDispatching() {
        var active = dispatcher;
        if (active != null) {
            active.close();
        }
    }

    /**
     * Stops dispatch within the remaining server shutdown budget.
     *
     * @param maximumWait remaining shutdown time
     */
    public void stopDispatching(Duration maximumWait) {
        var active = dispatcher;
        if (active != null) {
            active.close(maximumWait);
        }
    }

    /**
     * Clears all the list of commands.
     */
    public void clear() {
        stopDispatching();
        dispatcher = null;
        timing = null;
        executionFeatures = false;
        playerLaneCapacity = DEFAULT_PLAYER_MAILBOX_CAPACITY;
        roomLaneCapacity = DEFAULT_ROOM_MAILBOX_CAPACITY;
        inboundDispatchEnabled = false;
        commands.clear();
        metadata.clear();
        if (limits != null) {
            limits.clear();
            limits = null;
        }
    }

    /**
     * Coarse lifetime duration diagnostics; p95 is the upper bound of a power-of-two bucket.
     *
     * @param completed          number of completed invocations
     * @param failures           number of invocations that failed
     * @param averageNanos       mean observed execution time in nanoseconds
     * @param p95UpperBoundNanos upper bound of the bucket containing the 95th percentile, in nanoseconds
     * @param maximumNanos       maximum observed execution time in nanoseconds
     * @param outstanding        number of queued and running invocations
     */
    public record ExecutionStatistics(
        long completed,
        long failures,
        long averageNanos,
        long p95UpperBoundNanos,
        long maximumNanos,
        int outstanding) {
    }

    /**
     * Identifies the ordering lane by execution mode and logical identity.
     */
    private record Lane(ExecutionMode mode, Object identity) {
    }

    /**
     * Binds an authenticated invocation to the captured connection and logical generation.
     */
    private record InvocationOwner(PlayerLifecycleManager manager, ReliableConnection connection, Binding binding) {
        boolean current(Player player) {
            return manager.isCurrent(player, connection, binding);
        }
    }

    /**
     * Immutable dispatch and diagnostic metadata resolved once per command registration.
     *
     * @param handler     registered application handler
     * @param mode        configured execution mode, or INLINE for an unannotated handler
     * @param name        display name
     * @param description display description
     */
    private record CommandMetadata(AbstractClientCommandHandler<Player, DataCollection> handler,
                                   ExecutionMode mode, String name, String description) {
    }
}
