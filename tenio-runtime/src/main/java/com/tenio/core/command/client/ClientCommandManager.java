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
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.exception.AddedDuplicatedClientCommandException;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.Binding;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;

/**
 * The commands' management class.
 *
 * @since 0.5.0
 */
public final class ClientCommandManager extends SystemLogger {

    /**
     * Coarse lifetime duration diagnostics; p95 is the upper bound of a power-of-two bucket.
     *
     * @param completed number of completed invocations
     * @param failures number of invocations that failed
     * @param averageNanos mean observed execution time in nanoseconds
     * @param p95UpperBoundNanos upper bound of the bucket containing the 95th percentile, in nanoseconds
     * @param maximumNanos maximum observed execution time in nanoseconds
     * @param outstanding number of queued and running invocations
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
    private record InvocationOwner(PlayerLifecycleManager manager, Connection connection, Binding binding) {
        boolean current(Player player) {
            return manager.isCurrent(player, connection, binding);
        }
    }

    /**
     * Captures the handler type, name and description used by command registration.
     */
    private record CommandMetadata(Class<?> handlerClass, String name, String description) {
    }

    private static final int DISPATCH_CAPACITY = 1024;
    private static final int DISPATCH_CONCURRENCY = 128;

    private final Map<Short, AbstractClientCommandHandler<Player, DataCollection>> commands = new HashMap<>();
    private final Map<Short, CommandMetadata> metadata = new HashMap<>();
    private final ComponentAnnotations annotations;
    private volatile CommandLimits limits;

    private volatile CommandDispatcher dispatcher;
    private volatile CommandTiming timing;
    private volatile boolean executionFeatures;
    private int playerLaneCapacity = Integer.MAX_VALUE;

    /** Creates a manager that reads TenIO annotations through Java reflection. */
    public ClientCommandManager() {
        this(ComponentAnnotations.REFLECTION);
    }

    /**
     * Creates a manager using the host's component annotation resolver.
     *
     * @param annotations resolver for command metadata
     */
    public ClientCommandManager(ComponentAnnotations annotations) {
        this.annotations = annotations;
    }

