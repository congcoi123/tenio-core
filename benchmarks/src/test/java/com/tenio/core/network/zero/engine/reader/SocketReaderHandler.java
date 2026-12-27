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

package com.tenio.core.network.zero.engine.reader;

import com.tenio.common.logger.SystemLogger;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.zero.engine.acceptor.AcceptorHandler;
import com.tenio.core.network.zero.engine.implement.ZeroWriterImpl;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.network.zero.handler.SocketIoHandler;
import com.tenio.core.transport.channel.LegacyWritableReadinessRegistry;
import com.tenio.core.transport.channel.ReliableStreamConnectionLifecycle;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import com.tenio.core.transport.channel.SelectorReliableStreamRegistry;
import com.tenio.core.transport.channel.SelectorSocketChannelReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.utility.ExceptionUtility;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SelectableChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

/**
 * Handles read/write events on socket channels using a {@link Selector}.
 *
 * <p>This class is part of the NIO event-driven loop that processes IO on
 * accepted TCP connections.
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>Register socket channels for read/write events</li>
 *   <li>Dispatch readable/writable keys to appropriate handlers</li>
 *   <li>Manage selection loop and wakeup mechanisms</li>
 *   <li>Notify {@link SocketIoHandler} for channel lifecycle events</li>
 * </ul>
 *
 * <p>Each reader thread runs in a loop, polling its selector and reacting
 * to channel readiness, ensuring non-blocking high-performance IO handling.
 *
 * @see AcceptorHandler
 * @see SocketIoHandler
 * @since 0.6.5
 */

public final class SocketReaderHandler extends SystemLogger {

  private static final AtomicInteger ID_GENERATOR = new AtomicInteger();

  /**
   * This selector manages {@link SocketChannel} instances.
   */
  private final Selector readableSelector;
  private final ByteBuffer readerBuffer;
  private final ConnectionManager connectionManager;
  private final NetworkReaderStatistic networkReaderStatistic;
  private final SocketIoHandler socketIoHandler;
  private final ZeroWriterImpl zeroWriter;
  private final ConcurrentMap<SelectionKey, Long> writableRetryGenerations = new ConcurrentHashMap<>();
  private final Queue<PendingClientSocketChannel> pendingClientSocketChannels;
  private final AtomicLong streamIdSequence = new AtomicLong();
  private final Thread internalProcess;
  private final BlockingQueue<Info> internalQueue;
  private final SelectorReliableStreamRegistry reliableStreamRegistry =
      new SelectorReliableStreamRegistry();
  private final LegacyWritableReadinessRegistry legacyWritableReadinessRegistry =
      new LegacyWritableReadinessRegistry();
  private final ReliableStreamConnectionLifecycle reliableStreamLifecycle =
      new ReliableStreamConnectionLifecycle(reliableStreamRegistry);

  /**
   * Constructor.
   *
   * @param readerBuffer           instance of {@link ByteBuffer}
   * @param connectionManager         instance of {@link ConnectionManager}
   * @param networkReaderStatistic instance of {@link NetworkReaderStatistic}
   * @param socketIoHandler        instance of {@link SocketIoHandler}
   * @throws IOException whenever any IO exception thrown
   */
  public SocketReaderHandler(ByteBuffer readerBuffer,
                             ConnectionManager connectionManager,
                             NetworkReaderStatistic networkReaderStatistic,
                             SocketIoHandler socketIoHandler) throws IOException {
    this(readerBuffer, connectionManager, networkReaderStatistic, socketIoHandler, null);
  }

