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

package com.tenio.core.network.zero.engine.implement;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.implement.HistoricalOutboundWarnings;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.ZeroWriter;
import com.tenio.core.network.zero.engine.manager.ConnectionTicketsQueueManager;
import com.tenio.core.network.zero.engine.writer.WriterHandler;
import com.tenio.core.network.zero.engine.writer.implement.DatagramWriterHandler;
import com.tenio.core.network.zero.engine.writer.implement.SocketWriterHandler;
import com.tenio.core.transport.channel.LegacyWritableRetryScheduler;
import java.io.IOException;
import java.nio.channels.SelectionKey;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The implementation for writer engine.
 *
 * @see ZeroWriter
 */
public final class ZeroWriterImpl extends AbstractZeroEngine implements ZeroWriter {

    private final AtomicInteger id;
    private final HistoricalOutboundWarnings historicalWarnings;
    private ConnectionTicketsQueueManager connectionTicketsQueueManager;
    private NetworkWriterStatistic networkWriterStatistic;
    private BinaryPacketEncoder binaryPacketEncoder;
    private LegacyWritableRetryScheduler writableRetryScheduler;

    private ZeroWriterImpl(EventManager eventManager, HistoricalOutboundWarnings historicalWarnings) {
        super(eventManager);
        this.historicalWarnings = historicalWarnings;
        id = new AtomicInteger(0);
        setName("writer");
    }

    /**
     * Creates a new instance of the socket writer.
     *
     * @param eventManager the instance of {@link EventManager}
     * @return a new instance of {@link ZeroWriter}
     */
    public static ZeroWriter newInstance(EventManager eventManager) {
        return new ZeroWriterImpl(eventManager, new HistoricalOutboundWarnings());
    }

    /**
     * Creates a historical writer with an explicitly configured backlog-warning fixture.
     *
     * @param eventManager event manager
     * @param historicalWarnings benchmark-only warning configuration
     * @return the historical writer
     */
    public static ZeroWriter newInstance(EventManager eventManager, HistoricalOutboundWarnings historicalWarnings) {
        return new ZeroWriterImpl(eventManager, historicalWarnings);
    }

    private WriterHandler createSocketWriterHandler() {
        var socketWriterHandler = SocketWriterHandler.newInstance();
        socketWriterHandler.setNetworkWriterStatistic(networkWriterStatistic);
        socketWriterHandler.setConnectionTicketsQueueManager(connectionTicketsQueueManager);
        socketWriterHandler.setPacketEncoder(binaryPacketEncoder);
        socketWriterHandler.allocateBuffer(getMaxBufferSize());

        return socketWriterHandler;
    }

    private WriterHandler createDatagramWriterHandler() {
        var datagramWriterHandler = DatagramWriterHandler.newInstance();
        datagramWriterHandler.setNetworkWriterStatistic(networkWriterStatistic);
        datagramWriterHandler.setConnectionTicketsQueueManager(connectionTicketsQueueManager);
        datagramWriterHandler.setPacketEncoder(binaryPacketEncoder);
        datagramWriterHandler.allocateBuffer(getMaxBufferSize());

        return datagramWriterHandler;
    }

