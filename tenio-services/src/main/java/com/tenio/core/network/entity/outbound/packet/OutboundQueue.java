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

package com.tenio.core.network.entity.outbound.packet;

import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;

import java.util.LinkedList;
import java.util.Objects;
import java.util.Queue;

/**
 * Represents a thread-safe queue for managing outbound packets on the server.
 * This class defines the core functionality for packet queuing, including
 * packet management, queue size control, and policy enforcement.
 *
 * <p>Key features:
 * <ul>
 *   <li>Thread-safe packet queuing</li>
 *   <li>Queue size management and monitoring</li>
 *   <li>Packet policy enforcement</li>
 *   <li>Queue usage tracking</li>
 *   <li>FIFO packet processing</li>
 * </ul>
 *
 * <p>Thread safety: This class is designed to be thread-safe and can be
 * safely accessed from multiple threads. The implementation must ensure atomic
 * operations for queue modifications.
 *
 * @see Packet
 * @see OutboundQueuePolicy
 * @see DefaultOutboundQueuePolicy
 * @since 0.3.0
 */
public final class OutboundQueue implements OutboundQueuePolicy.QueueView {

    /**
     * Default bound for queued packet bytes.
     */
    public static final int DEFAULT_QUEUE_BYTES = 1_048_576;
    /**
     * Multiplier for expressing queue use as a percentage.
     */
    private static final int PERCENT_SCALE = 100;
    /**
     * Nanoseconds per millisecond for queue pressure age.
     */
    private static final long NANOS_PER_MILLISECOND = 1_000_000;
    /**
     * Multiplier for integral percentage comparisons without rounding.
     */
    private static final long PRESSURE_PERCENT_SCALE = 100L;
    /**
     * Queue utilization percentage at which pressure is reported.
     */
    private static final long PRESSURE_THRESHOLD_PERCENT = 80L;

    private final Queue<QueuedPacket> queue;
    private final OutboundQueueBudget sharedBudget;
    private long queuedBytes;
    private boolean retired;
    private long maximumBytes;
    private volatile int snapshotSize;
    private OutboundQueuePolicy outboundQueuePolicy;
    private int maxSize;
    private Monitor monitor;
    private Packet claimed;
    private Packet leasedPacket;
    private Delivery delivery;

    /**
     * Constructor.
     */
    public OutboundQueue() {
        this(null);
    }

    /**
     * Creates a queue sharing the runtime's aggregate admission budget.
     *
     * @param sharedBudget shared budget, or null for a standalone queue
     */
    public OutboundQueue(OutboundQueueBudget sharedBudget) {
        this.sharedBudget = sharedBudget;
        queue = new LinkedList<>();
        maximumBytes = DEFAULT_QUEUE_BYTES;
    }

    private static int payloadBytes(Packet packet) {
        byte[] data = packet.getData();
        return data == null ? 0 : data.length;
    }

    /**
     * Retrieves the last-in packet in the queue.
     *
     * @return the last-in {@link Packet} in the queue
     */
    public Packet peek() {
        synchronized (queue) {
            if (delivery == null) {
                return headPacket();
            }
            purgeExpired();
            claimed = headPacket();
            return claimed;
        }
    }

    /**
     * Claims the current head packet without removing it. A claimed packet is protected from
     * delivery-policy expiry/replacement until it is acknowledged or released. Only one claim
     * may be active at a time. This is intended for asynchronous writers that must retain queue
     * ownership until the local transport write completes.
     *
     * @return the claimed head packet, or {@code null} when the queue is empty or already claimed
     */
    public Packet claim() {
        synchronized (queue) {
            if (leasedPacket != null) {
                return null;
            }
            if (delivery != null) {
                purgeExpired();
            }
            leasedPacket = headPacket();
            if (leasedPacket != null) {
                claimed = leasedPacket;
            }
            return leasedPacket;
        }
    }