  /**
   * Creates a reader handler connected to the legacy writer retry scheduler.
   *
   * @param readerBuffer buffer supplying the bytes to the reader fixture
   * @param connectionManager fixture connection manager
   * @param networkReaderStatistic fixture network reader statistic
   * @param socketIoHandler fixture socket io handler
   * @param zeroWriter fixture zero writer
   * @throws IOException if the fixture operation fails
   */
  public SocketReaderHandler(ByteBuffer readerBuffer,
                             ConnectionManager connectionManager,
                             NetworkReaderStatistic networkReaderStatistic,
                             SocketIoHandler socketIoHandler, ZeroWriterImpl zeroWriter) throws IOException {
    this.readerBuffer = readerBuffer;
    this.connectionManager = connectionManager;
    this.networkReaderStatistic = networkReaderStatistic;
    this.socketIoHandler = socketIoHandler;
    this.zeroWriter = zeroWriter;

    readableSelector = Selector.open();
    pendingClientSocketChannels = new ConcurrentLinkedQueue<>();
    internalQueue = new LinkedBlockingQueue<>();
    internalProcess = Thread.ofVirtual().name("socket-reader-" + ID_GENERATOR.incrementAndGet()).start(this::processInternalQueue);
  }

  /**
   * Registers a client socket to the reader selector.
   *
   * @param socketChannel {@link SocketChannel} a client channel
   * @param onSuccess     when its {@link SelectionKey} is ready
   * @param onFailed      it's failed to register this channel to a reader handler
   */
  public void registerClientSocketChannel(SocketChannel socketChannel,
                                          BiConsumer<SelectionKey, ReliableStreamRegistration> onSuccess,
                                          Runnable onFailed) {
    pendingClientSocketChannels.add(new PendingClientSocketChannel(socketChannel, onSuccess, onFailed));
    readableSelector.wakeup(); // this helps unblock the instruction select() in the method running()
  }

  /**
   * Opts a registered TCP selection key into the reliable-stream writable path.
   * Keys not registered here continue to use the legacy writer path.
   *
   * @param selectionKey exact key returned by this reader selector
   * @param stream reliable stream bound to that key and channel
   */
  public void registerReliableStream(SelectionKey selectionKey,
                                     SelectorSocketChannelReliableStream stream) {
    reliableStreamRegistry.register(selectionKey, stream);
  }

  /**
   * Registers a reliable stream and returns its physical connection generation.
   * The returned token must be retained by the connection owner and supplied when
   * retiring the stream.
   *
   * @param selectionKey exact key returned by this reader selector
   * @param stream reliable stream bound to that key and channel
   * @return physical connection generation
   */
  public long registerReliableStreamGeneration(SelectionKey selectionKey,
                                                SelectorSocketChannelReliableStream stream) {
    return reliableStreamLifecycle.register(selectionKey, stream);
  }

  /**
   * Retires a reliable stream only when key, stream identity and generation match.
   *
   * @param selectionKey exact selection key
   * @param stream expected stream instance
   * @param generation physical generation returned by registration
   * @return true when the exact generation was retired
   */
  public boolean retireReliableStreamGeneration(SelectionKey selectionKey,
      SelectorSocketChannelReliableStream stream, long generation) {
    return reliableStreamLifecycle.retire(selectionKey, stream, generation);
  }

  /**
   * Removes a reliable-stream registration without affecting other generations.
   *
   * @param selectionKey exact selection key
   * @param stream expected stream instance
   * @return true when the exact registration was removed
   */
  public boolean unregisterReliableStream(SelectionKey selectionKey,
                                         SelectorSocketChannelReliableStream stream) {
    return reliableStreamLifecycle.unregister(selectionKey, stream);
  }

  /**
   * Registers a generation-fenced callback for legacy TCP writable readiness.
   * The callback should enqueue bounded writer work; it must not block the selector.
   *
   * @param selectionKey exact key owned by this selector
   * @param generation physical connection generation
   * @param callback non-blocking writer scheduling callback
   */
  public void registerLegacyWritableCallback(SelectionKey selectionKey, long generation,
                                             Runnable callback) {
    legacyWritableReadinessRegistry.register(selectionKey, generation, callback);
  }

  /**
   * Connects this selector's writable readiness to the bounded worker retry scheduler.
   * Registration must be paired with {@link #retireLegacyWritableRetry(SelectionKey, long, ZeroWriterImpl)}
   * when the physical connection closes or is replaced.
   *
   * @param selectionKey selector registration exercised by the fixture
   * @param generation physical connection generation used by the fixture
   * @param connection connection state used by the fixture
   * @param writer writer used by the test
   */
  public void registerLegacyWritableRetry(SelectionKey selectionKey, long generation,
                                          Connection connection, ZeroWriterImpl writer) {
    writer.registerWritableRetry(selectionKey, generation, connection);
    try {
      legacyWritableReadinessRegistry.register(selectionKey, generation,
          () -> writer.signalWritableRetry(selectionKey, generation));
    } catch (RuntimeException failure) {
      writer.retireWritableRetry(selectionKey, generation);
      throw failure;
    }
  }

