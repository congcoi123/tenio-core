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

package com.tenio.core.network.entity.outbound.internal;

import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.transport.protocol.ReliablePacketWriter;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Bridges a claimable outbound queue to one asynchronous packet writer.
 * One dispatch may be active at a time. A queue entry is acknowledged after
 * successful local completion (a packet-aware unreliable writer may account for a drop).
 * An encoding or synchronous write failure releases the claim.
 * The caller may invoke {@link #dispatchNext()} again to continue draining.
 *
 * @since 2.0.0
 */
public final class OutboundQueueDispatcher {

  private final OutboundQueue queue;
  private final Function<Packet, CompletionStage<Void>> packetWriter;
  private final Consumer<Throwable> writeFailureHandler;
  private final Supplier<CompletionStage<Void>> closeAfterFinalPacket;
  private boolean dispatchInFlight;
  private boolean finalPacketCommitted;
  private boolean terminalFailure;

  /**
   * Creates a dispatcher for one queue and one reliable writer.
   *
   * @param queue source outbound queue
   * @param writer ordered reliable writer
   * @param encoder converts a queued packet into its complete wire representation
   */
  public OutboundQueueDispatcher(OutboundQueue queue, ReliablePacketWriter writer,
      Function<Packet, ByteBuffer> encoder) {
    this(queue, writer, encoder, ignored -> { });
  }

  /**
   * Creates a dispatcher with a callback for terminal transport write failures.
   * A failed asynchronous reliable write is terminal for this connection: the peer
   * may have received a prefix, so retrying the complete packet could corrupt framing.
   * The queue is therefore cleared before this callback is invoked.
   *
   * @param queue source outbound queue
   * @param writer ordered reliable writer
   * @param encoder converts a queued packet into its complete wire representation
   * @param writeFailureHandler closes or otherwise retires the owning connection
   */
  public OutboundQueueDispatcher(OutboundQueue queue, ReliablePacketWriter writer,
      Function<Packet, ByteBuffer> encoder, Consumer<Throwable> writeFailureHandler) {
    this(queue, writer, encoder, writeFailureHandler, null);
  }

  /**
   * Opts one queue and writer into explicit final-packet handling.
   *
   * <p>After the marked packet is written and acknowledged, this dispatcher stops taking
   * packets, clears entries behind it and requests a drained close. The final dispatch
   * completes after close. The owner must use a dedicated queue and stop producers when
   * closing; this dispatcher does not own application connection teardown.
   *
   * @param queue source outbound queue
   * @param writer ordered reliable writer for that queue
   * @param encoder converts a queued packet to wire bytes
   * @param writeFailureHandler invoked when an asynchronous write fails
   * @param closeAfterFinalPacket requests the same writer's drained close
   * @return the opt-in dispatcher
   */
  public static OutboundQueueDispatcher withFinalPacketClose(OutboundQueue queue,
      ReliablePacketWriter writer, Function<Packet, ByteBuffer> encoder,
      Consumer<Throwable> writeFailureHandler,
      Supplier<CompletionStage<Void>> closeAfterFinalPacket) {
    return new OutboundQueueDispatcher(queue, writer, encoder, writeFailureHandler,
        Objects.requireNonNull(closeAfterFinalPacket, "closeAfterFinalPacket"));
  }

  private OutboundQueueDispatcher(OutboundQueue queue, ReliablePacketWriter writer,
      Function<Packet, ByteBuffer> encoder, Consumer<Throwable> writeFailureHandler,
      Supplier<CompletionStage<Void>> closeAfterFinalPacket) {
    this(queue, reliablePacketWriter(writer, encoder), writeFailureHandler, closeAfterFinalPacket);
  }

  /**
   * Opts a single queue into packet-aware writing, for a physical connection with
   * more than one transport. An unreliable delivery implementation must consume
   * a locally dropped datagram as a completed attempt and account for that drop;
   * an exceptional write remains terminal to this dispatcher.
   *
   * @param queue source outbound queue
   * @param packetWriter writes or locally consumes exactly one claimed packet
   * @param writeFailureHandler invoked on terminal asynchronous failures
   * @param closeAfterFinalPacket requests a drained close after the marked reliable packet
   * @return the packet-aware dispatcher
   */
  public static OutboundQueueDispatcher withPacketWriterAndFinalPacketClose(OutboundQueue queue,
      Function<Packet, CompletionStage<Void>> packetWriter, Consumer<Throwable> writeFailureHandler,
      Supplier<CompletionStage<Void>> closeAfterFinalPacket) {
    return new OutboundQueueDispatcher(queue, packetWriter, writeFailureHandler,
        Objects.requireNonNull(closeAfterFinalPacket, "closeAfterFinalPacket"));
  }

  private OutboundQueueDispatcher(OutboundQueue queue,
      Function<Packet, CompletionStage<Void>> packetWriter, Consumer<Throwable> writeFailureHandler,
      Supplier<CompletionStage<Void>> closeAfterFinalPacket) {
    this.queue = Objects.requireNonNull(queue, "queue");
    this.packetWriter = Objects.requireNonNull(packetWriter, "packetWriter");
    this.writeFailureHandler = Objects.requireNonNull(writeFailureHandler, "writeFailureHandler");
    this.closeAfterFinalPacket = closeAfterFinalPacket;
  }

  private static Function<Packet, CompletionStage<Void>> reliablePacketWriter(
      ReliablePacketWriter writer, Function<Packet, ByteBuffer> encoder) {
    Objects.requireNonNull(writer, "writer");
    Objects.requireNonNull(encoder, "encoder");
    return packet -> writer.write(Objects.requireNonNull(encoder.apply(packet), "encoder result"));
  }

  /**
   * Dispatches at most one packet. The returned value is {@code true} when a packet
   * was successfully written and acknowledged, or {@code false} when the queue is
   * empty, a final packet has been committed, or another dispatch is already active.
   * In final-packet mode, successful completion also waits for the drained close.
   * Encoding failure releases the claim; asynchronous write failure is terminal.
   *
   * @return completion of the dispatch attempt
   */
  public CompletionStage<Boolean> dispatchNext() {
    final Packet packet;
    synchronized (this) {
      if (terminalFailure) {
        return CompletableFuture.failedFuture(
            new IllegalStateException("Dispatcher is terminal after a reliable write failure"));
      }
      if (dispatchInFlight || finalPacketCommitted) {
        return CompletableFuture.completedFuture(false);
      }
      packet = queue.claim();
      if (packet == null) {
        return CompletableFuture.completedFuture(false);
      }
      dispatchInFlight = true;
    }

    final boolean closeAfterWrite;
    final CompletionStage<Void> write;
    try {
      closeAfterWrite = closeAfterFinalPacket != null && packet.isMarkedAsLast();
      write = Objects.requireNonNull(packetWriter.apply(packet), "writer result");
    } catch (RuntimeException exception) {
      releaseAfterFailure(packet);
      return CompletableFuture.failedFuture(exception);
    }

    CompletableFuture<Boolean> result = new CompletableFuture<>();
    write.whenComplete((ignored, failure) -> {
      if (failure != null) {
        // A failed reliable write may have partially reached the peer. Retrying this packet on
        // the same connection could duplicate data or desynchronize the peer.
        synchronized (this) {
          terminalFailure = true;
          dispatchInFlight = false;
        }
        queue.clear();
        try {
          writeFailureHandler.accept(failure);
        } catch (RuntimeException callbackFailure) {
          failure.addSuppressed(callbackFailure);
        }
        result.completeExceptionally(failure);
        return;
      }
      boolean acknowledged = queue.acknowledge(packet);
      if (acknowledged && closeAfterWrite) {
        finishFinalDispatch(result);
      } else {
        finishDispatch();
        if (acknowledged) {
          result.complete(true);
        } else {
          result.completeExceptionally(new IllegalStateException(
              "Outbound queue claim was invalidated before acknowledgement"));
        }
      }
    });
    return result;
  }

  private void finishFinalDispatch(CompletableFuture<Boolean> result) {
    synchronized (this) {
      finalPacketCommitted = true;
      dispatchInFlight = false;
    }
    try {
      queue.clear();
      var close = Objects.requireNonNull(closeAfterFinalPacket.get(), "drained close result");
      close.whenComplete((ignored, failure) -> {
        if (failure == null) {
          result.complete(true);
        } else {
          result.completeExceptionally(failure);
        }
      });
    } catch (RuntimeException failure) {
      result.completeExceptionally(failure);
    }
  }

  private void releaseAfterFailure(Packet packet) {
    queue.release(packet);
    finishDispatch();
  }

  private synchronized void finishDispatch() {
    dispatchInFlight = false;
  }
}