    /**
     * Removes a packet previously returned by {@link #claim()} after successful write completion.
     * The packet must still be the current claim and queue head.
     *
     * @param packet the exact packet instance returned by {@link #claim()}
     * @return {@code true} when the claim was acknowledged and removed
     */
    public boolean acknowledge(Packet packet) {
        Objects.requireNonNull(packet, "packet");
        synchronized (queue) {
            if (leasedPacket != packet || headPacket() != packet) {
                return false;
            }
            releaseEntry(queue.remove());
            leasedPacket = null;
            if (claimed == packet) {
                claimed = null;
            }
            snapshotSize = queue.size();
            if (monitor != null) {
                updatePressure();
            }
            return true;
        }
    }

    /**
     * Releases a claim after a failed or cancelled write, leaving the packet queued for retry.
     *
     * @param packet the exact packet instance returned by {@link #claim()}
     * @return {@code true} when the claim was released
     */
    public boolean release(Packet packet) {
        Objects.requireNonNull(packet, "packet");
        synchronized (queue) {
            if (leasedPacket != packet) {
                return false;
            }
            leasedPacket = null;
            if (claimed == packet) {
                claimed = null;
            }
            return true;
        }
    }

    /**
     * Retrieves the last-in packet in the queue and removes it as well.
     *
     * @return the last-in {@link Packet} in the queue
     */
    public Packet take() {
        synchronized (queue) {
            if (leasedPacket != null) {
                return null;
            }
            QueuedPacket head = queue.poll();
            Packet packet = head == null ? null : head.packet();
            if (head != null) {
                releaseEntry(head);
            }
            if (packet == claimed) {
                claimed = null;
            }
            snapshotSize = queue.size();
            if (monitor != null) {
                updatePressure();
            }
            return packet;
        }
    }

    @Override
    public boolean isSnapshotEmpty() {
        return snapshotSize == 0;
    }

    @Override
    public boolean isEmpty() {
        synchronized (queue) {
            snapshotSize = queue.size();
            return isSnapshotEmpty();
        }
    }

    @Override
    public boolean isSnapshotFull() {
        return snapshotSize >= maxSize;
    }

    @Override
    public boolean isFull() {
        synchronized (queue) {
            snapshotSize = queue.size();
            return isSnapshotFull();
        }
    }

    @Override
    public int getSnapshotSize() {
        return snapshotSize;
    }

    @Override
    public int getSize() {
        synchronized (queue) {
            snapshotSize = queue.size();
            return getSnapshotSize();
        }
    }

    /**
     * Sets the maximum allowed size of queue.
     *
     * @param maxSize the maximum {@code integer} allowed size of queue
     */
    public void configureMaxSize(int maxSize) {
        if (maxSize <= 0) {
            maxSize = Integer.MAX_VALUE;
        }
        this.maxSize = maxSize;
    }

    /**
     * Configures queue diagnostics and pressure event recording independently.
     * Call this method before making the queue available to other threads.
     *
     * @param diagnostics whether to track the high-water mark, packet drops, and pressure duration
     * @param history     the operational history recorder, or {@code null} to skip history recording
     * @param id          the connection ID associated with recorded events
     * @param transport   the transport name associated with recorded events
     */
    public void enableMonitoring(boolean diagnostics, OperationalHistory history, long id, String transport) {
        monitor = diagnostics || history != null ? new Monitor(diagnostics, history, id, transport) : null;
    }