    private void writing(BlockingQueue<Connection> connectionTicketsQueue,
                         WriterHandler socketWriterHandler,
                         WriterHandler datagramWriterHandler) {
        try {
            // Drain at most one selector-readiness retry before waiting for ordinary tickets.
            if (writableRetryScheduler != null) {
                writableRetryScheduler.dispatchOne();
            }
            Connection connection = connectionTicketsQueue.poll(50, TimeUnit.MILLISECONDS);
            if (connection != null) {
                processConnectionQueue(connection, socketWriterHandler, datagramWriterHandler);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Throwable cause) {
            if (isErrorEnabled()) {
                error(cause, "Interruption occurred when process a connection and its packet");
            }
        }
    }

    private void processConnectionQueue(Connection connection, WriterHandler socketWriterHandler,
                                     WriterHandler datagramWriterHandler) {
        // ignore a null or inactivated connection
        if (connection == null) {
            return;
        }

        // now we can iterate packets from queue to proceed
        var outboundQueue = ConnectionContext.require(connection).fetchOutboundQueue();
        // ignore the empty queue
        if (outboundQueue == null || outboundQueue.isSnapshotEmpty()) {
            return;
        }

        // when the connection is in-activated, just ignore its packets
        if (!connection.isActivated()) {
            outboundQueue.take();
            return;
        }

        var packet = outboundQueue.peek();
        // ignore the null packet and remove it from queue
        if (packet == null) {
            if (!outboundQueue.isSnapshotEmpty()) {
                outboundQueue.take();
            }

            return;
        }

        try {
            if (packet.isStream()) {
                socketWriterHandler.send(outboundQueue, connection, packet);
            } else if (packet.isDatagram()) {
                datagramWriterHandler.send(outboundQueue, connection, packet);
            }
        } catch (RuntimeException | Error failure) {
            if (packet.isMarkedAsLast()) {
                closeAfterFailedFinalWrite(connection);
            }
            throw failure;
        }
    }

    @Override
    public void enqueuePacket(Packet packet) {
        // retrieve all recipient connections from the packet
        var recipients = packet.getRecipients();
        if (recipients == null) {
            return;
        }

        // when there is only one recipient, no need to create clone packets
        if (recipients.size() == 1) {
            enqueuePacket(recipients.iterator().next(), packet);
        } else {
            var connectionIterator = recipients.iterator();

            // one connection needs one packet in its queue, need to clone the packet
            while (connectionIterator.hasNext()) {
                Connection connection = connectionIterator.next();
                enqueuePacket(connection, packet.deepCopy());
            }
        }

    }

    private void enqueuePacket(Connection connection, Packet packet) {
        // check the connection state one more time
        if (!connection.isActivated()) {
            return;
        }

        boolean scheduled = false;
        try {
            // loops through the outbound queue and handles its packets
            var outboundQueue = ConnectionContext.require(connection).fetchOutboundQueue();
            if (outboundQueue != null) {
                var result = outboundQueue.put(packet);
                if (result.isCapacityRejection()) {
                    ConnectionContext.require(connection).addDroppedPackets(1);
                    networkWriterStatistic.updateWrittenDroppedPacketsByFull(1);
                    if (!result.isSilent()) {
                        warnQueueRejection(connection, outboundQueue, "Full");
                    }
                } else if (result.isPolicyRejection()) {
                    ConnectionContext.require(connection).addDroppedPackets(1);
                    networkWriterStatistic.updateWrittenDroppedPacketsByPolicy(1);
                    if (!result.isSilent()) {
                        warnQueueRejection(connection, outboundQueue, "Policy");
                    }
                }
                if (result != OutboundQueue.Admission.ENQUEUED) {
                    packet.setRecipients(null);
                    return;
                }
                warnSlowQueue(connection);

                // duplicated entries are expected
                connectionTicketsQueueManager.getQueueByElementId(connection.getId()).add(connection);
                scheduled = true;

                packet.setRecipients(null);
            }
        } finally {
            if (!scheduled && packet.isMarkedAsLast()) {
                closeAfterFailedFinalWrite(connection);
            }
        }
    }

    private void closeAfterFailedFinalWrite(Connection connection) {
        try {
            if (connection.isActivated()) {
                connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
            }
        } catch (IOException | RuntimeException closeFailure) {
            if (isErrorEnabled()) {
                error(closeFailure, "Unable to close connection after a failed final write: ", connection.getId());
            }
        }
    }

    private void warnSlowQueue(Connection connection) {
        if (isWarnEnabled()) {
            int remaining = historicalWarnings.poll(connection);
            if (remaining > 0) {
                warn("[Slow Consuming Outbound Queue] Remaining: ", remaining, " > ", connection);
            }
        }
    }

    private void warnQueueRejection(Connection connection, OutboundQueue outboundQueue, String reason) {
        if (isWarnEnabled() && ConnectionContext.require(connection).pollOutboundQueueFullWarning()) {
            warn("[Outbound Queue ", reason, "] Rejected packet; depth: ", outboundQueue.getSnapshotSize(),
                    ", connectionId: ", connection.getId());
        }
    }

    @Override
    public NetworkWriterStatistic getNetworkWriterStatistic() {
        return networkWriterStatistic;
    }

    @Override
    public void setNetworkWriterStatistic(NetworkWriterStatistic networkWriterStatistic) {
        this.networkWriterStatistic = networkWriterStatistic;
    }

    @Override
    public void setPacketEncoder(BinaryPacketEncoder packetEncoder) {
        this.binaryPacketEncoder = packetEncoder;
    }

    /**
     * Registers a generation-fenced retry for a connection whose TCP socket has pending bytes.
     * The selector callback should call {@link #signalWritableRetry(SelectionKey, long)};
     * the worker callback only re-enqueues the connection ticket.
     *
     * @param key lookup key exercised by the test
     * @param generation physical connection generation used by the fixture
     * @param connection connection state used by the fixture
     */
    public void registerWritableRetry(SelectionKey key, long generation, Connection connection) {
        if (writableRetryScheduler == null) {
            throw new IllegalStateException("Writer must be initialized before retry registration");
        }
        if (connection == null) {
            throw new NullPointerException("connection");
        }
        writableRetryScheduler.register(key, generation,
                () -> connectionTicketsQueueManager.getQueueByElementId(connection.getId()).offer(connection));
    }

    /**
     * Non-blocking selector-thread signal; no socket write is performed here.
     *
     * @param key lookup key exercised by the test
     * @param generation physical connection generation used by the fixture
     * @return the legacy writable retry scheduler.signal result supplied by the fixture
     */
    public LegacyWritableRetryScheduler.SignalResult signalWritableRetry(SelectionKey key, long generation) {
        if (writableRetryScheduler == null) {
            return LegacyWritableRetryScheduler.SignalResult.STALE;
        }
        return writableRetryScheduler.signal(key, generation);
    }

    /**
     * Retires only the matching physical connection generation.
     *
     * @param key lookup key exercised by the test
     * @param generation physical connection generation used by the fixture
     * @return the boolean supplied by the fixture
     */
    public boolean retireWritableRetry(SelectionKey key, long generation) {
        return writableRetryScheduler != null && writableRetryScheduler.retire(key, generation);
    }

    @Override
    public void onInitialized() {
        connectionTicketsQueueManager = new ConnectionTicketsQueueManager(getThreadPoolSize());
        writableRetryScheduler = new LegacyWritableRetryScheduler(1024);
    }

    @Override
    public void onStarted() {
        // Do nothing
    }

    @Override
    public void onRunning() {
        var socketWriterHandler = createSocketWriterHandler();
        var datagramWriterHandler = createDatagramWriterHandler();
        var connectionTicketsQueue = connectionTicketsQueueManager.getQueueByIndex(id.getAndIncrement());

        while (!Thread.currentThread().isInterrupted() && !isStopping()) {
            if (isActivated()) {
                writing(connectionTicketsQueue, socketWriterHandler, datagramWriterHandler);
            }
        }
    }

    @Override
    public void onShutdown() {
        connectionTicketsQueueManager.clear();
        var retryScheduler = writableRetryScheduler;
        if (retryScheduler != null) {
            retryScheduler.shutdown();
        }
        writableRetryScheduler = null;
    }

    @Override
    public void onDestroyed() {
        // Do nothing
    }
}
