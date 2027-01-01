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

package com.tenio.core.network;

import com.tenio.common.logger.SystemLogger;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection.DatagramRoute;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.DatagramAssociationPolicy;
import com.tenio.core.network.entity.outbound.internal.OutboundQueueDispatcher;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Owns one physical reliable connection's serialized outbound delivery, including its optional
 * authenticated Datagram companion. The endpoint supplies only physical framing and retirement.
 *
 * @since 2.0.0
 */
final class ReliableOutboundRoute extends SystemLogger {

    private final ReliableConnection connection;
    private final ManagedConnection context;
    private final OutboundQueue queue;
    private final OutboundQueueDispatcher dispatcher;
    private final Executor application;
    private final NetworkWriterStatistic writeStats;
    private final Counters counters;
    private final Runnable closeRejectedFinal;
    private final Runnable closeFailed;
    private final DatagramAssociationScope scope;
    private boolean scheduled;
    private boolean closed;
    private final OutboundWriteDeadlines deadlines;
    private boolean finalQueued;
    private boolean writing;
    private long writeStarted;
    private long finalAdmitted;

    /**
     * Binds the exact connection to its shared queue and the endpoint's local writer.
     *
     * @param connection physical reliable connection
     * @param scope exact Datagram companion scope
     * @param application endpoint-owned asynchronous execution
     * @param encoder unprefixed Datagram encoder
     * @param reliableWriter writes one complete reliable packet
     * @param closeAfterFinal closes after the final local write
     * @param closeRejectedFinal closes when a final packet cannot be admitted
     * @param closeFailed retires a failed physical route
     * @param writeStats aggregate network statistics
     * @param counters endpoint admission and Datagram observations
     */
    ReliableOutboundRoute(ReliableConnection connection, DatagramAssociationScope scope,
                          Executor application, BinaryPacketEncoder encoder,
                          BiFunction<Packet, BooleanSupplier, CompletionStage<Void>> reliableWriter,
                          Supplier<CompletionStage<Void>> closeAfterFinal, Runnable closeRejectedFinal,
                          Runnable closeFailed, NetworkWriterStatistic writeStats, Counters counters,
                          OutboundWriteDeadlines deadlines) {
        this.connection = connection;
        context = ManagedConnection.require(connection);
        queue = context.fetchOutboundQueue();
        this.scope = scope;
        this.application = application;
        this.closeRejectedFinal = closeRejectedFinal;
        this.closeFailed = closeFailed;
        this.writeStats = writeStats;
        this.counters = counters;
        this.deadlines = deadlines;
        dispatcher = OutboundQueueDispatcher.withPacketWriterAndFinalPacketClose(queue, packet -> {
            if (packet.isDatagram()) {
                sendDatagram(packet, encoder);
                return CompletableFuture.completedFuture(null);
            }
            return beginReliableWrite(packet, reliableWriter);
        }, ignored -> { }, closeAfterFinal);
    }

    /**
     * Returns the exact physical connection owned by this route.
     *
     * @return bound connection
     */
    ReliableConnection connection() {
        return connection;
    }

    /**
     * Admits a packet under the same queue policy for all reliable transports.
     * Only the first pending offer schedules a drain.
     *
     * @param packet packet owned by this route
     */
    void offer(Packet packet) {
        boolean schedule = false;
        boolean rejectedFinal = false;
        OutboundQueue.Admission result;
        synchronized (this) {
            if (closed || finalQueued || !connection.isActivated()) {
                counters.ignoredClosing.increment();
                return;
            }
            // Write observers retain their packet metadata. The queue owns its payload reference.
            result = queue.put(packet.deepCopy());
            if (result == OutboundQueue.Admission.ENQUEUED) {
                counters.admitted.increment();
                finalQueued = packet.isMarkedAsLast();
                if (finalQueued && deadlines != null) {
                    finalAdmitted = System.nanoTime();
                    context.setOutboundFinalPending(true);
                    deadlines.track(this);
                }
                if (!scheduled) {
                    scheduled = true;
                    schedule = true;
                }
            } else {
                rejectedFinal = packet.isMarkedAsLast();
                if (rejectedFinal) {
                    finish();
                }
                context.addDroppedPackets(1);
                if (result.isCapacityRejection()) {
                    counters.rejectedCapacity.increment();
                    writeStats.updateWrittenDroppedPacketsByFull(1);
                } else if (result.isPolicyRejection()) {
                    counters.rejectedPolicy.increment();
                    writeStats.updateWrittenDroppedPacketsByPolicy(1);
                } else {
                    counters.rejectedOther.increment();
                }
            }
        }
        if (!result.isSilent() && (result.isCapacityRejection() || result.isPolicyRejection())
                && isWarnEnabled() && context.pollOutboundQueueFullWarning()) {
            warn("Outbound packet rejected: ", result, ", connectionId: ", connection.getId());
        }
        if (rejectedFinal) {
            closeRejectedFinal.run();
        } else if (schedule) {
            submit();
        }
    }

    private CompletionStage<Void> beginReliableWrite(Packet packet,
            BiFunction<Packet, BooleanSupplier, CompletionStage<Void>> writer) {
        synchronized (this) {
            if (closed) {
                return CompletableFuture.failedStage(new WriteAfterCloseException());
            }
            writing = true;
            writeStarted = System.nanoTime();
            if (deadlines != null) {
                deadlines.track(this);
            }
        }
        try {
            return writer.apply(packet, this::writeAllowed).whenComplete((ignored, failure) -> endWrite());
        } catch (RuntimeException | Error failure) {
            endWrite();
            throw failure;
        }
    }