    /**
     * Sets a set of rules for managing packets in queue.
     *
     * @param outboundQueuePolicy the implementation of {@link OutboundQueuePolicy} used to manage
     *                            packets in the queue
     * @see DefaultOutboundQueuePolicy
     */
    public void configureOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
        this.outboundQueuePolicy = outboundQueuePolicy;
    }

    @Override
    public float getPercentageUsed() {
        return maxSize == 0 ? 0.0f : (((float) snapshotSize * PERCENT_SCALE) / maxSize);
    }

    /**
     * Admits a packet subject to the configured policy and hard packet/byte bounds. Expected
     * capacity and policy rejections return enum results instead of throwing. The writer uses
     * the result to count drops, log visible rejections and schedule admitted packets.
     *
     * @param packet the packet proposed for admission
     * @return the admission outcome, never {@code null}
     * @throws RuntimeException if an unexpected admission failure occurs
     * @see DefaultOutboundQueuePolicy
     */
    public Admission put(Packet packet) {
        Objects.requireNonNull(packet, "packet");
        synchronized (queue) {
            if (retired) {
                return Admission.DROPPED;
            }
            if (delivery != null || packet.getDeliveryOptions() != null) {
                return enhancedPut(packet);
            }
            snapshotSize = queue.size();
            int bytes = payloadBytes(packet);
            long charge = OutboundQueueBudget.packetCharge(bytes);
            boolean reserved = !isSnapshotFull() && !exceedsByteLimit(bytes, 0) && reserveShared(charge);
            boolean capacityExceeded = !reserved;
            boolean admitted = false;
            try {
                var decision = Objects.requireNonNull(
                        outboundQueuePolicy.applyPolicy(this, packet, capacityExceeded), "policy decision");
                if (decision != Decision.ACCEPT || capacityExceeded) {
                    return reject(capacityExceeded, decision == Decision.REJECT_SILENTLY);
                }
                enqueue(packet, bytes);
                admitted = true;
            } finally {
                if (reserved && !admitted) {
                    releaseShared(charge);
                }
            }
            snapshotSize = queue.size();
            if (monitor != null) {
                if (monitor.diagnostics) {
                    monitor.highWater = Math.max(monitor.highWater, snapshotSize);
                }
                updatePressure();
            }
            return Admission.ENQUEUED;
        }
    }

    /**
     * Discards pending updates during replacement while preserving the leased head and any
     * admitted final response. The writer can acknowledge the head and then send the final
     * response even if replacement began after the response was admitted.
     */
    public void discardPending() {
        synchronized (queue) {
            var iterator = queue.iterator();
            boolean retained = false;
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var packet = entry.packet();
                if (packet == leasedPacket && !retained) {
                    retained = true;
                } else if (packet == leasedPacket || !packet.isMarkedAsLast()) {
                    iterator.remove();
                    releaseEntry(entry);
                }
            }
            claimed = leasedPacket;
            snapshotSize = queue.size();
            if (monitor != null) {
                updatePressure();
            }
        }
    }

    /**
     * Clears all packets from the queue.
     */
    public void clear() {
        synchronized (queue) {
            if (sharedBudget != null) {
                long charge = queuedBytes + queue.size() * OutboundQueueBudget.packetCharge(0);
                releaseShared(charge);
            }
            queue.clear();
            claimed = null;
            leasedPacket = null;
            queuedBytes = 0;
            snapshotSize = 0;
            if (monitor != null) {
                updatePressure();
            }
        }
    }

    /**
     * Permanently closes admission and releases every charge. A late offer racing physical
     * retirement cannot repopulate the queue after its final cleanup.
     */
    public void retire() {
        synchronized (queue) {
            retired = true;
            clear();
        }
    }

    /**
     * Enables a serialized-payload byte bound in addition to the existing packet bound. Configure
     * before publishing the queue; zero disables the byte bound.
     *
     * @param maximumBytes positive bound or zero
     */
    public void configureDeliveryByteLimit(long maximumBytes) {
        synchronized (queue) {
            configureByteLimit(maximumBytes);
            activateDelivery();
        }
    }

    /**
     * Configures logical payload accounting without activating optional delivery policies.
     *
     * @param maximumBytes byte ceiling, or zero to disable it on a standalone queue
     */
    public void configureByteLimit(long maximumBytes) {
        if (maximumBytes < 0) {
            throw new IllegalArgumentException("Negative byte limit");
        }
        synchronized (queue) {
            this.maximumBytes = maximumBytes;
        }
    }

    /**
     * Returns the logical serialized bytes held by pending packets and the writer's head.
     *
     * @return charged bytes
     */
    public long queuedBytes() {
        synchronized (queue) {
            return queuedBytes;
        }
    }

    private void activateDelivery() {
        if (delivery == null) {
            delivery = new Delivery();

        }
    }

    private Packet headPacket() {
        QueuedPacket head = queue.peek();
        return head == null ? null : head.packet();
    }

    private boolean exceedsByteLimit(int bytes, int credit) {
        return maximumBytes > 0 && bytes > maximumBytes - (queuedBytes - credit);
    }

    private boolean reserveShared(long charge) {
        return sharedBudget == null || sharedBudget.reserve(charge);
    }

    private void releaseShared(long charge) {
        if (sharedBudget != null) {
            sharedBudget.release(charge);
        }
    }

    private void releaseEntry(QueuedPacket entry) {
        queuedBytes -= entry.bytes();
        releaseShared(OutboundQueueBudget.packetCharge(entry.bytes()));
    }

    private void enqueue(Packet packet, int bytes) {
        queue.add(new QueuedPacket(packet, bytes));
        queuedBytes += bytes;
    }

    private boolean removable(Packet packet) {
        return packet != claimed && packet != leasedPacket
            && !packet.isFragmented() && !packet.isMarkedAsLast();
    }

    private void purgeExpired() {
        long now = System.nanoTime();
        var iterator = queue.iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var packet = entry.packet();
            long deadline = packet.getDeliveryDeadlineNanos();
            if (removable(packet) && deadline != 0 && now - deadline >= 0) {
                iterator.remove();
                releaseEntry(entry);
                if (monitor != null && monitor.diagnostics) {
                    delivery.expired++;
                }
            }
        }
        snapshotSize = queue.size();
        if (monitor != null) {
            updatePressure();
        }
    }

    private Admission enhancedPut(Packet packet) {
        activateDelivery();
        purgeExpired();
        var options = packet.getDeliveryOptions();
        if (options != null
            && packet.getDeliveryDeadlineNanos() != 0
            && System.nanoTime() - packet.getDeliveryDeadlineNanos() >= 0
            && !packet.isMarkedAsLast()
            && !packet.isFragmented()) {
            if (monitor != null && monitor.diagnostics) {
                delivery.expired++;
            }
            return Admission.EXPIRED;
        }
        QueuedPacket replacement = null;
        if (options != null
            && options.mode() == DeliveryOptions.Mode.REPLACEABLE
            && !packet.isMarkedAsLast()) {
            for (var entry : queue) {
                var pending = entry.packet();
                var previous = pending.getDeliveryOptions();
                if (removable(pending)
                    && previous != null
                    && previous.mode() == options.mode()
                    && options.key().equals(previous.key())
                    && packet.getTransportKind() == pending.getTransportKind()) {
                    replacement = entry;
                    break;
                }
            }
        }
        int packetBytes = payloadBytes(packet);
        int replacedBytes = replacement == null ? 0 : replacement.bytes();
        long finalSize = (long) queue.size() + (replacement == null ? 1 : 0);
        long charge = OutboundQueueBudget.packetCharge(packetBytes)
                - (replacement == null ? 0 : OutboundQueueBudget.packetCharge(replacedBytes));
        boolean localCapacityExceeded = finalSize > maxSize || exceedsByteLimit(packetBytes, replacedBytes);
        int position = replacement == null ? -1 : ((LinkedList<QueuedPacket>) queue).indexOf(replacement);
        if (replacement != null) {
            queue.remove(replacement);
            snapshotSize = queue.size();
        }
        boolean reserved = !localCapacityExceeded && reserveShared(charge);
        boolean capacityExceeded = !reserved;
        boolean admitted = false;
        try {
            var decision = Objects.requireNonNull(
                    outboundQueuePolicy.applyPolicy(this, packet, capacityExceeded), "policy decision");
            if (decision != Decision.ACCEPT || capacityExceeded) {
                if (capacityExceeded && options != null
                    && options.mode() == DeliveryOptions.Mode.BEST_EFFORT
                    && !packet.isMarkedAsLast()
                    && monitor != null && monitor.diagnostics) {
                    delivery.bestEffortDrops++;
                }
                return reject(capacityExceeded, decision == Decision.REJECT_SILENTLY);
            }
            enqueue(packet, packetBytes);
            admitted = true;
        } finally {
            if (!admitted) {
                if (reserved) {
                    releaseShared(charge);
                }
                if (replacement != null) {
                    ((LinkedList<QueuedPacket>) queue).add(position, replacement);
                }
                snapshotSize = queue.size();
            }
        }
        if (replacement != null) {
            queuedBytes -= replacedBytes;
            releaseShared(-charge);
            if (monitor != null && monitor.diagnostics) {
                delivery.replaced++;
            }
        }
        snapshotSize = queue.size();
        if (monitor != null) {
            if (monitor.diagnostics) {
                monitor.highWater = Math.max(monitor.highWater, snapshotSize);
            }
            updatePressure();
        }
        return Admission.ENQUEUED;
    }

    private Admission reject(boolean capacityExceeded, boolean silent) {
        if (capacityExceeded) {
            if (monitor != null && monitor.diagnostics) {
                monitor.fullDrops++;
            }
            return silent ? Admission.SILENTLY_DROPPED : Admission.DROPPED;
        }
        if (monitor != null && monitor.diagnostics) {
            monitor.policyDrops++;
        }
        return silent ? Admission.SILENTLY_POLICY_REJECTED : Admission.POLICY_REJECTED;
    }

    /**
     * Reads outbound delivery diagnostics.
     *
     * @return enhanced delivery diagnostics, or unavailable values when disabled
     */
    public DeliveryStatistics deliveryStatistics() {
        synchronized (queue) {
            if (delivery == null) {
                return new DeliveryStatistics(-1, -1, -1, -1);
            }
            boolean diagnostics = monitor != null && monitor.diagnostics;
            return new DeliveryStatistics(
                queuedBytes,
                diagnostics ? delivery.expired : -1,
                diagnostics ? delivery.replaced : -1,
                diagnostics ? delivery.bestEffortDrops : -1
            );
        }
    }

    /**
     * Returns a snapshot of outbound queue statistics.
     *
     * <p>The default implementation uses {@link #getSnapshotSize()} for depth, returns {@code -1}
     * for capacity, high-water mark, and drop counters, and returns {@code 0} for pressure age.
     *
     * @return the outbound queue statistics snapshot
     */
    public Statistics statistics() {
        synchronized (queue) {
            if (monitor == null || !monitor.diagnostics) {
                return new Statistics(snapshotSize, maxSize, -1, -1, -1, 0);
            }
            long age = monitor.pressured ? (System.nanoTime() - monitor.pressureSince) / NANOS_PER_MILLISECOND : 0;
            return new Statistics(snapshotSize, maxSize, monitor.highWater, monitor.fullDrops, monitor.policyDrops, age);
        }
    }

    private void updatePressure() {
        boolean next = maxSize > 0 && snapshotSize * PRESSURE_PERCENT_SCALE >= maxSize * PRESSURE_THRESHOLD_PERCENT;
        if (next != monitor.pressured) {
            monitor.pressured = next;
            if (monitor.diagnostics) {
                monitor.pressureSince = next ? System.nanoTime() : 0;
            }
            if (monitor.history != null) {
                monitor.history.record(monitor.id, monitor.transport, next ? OperationalHistory.Kind.PRESSURE_START
                    : OperationalHistory.Kind.PRESSURE_END, "outbound queue 80% threshold");
            }
        }
    }

    @Override
    public String toString() {
        return "OutboundQueue{" +
            "outboundQueuePolicyType=" + (outboundQueuePolicy == null ? null : outboundQueuePolicy.getClass().getName()) +
            ", maxSize=" + maxSize +
            ", snapshotSize=" + snapshotSize +
            '}';
    }

    /**
     * Enables queue diagnostics and optionally records queue pressure events.
     * Call this method before making the connection available to other threads.
     *
     * @param history   the operational history recorder, or {@code null} to skip history recording
     * @param id        the connection ID associated with recorded events
     * @param transport the transport name associated with recorded events
     * @see #enableMonitoring(boolean, OperationalHistory, long, String)
     */
    public void enableMonitoring(OperationalHistory history, long id, String transport) {
        enableMonitoring(true, history, id, transport);
    }

    /**
     * Delegates to {@link #put(Packet)}, preserving its admission result. Delivery metadata is
     * handled by the queue's normal admission path; callers can use {@code put} for all packets.
     *
     * @param packet the packet proposed for admission
     * @return the admission outcome from {@code put}, never {@code null}
     */
    public Admission putWithDelivery(Packet packet) {
        return put(packet);
    }

    /**
     * Outcome of basic or enhanced queue admission. Silent outcomes suppress rejection warnings
     * while retaining the same capacity or policy drop counters.
     */
    public enum Admission {

        /**
         * Queued successfully.
         */
        ENQUEUED,
        /**
         * Deadline elapsed before admission.
         */
        EXPIRED,
        /**
         * Packet rejected at a hard packet or byte bound; allow a rejection warning.
         */
        DROPPED,
        /**
         * Packet rejected by policy within hard bounds; allow a rejection warning.
         */
        POLICY_REJECTED,
        /**
         * Packet rejected at a hard packet or byte bound without a rejection warning.
         */
        SILENTLY_DROPPED,
        /**
         * Packet rejected by policy within hard bounds without a rejection warning.
         */
        SILENTLY_POLICY_REJECTED;

        /**
         * Determines whether this result counts as a capacity drop.
         *
         * @return {@code true} for either visible or silent capacity rejection
         */
        public boolean isCapacityRejection() {
            return this == DROPPED || this == SILENTLY_DROPPED;
        }

        /**
         * Determines whether this result counts as a policy drop.
         *
         * @return {@code true} for either visible or silent policy rejection
         */
        public boolean isPolicyRejection() {
            return this == POLICY_REJECTED || this == SILENTLY_POLICY_REJECTED;
        }

        /**
         * Determines whether the policy suppressed rejection warnings for this result.
         *
         * @return {@code true} when a rejection must be counted without a warning
         */
        public boolean isSilent() {
            return this == SILENTLY_DROPPED || this == SILENTLY_POLICY_REJECTED;
        }
    }

    /**
     * One queued occurrence and its admitted logical payload charge.
     */
    private record QueuedPacket(Packet packet, int bytes) {
    }

    /**
     * Tracks queue pressure, high-water mark, drop counters and diagnostic history.
     */
    private static final class Monitor {

        final boolean diagnostics;
        final OperationalHistory history;
        final long id;
        final String transport;
        int highWater;
        long fullDrops;
        long policyDrops;
        boolean pressured;
        long pressureSince;

        Monitor(boolean diagnostics, OperationalHistory history, long id, String transport) {
            this.diagnostics = diagnostics;
            this.history = history;
            this.id = id;
            this.transport = transport;
        }
    }

    /**
     * Accounts queued delivery bytes and replaceable or expired messages.
     */
    private static final class Delivery {

        long expired;
        long replaced;
        long bestEffortDrops;

        /**
         * Creates independent packet delivery accounting maps and the initial byte bound.
         */
        private Delivery() {
        }
    }

    /**
     * A snapshot of outbound queue occupancy, packet drops, and pressure.
     *
     * @param depth             the last recorded number of packets in the queue
     * @param capacity          the maximum number of packets the queue can hold, or {@code -1} if unavailable
     * @param highWater         the highest recorded queue depth since diagnostics began, or {@code -1}
     *                          if unavailable
     * @param fullDrops         the number of packets rejected because the queue was full, or {@code -1}
     *                          if unavailable
     * @param policyDrops       the number of packets rejected for violating the outbound queue policy,
     *                          or {@code -1} if unavailable
     * @param pressureAgeMillis the elapsed time in milliseconds since the current period of queue
     *                          pressure began, or {@code 0} if the queue is below the pressure threshold or pressure
     *                          tracking is unavailable
     */
    public record Statistics(int depth, int capacity, int highWater, long fullDrops, long policyDrops,
                             long pressureAgeMillis) {
    }

    /**
     * Queued bytes and additional policy outcomes; counters are -1 without monitor diagnostics.
     *
     * @param queuedBytes     current bytes awaiting delivery
     * @param expired         number of queued messages removed when their deadlines elapsed
     * @param replaced        number of queued messages superseded by newer messages
     * @param bestEffortDrops number of best-effort writes dropped under congestion
     */
    public record DeliveryStatistics(long queuedBytes, long expired, long replaced, long bestEffortDrops) {
    }
}