    /**
     * Registers a command handler.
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
        if (binding != null) {
            if (binding.mailboxCapacity() <= 0) {
                throw new IllegalArgumentException("Command mailbox capacity must be positive");
            }
            if (binding.execution() == ExecutionMode.PLAYER) {
                playerLaneCapacity = Math.min(playerLaneCapacity, binding.mailboxCapacity());
            }
            if (binding.execution() != ExecutionMode.INLINE && dispatcher == null) {
                dispatcher = new CommandDispatcher(DISPATCH_CAPACITY, DISPATCH_CONCURRENCY);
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
        var display = commandMetadata(command, binding);
        commands.put(code, command);
        metadata.put(code, display);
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
        return new CommandMetadata(type, name.replaceAll("\\s+", " "), description.replaceAll("\\s+", " "));
    }

    /**
     * Formats a command code and its display metadata for diagnostics.
     *
     * @param code               the command code
     * @param includeDescription whether to include the optional description
     * @return the code and available display metadata
     */
    public String describeCommand(Short code, boolean includeDescription) {
        var handler = commands.get(code);
        if (handler == null) {
            return String.valueOf(code);
        }

        var display = metadata.get(code);
        if (display == null || display.handlerClass() != handler.getClass()) {
            // The live handler map can be updated directly by application code.
            display = commandMetadata(handler, annotations.find(handler.getClass(), ClientCommand.class));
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
     * Retrieves a map of all registered commands.
     *
     * @return a {@link Map} of all registered commands
     */
    public Map<Short, AbstractClientCommandHandler<Player, DataCollection>> getHandlers() {
        return commands;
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
     */
    public void invoke(Short code, Player player, DataCollection message) {
        invokeInternal(code, player, message, null);
    }

    /**
     * Admits a network command using the ownership generation captured from its actual sending
     * connection. Queued work is checked again on execution, and PLAYER lanes use the stable
     * connection identity, including across physical reconnects. A running handler is not
     * retroactively interrupted and remains responsible for application-level atomic state changes.
     *
     * @param code the registered command code
     * @param player the authenticated player
     * @param message the decoded command payload
     * @param manager the runtime connection authority
     * @param connection the actual sending connection
     * @param binding the exact authenticated ownership generation captured on admission
     * @since 2.0.0
     */
    public void invokeAuthenticated(Short code, Player player, DataCollection message, PlayerLifecycleManager manager,
            Connection connection, Binding binding) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(manager, "manager");
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(binding, "binding");
        invokeInternal(code, player, message, new InvocationOwner(manager, connection, binding));
    }

    private void invokeInternal(Short code, Player player, DataCollection message, InvocationOwner owner) {
        var handler = getHandler(code);
        if (handler == null || (owner != null && !owner.current(player))) {
            return;
        }
        var activeLimits = limits;
        if (activeLimits == null || !activeLimits.enabled()
                || activeLimits.allow(code, player == null ? null : player.getIdentity())) {
            if (executionFeatures) {
                dispatch(handler, player, message, owner);
            } else if (owner == null || owner.current(player)) {
                runWithOwner(owner, player, () -> handler.execute(player, message));
            }
        }
    }

    /**
     * Starts the shared application execution dispatcher before listeners activate.
     * Received events and commands use the same bounded execution service.
     */
    public void enableInboundDispatch() {
        if (dispatcher == null) {
            dispatcher = new CommandDispatcher(DISPATCH_CAPACITY, DISPATCH_CONCURRENCY);
        }
        executionFeatures = true;
    }

    /**
     * Admits decoded client work into the Player incarnation lane before application code runs.
     * The caller supplies generation validation; no provider callback waits for application code.
     * @param player authenticated Player at admission
     * @param connection actual sending connection
     * @param capacity maximum outstanding work for the lane
     * @param work the validated processing callback
     * @return true when the common dispatcher accepts the work
     */
    public boolean submitInbound(Player player, Connection connection, int capacity, Runnable work) {
        var active = dispatcher;
        if (active == null) {
            return false;
        }
        var incarnation = PlayerOwnership.incarnationOf(player).orElse(null);
        return active.submit(new Lane(ExecutionMode.PLAYER,
                incarnation == null ? connection.getId() : incarnation),
                Math.min(capacity, playerLaneCapacity), work);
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
            AbstractClientCommandHandler<Player, DataCollection> handler,
            Player player,
            DataCollection message, InvocationOwner owner) {
        var active = dispatcher;
        var binding = active == null ? null : annotations.find(handler.getClass(), ClientCommand.class);
        if (active == null || binding == null || binding.execution() == ExecutionMode.INLINE) {
            if (owner == null || owner.current(player)) {
                runWithOwner(owner, player, () -> execute(handler, player, message));
            }
            return;
        }
        var connection = owner == null ? (player == null ? null : player.getConnection().orElse(null))
                : owner.connection();
        var room = player == null ? null : player.getCurrentRoom().orElse(null);
        var mode = binding.execution();
        if ((mode == ExecutionMode.PLAYER && connection == null)
                || (mode == ExecutionMode.ROOM && (room == null || connection == null))) {
            if (isDebugEnabled()) {
                debug("CLIENT_COMMAND", "Rejected command ", binding.value(),
                        ": required connection/room context is unavailable for ", mode);
            }
            return;
        }
        Object logicalLane = owner == null ? (player == null ? null : PlayerOwnership.incarnationOf(player).orElse(null))
                : owner.binding().incarnation();
        Object key = switch (mode) {
            case PLAYER -> new Lane(mode, logicalLane == null ? connection.getId() : logicalLane);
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
        var detached = message == null
                ? null
                : DataUtility.binariesToCollection(message.getType(), message.toBinaries());
        boolean accepted = active.submit(
                key,
                binding.mailboxCapacity(),
                () -> {
                    // A replacement connection or room change invalidates previously admitted mutations.
                    if ((owner != null && !owner.current(player)) || (player != null
                            && ((connection != null
                            && (!connection.isActivated()
                            || player.getConnection().orElse(null) != connection))
                            || (mode == ExecutionMode.ROOM
                            && player.getCurrentRoom().orElse(null) != room)))) {
                        return;
                    }
                    runWithOwner(owner, player, () -> execute(handler, player, detached));
                }
        );
        if (!accepted) {
            throw new RejectedExecutionException("Client command mailbox is full");
        }
    }

    private static void runWithOwner(InvocationOwner owner, Player player, Runnable work) {
        if (owner == null) {
            work.run();
        } else {
            AuthenticatedCommandScope.run(player, owner.binding(), work);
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
     * Clears all the list of commands.
     */
    public void clear() {
        stopDispatching();
        dispatcher = null;
        timing = null;
        executionFeatures = false;
        playerLaneCapacity = Integer.MAX_VALUE;
        commands.clear();
        metadata.clear();
        if (limits != null) {
            limits.clear();
            limits = null;
        }
    }
}