  /**
   * Retires both selector callback and worker ticket registration for the exact generation.
   *
   * @param selectionKey selector registration exercised by the fixture
   * @param generation physical connection generation used by the fixture
   * @param writer writer used by the test
   * @return the boolean supplied by the fixture
   */
  public boolean retireLegacyWritableRetry(SelectionKey selectionKey, long generation,
                                           ZeroWriterImpl writer) {
    boolean selectorRetired = legacyWritableReadinessRegistry.retire(selectionKey, generation);
    boolean workerRetired = writer.retireWritableRetry(selectionKey, generation);
    return selectorRetired || workerRetired;
  }

  /**
   * Retires the callback only if its connection generation still matches.
   *
   * @param selectionKey selector registration exercised by the fixture
   * @param generation physical connection generation used by the fixture
   * @return the boolean supplied by the fixture
   */
  public boolean retireLegacyWritableCallback(SelectionKey selectionKey, long generation) {
    return legacyWritableReadinessRegistry.retire(selectionKey, generation);
  }

  private void retireWritableRetry(SelectionKey selectionKey) {
    Long generation = writableRetryGenerations.remove(selectionKey);
    if (generation != null && zeroWriter != null) {
      retireLegacyWritableRetry(selectionKey, generation, zeroWriter);
    }
  }

