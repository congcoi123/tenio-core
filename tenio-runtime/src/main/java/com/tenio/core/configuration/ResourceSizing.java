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

package com.tenio.core.configuration;

import com.tenio.core.command.client.CommandDispatcher;
import com.tenio.core.network.entity.outbound.packet.OutboundQueueBudget;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;

/**
 * Computes finite startup resource defaults from the JVM's effective CPU and heap limits.
 * The budgets are conservative logical workload limits, not reservations or a promise of capacity.
 * Application state, native memory, provider buffers and application I/O remain separate costs.
 *
 * @param processors effective JVM processors
 * @param heapBytes effective maximum JVM heap
 * @param commandLanes automatic active execution lanes
 * @param pendingCommands automatic queued/running command capacity
 * @param pendingCommandBytes automatic serialized command payload budget
 * @param admissions automatic concurrent admission capacity
 * @param adminCommands automatic background administration capacity
 * @param outboundBudgetBytes automatic shared outbound workload budget
 */
record ResourceSizing(int processors, long heapBytes, int commandLanes, int pendingCommands,
                      int pendingCommandBytes, int admissions, int adminCommands, long outboundBudgetBytes) {

    /** Active virtual lanes permitted per available processor, subject to heap and workload bounds. */
    private static final long LANES_PER_PROCESSOR = 128;
    /** Conservative memory allowance per active virtual lane for default sizing. */
    private static final long BYTES_PER_LANE = 128 * 1024;
    /** Conservative memory allowance per queued or running invocation for default sizing. */
    private static final long BYTES_PER_COMMAND = 32 * 1024;
    /** Pending work may include one additional invocation per active lane. */
    private static final long COMMANDS_PER_LANE = 2;
    /** Upper automatic command-lane bound; explicit advanced capacity remains independently validated. */
    private static final long MAX_AUTO_LANES = 16_384;
    /** Fraction of heap allocated to logical shared command payloads. */
    private static final long COMMAND_HEAP_DIVISOR = 16;
    /** Concurrent authentication slots per available processor. */
    private static final long ADMISSIONS_PER_PROCESSOR = 16;
    /** Conservative heap allowance per authentication task. */
    private static final long BYTES_PER_ADMISSION = 256 * 1024;
    /** Upper automatic authentication concurrency. */
    private static final long MAX_AUTO_ADMISSIONS = 256;
    /** Conservative heap allowance per background administration task. */
    private static final long BYTES_PER_ADMIN = 16L * 1024 * 1024;
    /** Upper automatic administration concurrency. */
    private static final long MAX_AUTO_ADMIN = 4;
    /** Absolute largest explicit queued/running invocation ceiling. */
    private static final long MAX_ADVANCED_COMMANDS = 262_144;
    /** Absolute largest explicit active-lane ceiling. */
    private static final long MAX_ADVANCED_LANES = 65_535;
    /** Absolute largest explicit authentication task ceiling. */
    private static final long MAX_ADVANCED_ADMISSIONS = 4_096;
    /** More permissive minimum assumed overhead per explicitly configured invocation. */
    private static final long ADVANCED_BYTES_PER_COMMAND = 8 * 1024;
    /** More permissive minimum assumed overhead per explicitly configured active lane. */
    private static final long ADVANCED_BYTES_PER_LANE = 16 * 1024;
    /** More permissive minimum assumed overhead per explicitly configured authentication task. */
    private static final long ADVANCED_BYTES_PER_ADMISSION = 32 * 1024;
    /** Maximum fraction of heap permitted for an explicit logical command payload limit. */
    private static final long ADVANCED_COMMAND_HEAP_DIVISOR = 4;

    /**
     * Snapshots the effective limits visible to the JVM at startup.
     *
     * @param players configured maximum registered players
     * @param rooms configured maximum rooms
     * @return bounded defaults for the running JVM
     */
    static ResourceSizing current(int players, int rooms) {
        Runtime runtime = Runtime.getRuntime();
        return derive(runtime.availableProcessors(), runtime.maxMemory(), players, rooms);
    }

    /**
     * Derives defaults from explicit inputs, independently of host-dependent allocation or telemetry.
     *
     * @param processors effective JVM processors
     * @param heapBytes maximum JVM heap in bytes
     * @param players configured maximum registered players
     * @param rooms configured maximum rooms
     * @return finite defaults, with positive capacity under every valid input
     */
    static ResourceSizing derive(int processors, long heapBytes, int players, int rooms) {
        if (processors < 1 || heapBytes < 1 || players < 1 || rooms < 1) {
            throw new IllegalArgumentException("Expected positive JVM and configured capacity limits");
        }
        long owners = (long) players + rooms;
        int lanes = positive(Math.min(Math.min(owners, processors * LANES_PER_PROCESSOR),
                Math.min(MAX_AUTO_LANES, heapBytes / BYTES_PER_LANE)));
        int commands = positive(Math.min(lanes * COMMANDS_PER_LANE, heapBytes / BYTES_PER_COMMAND));
        lanes = Math.min(lanes, commands);
        int commandBytes = positive(Math.min(CommandDispatcher.DEFAULT_MAX_BYTES, heapBytes / COMMAND_HEAP_DIVISOR));
        int admissions = positive(Math.min(Math.min(players, processors * ADMISSIONS_PER_PROCESSOR),
                Math.min(MAX_AUTO_ADMISSIONS, heapBytes / BYTES_PER_ADMISSION)));
        int admin = positive(Math.min(Math.min(MAX_AUTO_ADMIN, processors), heapBytes / BYTES_PER_ADMIN));
        long outbound = OutboundQueueBudget.capacityForHeap(heapBytes);
        return new ResourceSizing(processors, heapBytes, lanes, commands, commandBytes, admissions, admin, outbound);
    }

    /**
     * Bounds explicit outstanding application invocations.
     *
     * @return upper explicit invocation limit for this effective heap
     */
    int maximumCommands() {
        return positive(Math.min(MAX_ADVANCED_COMMANDS, heapBytes / ADVANCED_BYTES_PER_COMMAND));
    }

    /**
     * Bounds explicit concurrent application execution lanes.
     *
     * @return upper explicit active-lane limit for this effective heap
     */
    int maximumLanes() {
        return positive(Math.min(MAX_ADVANCED_LANES, heapBytes / ADVANCED_BYTES_PER_LANE));
    }

    /**
     * Bounds explicit concurrent authentication tasks.
     *
     * @return upper explicit authentication concurrency limit for this effective heap
     */
    int maximumAdmissions() {
        return positive(Math.min(MAX_ADVANCED_ADMISSIONS, heapBytes / ADVANCED_BYTES_PER_ADMISSION));
    }

    /**
     * Bounds explicit shared command payload bytes.
     *
     * @return upper explicit serialized command payload limit for this effective heap
     */
    int maximumCommandBytes() {
        return positive(Math.min(Integer.MAX_VALUE, heapBytes / ADVANCED_COMMAND_HEAP_DIVISOR));
    }

    /**
     * Allows a listener to host the configured Player population plus bounded admission headroom.
     * This is a physical connection ceiling, not a reservation or an aggregate across listeners.
     *
     * @param players configured maximum Players
     * @param admissions effective simultaneous admission limit
     * @return bounded default listener capacity
     */
    static int listenerConnections(int players, int admissions) {
        if (players < 1 || admissions < 1) {
            throw new IllegalArgumentException("Expected positive Player and admission limits");
        }
        return (int) Math.min(ConfiguredStreamListener.MAX_CONNECTIONS, (long) players + admissions);
    }

    private static int positive(long value) {
        return (int) Math.max(1, value);
    }
}
