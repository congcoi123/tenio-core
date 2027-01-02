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

package com.tenio.core.transport.nio;

import java.io.IOException;
import java.nio.channels.Selector;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * One selector owner for the accepted streams of a provider listener. The owner
 * survives listener retirement until the last handed-off connection closes.
 * Native waits use a dedicated daemon platform thread, never a virtual carrier.
 *
 * @since 2.0.0
 */
final class NioTcpStreamReactor {

  /**
   * Limits state-update work before processing selected keys for fair progress.
   */
  private static final int MAX_UPDATES_PER_TURN = 256;

  /**
   * Sentinel for a connection without an active drain deadline.
   */
  static final long NO_DEADLINE = Long.MAX_VALUE;

  private final Selector selector;
  private final Consumer<Throwable> failureHandler;
  private final Set<NioTcpStreamConnection> owned;
  private final ConcurrentLinkedQueue<NioTcpStreamConnection> updates;
  private final Map<NioTcpStreamConnection, DrainDeadline> deadlineByConnection;
  private final PriorityQueue<DrainDeadline> deadlines;
  private volatile boolean retired;

  /**
   * Creates and starts the single selector owner.
   *
   * @param failureHandler internal listener wakeup for a fatal reactor failure
   * @throws IOException if the selector cannot be opened
   */
  NioTcpStreamReactor(Consumer<Throwable> failureHandler) throws IOException {
    this.failureHandler = failureHandler;
    selector = Selector.open();
    owned = ConcurrentHashMap.newKeySet();
    updates = new ConcurrentLinkedQueue<>();
    deadlineByConnection = new HashMap<>();
    deadlines = new PriorityQueue<>();
    try {
      Thread.ofPlatform().daemon().name("tenio-nio-tcp-reactor").start(this::run);
    } catch (RuntimeException | Error failure) {
      try {
        selector.close();
      } catch (IOException cleanup) {
        failure.addSuppressed(cleanup);
      }
      throw failure;
    }
  }

  /**
   * Publishes an accepted connection for selector registration by the owner.
   *
   * @param connection connection with a nonblocking socket
   * @throws IOException if the reactor can no longer accept new connections
   */
  synchronized void register(NioTcpStreamConnection connection) throws IOException {
    if (retired) {
      throw new IOException("TCP reactor retired");
    }
    owned.add(connection);
    request(connection);
  }

  /**
   * Coalesces state changes into at most one queued token per owned connection.
   * The token is cleared before processing, so concurrent changes are observed
   * by the current refresh or by another queued update.
   *
   * @param connection changed connection
   */
  void request(NioTcpStreamConnection connection) {
    if (!connection.markUpdate()) {
      return;
    }
    synchronized (this) {
      if (!owned.contains(connection)) {
        connection.clearUpdate();
        return;
      }
      updates.add(connection);
      selector.wakeup();
    }
  }

  /**
   * Removes a physically closed stream from the owner on the reactor thread.
   *
   * @param connection closed connection
   */
  void detach(NioTcpStreamConnection connection) {
    synchronized (this) {
      owned.remove(connection);
    }
    removeDeadline(connection);
  }

  /**
   * Stops accepting new connections while allowing handed-off streams to finish.
   */
  synchronized void retire() {
    retired = true;
    selector.wakeup();
  }

  /**
   * Registers or refreshes a socket on the reactor and updates its deadline.
   *
   * @param connection owned connection
   */
  private void refresh(NioTcpStreamConnection connection) {
    if (!owned.contains(connection)) {
      return;
    }
    try {
      connection.refresh(selector, System.nanoTime());
      if (owned.contains(connection)) {
        long due = connection.nextDeadline();
        DrainDeadline previous = deadlineByConnection.get(connection);
        if (previous != null && previous.nanos() == due) {
          return;
        }
        removeDeadline(connection);
        if (due != NO_DEADLINE) {
          var next = new DrainDeadline(connection, due);
          deadlineByConnection.put(connection, next);
          deadlines.add(next);
        }
      }
    } catch (IOException | RuntimeException | Error failure) {
      connection.finish(failure);
    }
  }

  /**
   * Removes the exact previous deadline rather than accumulating stale timer entries.
   *
   * @param connection connection whose state changed
   */
  private void removeDeadline(NioTcpStreamConnection connection) {
    var previous = deadlineByConnection.remove(connection);
    if (previous != null) {
      deadlines.remove(previous);
    }
  }

  /**
   * Processes at most one bounded batch of pending state updates.
   */
  private void refreshUpdates() {
    for (int count = 0; count < MAX_UPDATES_PER_TURN; count++) {
      var connection = updates.poll();
      if (connection == null) {
        return;
      }
      connection.clearUpdate();
      refresh(connection);
    }
  }

  /**
   * Checks expired drain deadlines on the same thread that owns socket I/O.
   */
  private void expireDeadlines() {
    for (;;) {
      var next = deadlines.peek();
      if (next == null || System.nanoTime() - next.nanos() < 0) {
        return;
      }
      deadlines.remove();
      deadlineByConnection.remove(next.connection());
      refresh(next.connection());
    }
  }

  /**
   * Runs the shared selector until the retired listener has no live streams.
   */
  private void run() {
    Throwable failure = null;
    try {
      for (;;) {
        refreshUpdates();
        expireDeadlines();
        if (retired && owned.isEmpty()) {
          return;
        }
        if (!updates.isEmpty()) {
          // Poll only when already holding work, not while idle.
          selector.selectNow();
        } else if (deadlines.isEmpty()) {
          selector.select();
        } else {
          long remaining = deadlines.peek().nanos() - System.nanoTime();
          selector.select(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
        }
        var keys = selector.selectedKeys().iterator();
        while (keys.hasNext()) {
          var key = keys.next();
          keys.remove();
          if (key.attachment() instanceof NioTcpStreamConnection connection
              && owned.contains(connection)) {
            try {
              // Refresh deadlines before processing a stale selection notification.
              refresh(connection);
              if (key.isValid() && owned.contains(connection)) {
                connection.ready(key);
                refresh(connection);
              }
            } catch (IOException | RuntimeException | Error error) {
              connection.finish(error);
            }
          }
        }
      }
    } catch (IOException | RuntimeException | Error error) {
      failure = error;
    } finally {
      synchronized (this) {
        retired = true;
      }
      if (failure != null) {
        // Wake the acceptor so a failed shared selector cannot leave an apparently
        // active listener accepting sockets it is no longer able to service.
        try {
          failureHandler.accept(failure);
        } catch (RuntimeException | Error notificationFailure) {
          if (notificationFailure != failure) {
            failure.addSuppressed(notificationFailure);
          }
        }
      }
      for (var connection : new ArrayList<>(owned)) {
        connection.finish(failure == null ? new IOException("TCP reactor stopped") : failure);
      }
      updates.clear();
      deadlines.clear();
      deadlineByConnection.clear();
      try {
        selector.close();
      } catch (IOException closeFailure) {
        if (failure != null && failure != closeFailure) {
          failure.addSuppressed(closeFailure);
        }
      }
    }
  }

  /**
   * Active owner-thread drain timer, ordered by the monotonic deadline.
   *
   * @param connection exact stream to retire
   * @param nanos monotonic deadline
   */
  private record DrainDeadline(NioTcpStreamConnection connection, long nanos)
      implements Comparable<DrainDeadline> {

    @Override
    public int compareTo(DrainDeadline other) {
      return Long.compare(nanos - other.nanos, 0);
    }
  }
}