  /**
   * Shutdown processing.
   *
   * @throws Exception whenever any exceptions thrown
   */
  public void shutdown() throws Exception {
    internalProcess.interrupt();
    internalQueue.clear();
    pendingClientSocketChannels.clear();
    readableSelector.wakeup(); // this helps unblock the instruction select() in the method running()
    for (SelectionKey selectionKey : readableSelector.keys()) {
      SelectableChannel channel = selectionKey.channel();
      if (channel instanceof SocketChannel socketChannel) {
        reliableStreamLifecycle.retire(selectionKey);
        retireWritableRetry(selectionKey);
        legacyWritableReadinessRegistry.retire(selectionKey);
        socketIoHandler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN);
      }
    }
    readableSelector.close();
  }

  /**
   * Processing. This should be run in a loop.
   */
  public void running() {
    try {
      // blocks until at least one channel is ready for the events you registered for
      if (readableSelector.selectedKeys().isEmpty()) {
        readableSelector.select();
      }
    } catch (IOException exception) {
      error(exception, "I/O reading/selection error: ", exception.getMessage());
    }

    // register channels to selector
    // readable selector was registered by OP_READ interested only socket channels,
    // but in some cases, we can receive "can writable" signal from those sockets
    PendingClientSocketChannel pendingSocketChannel;
    while ((pendingSocketChannel = pendingClientSocketChannels.poll()) != null) {
      try {
        SelectionKey selectionKey = pendingSocketChannel.channel().register(readableSelector, SelectionKey.OP_READ);
        SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
            new StreamId(streamIdSequence.incrementAndGet()), pendingSocketChannel.channel(),
            selectionKey, readableSelector);
        long generation = reliableStreamLifecycle.register(selectionKey, stream);
        ReliableStreamRegistration registration = new ReliableStreamRegistration(
            reliableStreamLifecycle, selectionKey, stream, generation);
        try {
          pendingSocketChannel.onSuccess().accept(selectionKey, registration);
          Connection connection = HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(pendingSocketChannel.channel());
          if (connection != null && zeroWriter != null) {
            registerLegacyWritableRetry(selectionKey, generation, connection, zeroWriter);
            writableRetryGenerations.put(selectionKey, generation);
            ConnectionContext.require(connection).attachRetirementAction(
                () -> retireLegacyWritableRetry(selectionKey, generation, zeroWriter));
          }
        } catch (RuntimeException exception) {
          registration.retire();
          throw exception;
        }
      } catch (ClosedChannelException | RuntimeException exception) {
        error(exception, "It was unable to register this channel to the selector: ", exception.getMessage());
        pendingSocketChannel.onFailed().run();
      }
    }

    if (readableSelector.selectedKeys().isEmpty()) {
      return;
    }

    var readyKeys = readableSelector.selectedKeys();
    var keyIterator = readyKeys.iterator();

    while (keyIterator.hasNext()) {
      SelectionKey selectionKey = keyIterator.next();
      // once a key is proceeded, it should be removed from the process to prevent
      // duplicating manipulation
      keyIterator.remove();

      if (selectionKey.isValid()) {
        // Reliable streams are opt-in. The registry uses the exact SelectionKey
        // instance, so stale events cannot reach a replacement connection.
        reliableStreamRegistry.dispatchWritable(selectionKey);
        legacyWritableReadinessRegistry.dispatchWritable(selectionKey);
        var selectableChannel = selectionKey.channel();
        var socketChannel = (SocketChannel) selectableChannel;
        readTcpData(socketChannel, selectionKey, readerBuffer);
      }
    }
  }

  /**
   * Pending channel-registration request with success and failure callbacks.
   */
  private record PendingClientSocketChannel(SocketChannel channel,
      BiConsumer<SelectionKey, ReliableStreamRegistration> onSuccess, Runnable onFailed) {
  }

  private void readTcpData(SocketChannel socketChannel, SelectionKey selectionKey,
                           ByteBuffer readerBuffer) {
    // retrieves connection by its socket channel
    var connection = HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel);

    if (connection == null) {
      if (isDebugEnabled()) {
        debug("READ TCP CHANNEL", "Reader handle a null connection with the socket channel: ",
            socketChannel.toString());
      }
      return;
    }

    if (!connection.isActivated()) {
      if (isDebugEnabled()) {
        debug("READ TCP CHANNEL", "Connection is inactivated: ", connection.toString());
      }
      return;
    }

    if (selectionKey.isValid() && selectionKey.isReadable()) {
      // prepares the buffer first
      readerBuffer.clear();
      // reads data from socket and write them to buffer
      int byteCount = 0;
      try {
        // this isOpen() && isConnected() method can only work if the server side decides to close
        // the socket. There is no way to know if the connection is closed on the client side
        byteCount = socketChannel.read(readerBuffer);
        if (byteCount == -1) {
          // no left data is available, should close the connection
          reliableStreamLifecycle.retire(selectionKey);
          retireWritableRetry(selectionKey);
          legacyWritableReadinessRegistry.retire(selectionKey);
          socketIoHandler.channelInactive(socketChannel, selectionKey,
              ConnectionDisconnectMode.LOST_IN_READ);
          return;
        }
      } catch (IOException exception) {
        if (isErrorEnabled() && !ExceptionUtility.messageContains(exception,
                ExceptionUtility.IGNORE_LOGGING_EXCEPTIONS)) {
          error(exception, "An exception was occurred on channel: ", socketChannel.toString());
        }
        socketIoHandler.connectionException(connection, exception);
      }
      if (byteCount > 0) {
        // update statistic data
        ConnectionContext.require(connection).addReadBytes(byteCount);
        networkReaderStatistic.updateReadBytes(byteCount);
        // ready to read data from buffer
        readerBuffer.flip();
        // reads data from buffer and transfers them to the next process
        byte[] binaries = new byte[readerBuffer.limit()];
        readerBuffer.get(binaries);

        // offload process
        internalQueue.add(new Info(connection, binaries));
      }
    }
  }

  private void processInternalQueue() {
    while (!Thread.currentThread().isInterrupted()) {
      try {
        Info info = internalQueue.take();

        socketIoHandler.connectionRead(info.connection, info.binaries);
      } catch (InterruptedException exception) {
        // InterruptedException is not an error
        // It’s a signal to stop the thread
        Thread.currentThread().interrupt();
      } catch (Throwable cause) {
        if (isErrorEnabled()) {
          error(cause);
        }
      }
    }
  }

  /**
   * Captures the connection and incoming byte batches for the socket reader.
   */
  private record Info(Connection connection, byte[] binaries) {}
}
