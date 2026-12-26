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
    private ConnectionTicketsQueueManager sessionTicketsQueueManager;
    private NetworkWriterStatistic networkWriterStatistic;
    private BinaryPacketEncoder binaryPacketEncoder;
    private LegacyWritableRetryScheduler writableRetryScheduler;

    private ZeroWriterImpl(EventManager eventManager) {
        super(eventManager);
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
        return new ZeroWriterImpl(eventManager);
    }

    private WriterHandler createSocketWriterHandler() {
        var socketWriterHandler = SocketWriterHandler.newInstance();
        socketWriterHandler.setNetworkWriterStatistic(networkWriterStatistic);
        socketWriterHandler.setSessionTicketsQueueManager(sessionTicketsQueueManager);
        socketWriterHandler.setPacketEncoder(binaryPacketEncoder);
        socketWriterHandler.allocateBuffer(getMaxBufferSize());

        return socketWriterHandler;
    }

    private WriterHandler createDatagramWriterHandler() {
        var datagramWriterHandler = DatagramWriterHandler.newInstance();
        datagramWriterHandler.setNetworkWriterStatistic(networkWriterStatistic);
        datagramWriterHandler.setSessionTicketsQueueManager(sessionTicketsQueueManager);
        datagramWriterHandler.setPacketEncoder(binaryPacketEncoder);
        datagramWriterHandler.allocateBuffer(getMaxBufferSize());

        return datagramWriterHandler;
    }

    private void writing(BlockingQueue<Connection> sessionTicketsQueue,
                         WriterHandler socketWriterHandler,
                         WriterHandler datagramWriterHandler) {
        try {
            // Drain at most one selector-readiness retry before waiting for ordinary tickets.
            if (writableRetryScheduler != null) {
                writableRetryScheduler.dispatchOne();
            }
            Connection session = sessionTicketsQueue.poll(50, TimeUnit.MILLISECONDS);
            if (session != null) {
                processSessionQueue(session, socketWriterHandler, datagramWriterHandler);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Throwable cause) {
            if (isErrorEnabled()) {
                error(cause, "Interruption occurred when process a session and its packet");
            }
        }
    }

    private void processSessionQueue(Connection session, WriterHandler socketWriterHandler,
                                     WriterHandler datagramWriterHandler) {
        // ignore a null or inactivated session
        if (session == null) {
            return;
        }

        // now we can iterate packets from queue to proceed
        var outboundQueue = ConnectionContext.require(session).fetchOutboundQueue();
        // ignore the empty queue
        if (outboundQueue == null || outboundQueue.isSnapshotEmpty()) {
            return;
        }

        // when the session is in-activated, just ignore its packets
        if (!session.isActivated()) {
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
                socketWriterHandler.send(outboundQueue, session, packet);
            } else if (packet.isDatagram()) {
                datagramWriterHandler.send(outboundQueue, session, packet);
            }
        } catch (RuntimeException | Error failure) {
            if (packet.isMarkedAsLast()) {
                closeAfterFailedFinalWrite(session);
            }
            throw failure;
        }
    }

    @Override
    public void enqueuePacket(Packet packet) {
        // retrieve all recipient sessions from the packet
        var recipients = packet.getRecipients();
        if (recipients == null) {
            return;
        }

        // when there is only one recipient, no need to create clone packets
        if (recipients.size() == 1) {
            enqueuePacket(recipients.iterator().next(), packet);
        } else {
            var sessionIterator = recipients.iterator();

            // one session needs one packet in its queue, need to clone the packet
            while (sessionIterator.hasNext()) {
                Connection session = sessionIterator.next();
                enqueuePacket(session, packet.deepCopy());
            }
        }

    }

    private void enqueuePacket(Connection session, Packet packet) {
        // check the session state one more time
        if (!session.isActivated()) {
            return;
        }

        boolean scheduled = false;
        try {
            // loops through the outbound queue and handles its packets
            var outboundQueue = ConnectionContext.require(session).fetchOutboundQueue();
            if (outboundQueue != null) {
                var result = outboundQueue.put(packet);
                if (result.isCapacityRejection()) {
                    ConnectionContext.require(session).addDroppedPackets(1);
                    networkWriterStatistic.updateWrittenDroppedPacketsByFull(1);
                    if (!result.isSilent()) {
                        warnQueueRejection(session, outboundQueue, "Full");
                    }
                } else if (result.isPolicyRejection()) {
                    ConnectionContext.require(session).addDroppedPackets(1);
                    networkWriterStatistic.updateWrittenDroppedPacketsByPolicy(1);
                    if (!result.isSilent()) {
                        warnQueueRejection(session, outboundQueue, "Policy");
                    }
                }
                if (result != OutboundQueue.Admission.ENQUEUED) {
                    packet.setRecipients(null);
                    return;
                }
                warnSlowQueue(session);

                // duplicated entries are expected
                sessionTicketsQueueManager.getQueueByElementId(session.getId()).add(session);
                scheduled = true;

                packet.setRecipients(null);
            }
        } finally {
            if (!scheduled && packet.isMarkedAsLast()) {
                closeAfterFailedFinalWrite(session);
            }
        }
    }

    private void closeAfterFailedFinalWrite(Connection session) {
        try {
            if (session.isActivated()) {
                session.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
            }
        } catch (IOException | RuntimeException closeFailure) {
            if (isErrorEnabled()) {
                error(closeFailure, "Unable to close session after a failed final write: ", session.getId());
            }
        }
    }

    private void warnSlowQueue(Connection session) {
        if (isWarnEnabled()) {
            int remaining = ConnectionContext.require(session).pollSlowConsumingOutboundQueueWarning();
            if (remaining > 0) {
                warn("[Slow Consuming Outbound Queue] Remaining: ", remaining, " > ", session);
            }
        }
    }

    private void warnQueueRejection(Connection session, OutboundQueue outboundQueue, String reason) {
        if (isWarnEnabled() && ConnectionContext.require(session).pollOutboundQueueFullWarning()) {
            warn("[Outbound Queue ", reason, "] Rejected packet; depth: ", outboundQueue.getSnapshotSize(),
                    ", sessionId: ", session.getId());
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
     * Registers a generation-fenced retry for a session whose TCP socket has pending bytes.
     * The selector callback should call {@link #signalWritableRetry(SelectionKey, long)};
     * the worker callback only re-enqueues the session ticket.
     *
     * @param key lookup key exercised by the test
     * @param generation physical connection generation used by the fixture
     * @param session connection state used by the fixture
     */
    public void registerWritableRetry(SelectionKey key, long generation, Connection session) {
        if (writableRetryScheduler == null) {
            throw new IllegalStateException("Writer must be initialized before retry registration");
        }
        if (session == null) {
            throw new NullPointerException("session");
        }
        writableRetryScheduler.register(key, generation,
                () -> sessionTicketsQueueManager.getQueueByElementId(session.getId()).offer(session));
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
        sessionTicketsQueueManager = new ConnectionTicketsQueueManager(getThreadPoolSize());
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
        var sessionTicketsQueue = sessionTicketsQueueManager.getQueueByIndex(id.getAndIncrement());

        while (!Thread.currentThread().isInterrupted() && !isStopping()) {
            if (isActivated()) {
                writing(sessionTicketsQueue, socketWriterHandler, datagramWriterHandler);
            }
        }
    }

    @Override
    public void onShutdown() {
        sessionTicketsQueueManager.clear();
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