    private synchronized boolean writeAllowed() {
        return !closed && connection.isActivated();
    }

    private synchronized void endWrite() {
        writing = false;
        if (deadlines != null && !finalQueued) {
            deadlines.untrack(this);
        }
    }

    void checkDeadlines(long now, long writeNanos, long finalNanos) {
        boolean finalExpired;
        synchronized (this) {
            if (closed) {
                return;
            }
            finalExpired = finalQueued && now - finalAdmitted >= finalNanos;
            if (!finalExpired && (!writing || now - writeStarted < writeNanos)) {
                return;
            }
            finish();
            queue.clear();
        }
        if (finalExpired) {
            counters.finalTimeouts.increment();
        } else {
            counters.writeTimeouts.increment();
        }
        try {
            application.execute(closeFailed);
        } catch (RuntimeException rejected) {
            if (isWarnEnabled()) {
                warn("Outbound deadline cleanup could not be scheduled on its route executor");
            }
        }
    }

    private void submit() {
        try {
            application.execute(this::drainOne);
        } catch (RuntimeException rejected) {
            fail(rejected);
        }
    }

    private void drainOne() {
        synchronized (this) {
            if (closed || !connection.isActivated()) {
                scheduled = false;
                return;
            }
        }
        try {
            dispatcher.dispatchNext().whenComplete((sent, failure) -> {
                if (failure != null) {
                    fail(failure);
                    return;
                }
                boolean more;
                synchronized (this) {
                    more = !closed && connection.isActivated() && !queue.isSnapshotEmpty();
                    if (!more) {
                        scheduled = false;
                    }
                }
                if (more) {
                    submit();
                }
            });
        } catch (RuntimeException failure) {
            fail(failure);
        }
    }

    private void sendDatagram(Packet packet, BinaryPacketEncoder encoder) {
        try {
            var copy = packet.deepCopy();
            copy.hasLengthPrefixed(false);
            byte[] encoded = encoder.encode(copy).getData();
            synchronized (this) {
                if (!closed && connection.isActivated()
                        && connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)
                        && encoded != null && encoded.length > 0 && sendDatagram(encoded)) {
                    counters.datagramsSent.increment();
                    writeStats.updateWrittenBytes(encoded.length);
                    writeStats.updateWrittenPackets(1);
                    context.addWrittenBytes(encoded.length);
                    return;
                }
            }
        } catch (IOException | RuntimeException failure) {
            // An unreliable send failure never closes or reroutes the reliable connection.
        }
        counters.datagramsDropped.increment();
        context.addDroppedPackets(1);
    }

    private boolean sendDatagram(byte[] encoded) throws IOException {
        var datagram = connection.getDatagramConnection().orElse(null);
        if (!(datagram instanceof DatagramRoute route)) {
            return false;
        }
        var sender = route.sender();
        var peer = route.getRemoteAddress();
        return route.isAvailable() && DatagramAssociationScope.matches(scope, sender)
                && DatagramAssociationPolicy.matchesPeer(connection.getRemoteAddress(), peer)
                && sender.send(ByteBuffer.wrap(encoded), peer) == encoded.length;
    }

    private void fail(Throwable failure) {
        synchronized (this) {
            if (closed || !connection.isActivated()) {
                scheduled = false;
                return;
            }
            finish();
        }
        if (isWarnEnabled()) {
            Throwable cause = outboundWarningCause(failure);
            if (cause != null) {
                warn("Outbound route failed: ", cause.getClass().getSimpleName());
            }
        }
        closeFailed.run();
    }

    /**
     * Unwraps completion failures and suppresses expected writes after closure.
     *
     * @param failure observed write failure
     * @return warning cause or null for expected closure
     */
    static Throwable outboundWarningCause(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        return failure instanceof WriteAfterCloseException ? null : failure;
    }

    /**
     * Stops offers and further drains before physical retirement.
     */
    synchronized void finish() {
        closed = true;
        if (finalQueued) {
            context.setOutboundFinalPending(false);
        }
        writing = false;
        if (deadlines != null) {
            deadlines.untrack(this);
        }
        scheduled = false;
    }

    /**
     * Endpoint-wide local counters, not end-to-end acknowledgements.
     */
    static final class Counters {

        final LongAdder admitted;
        final LongAdder rejectedCapacity;
        final LongAdder rejectedPolicy;
        final LongAdder rejectedOther;
        final LongAdder ignoredClosing;
        final LongAdder datagramsSent;
        final LongAdder datagramsDropped;
        final LongAdder writeTimeouts;
        final LongAdder finalTimeouts;

        /**
         * Creates independent counters for one endpoint.
         */
        Counters() {
            admitted = new LongAdder();
            rejectedCapacity = new LongAdder();
            rejectedPolicy = new LongAdder();
            rejectedOther = new LongAdder();
            ignoredClosing = new LongAdder();
            datagramsSent = new LongAdder();
            datagramsDropped = new LongAdder();
            writeTimeouts = new LongAdder();
            finalTimeouts = new LongAdder();
        }
    }
}
