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

package com.tenio.core.transport.staging;

import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Controlled recovery workload on a disposable loopback listener. */
final class LocalPilotRecoveryScenarios {
  private static final int TIMEOUT_SECONDS = 8;
  private static final int PEERS = 6;
  private static final int WAVES = 3;
  private static final int REQUESTS_PER_PEER = 24;

  private LocalPilotRecoveryScenarios() { }

  /**
   * Sequential waves retire and reuse capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  static void sequentialWavesRetireAndReuseCapacity() throws Exception {
    var errors = new AtomicInteger();
    var nextIdentity = new AtomicInteger();
    var verifiedReplies = new AtomicInteger();
    try (var app = Executors.newFixedThreadPool(3);
         var clients = Executors.newVirtualThreadPerTaskExecutor()) {
      var plan = new LocalStagingPilot.Plan(new StagedPlayerEndpoint.Settings(
          true, 0, PEERS, 24, 64 * 1024), StreamPacketEndpoint.DrainPolicy.defaults());
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan, app, (connection, player) -> {
        player.associate("fixture-" + nextIdentity.incrementAndGet());
        return input -> player.write(ByteBuffer.wrap(input));
      }, ignored -> errors.incrementAndGet());
      try {
        pilot.start().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        var address = pilot.snapshot().address().orElseThrow();
        for (int wave = 0; wave < WAVES; wave++) {
          final int waveId = wave;
          var connected = new CountDownLatch(PEERS);
          var continueAfterSnapshot = new CountDownLatch(1);
          var peers = new ArrayList<Future<Void>>(PEERS);
          try {
            for (int peer = 0; peer < PEERS; peer++) {
              final int clientId = peer;
              peers.add(clients.submit(() -> {
                try (var socket = connect(address)) {
                  exchange(socket, waveId, clientId, 0);
                  verifiedReplies.incrementAndGet();
                  connected.countDown();
                  await(continueAfterSnapshot);
                  for (int sequence = 1; sequence < REQUESTS_PER_PEER; sequence++) {
                    exchange(socket, waveId, clientId, sequence);
                    verifiedReplies.incrementAndGet();
                  }
                  socket.shutdownOutput();
                  require(socket.getInputStream().read() == -1, "peer EOF should retire cleanly");
                }
                return null;
              }));
            }

            await(connected);
            var active = pilot.snapshot();
            require(active.routes().active() == PEERS, "all expected peers have active routes");
            require(active.identities().active() == PEERS, "all active peers have fixture identities");
            require(active.routes().admitted() == (wave + 1L) * PEERS,
                "all expected routes admitted in wave " + wave);
          } finally {
            continueAfterSnapshot.countDown();
          }

          for (var peer : peers) {
            peer.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
          }
          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
          while (pilot.snapshot().routes().active() != 0 && System.nanoTime() - deadline < 0) {
            Thread.sleep(5);
          }
          var quiet = pilot.snapshot();
          require(quiet.routes().active() == 0, "route capacity not returned after wave");
          require(quiet.routes().retired() == (wave + 1L) * PEERS, "incorrect retirement count");
          require(quiet.identities().dormant() == (wave + 1) * PEERS,
              "dormant identity accounting disagreed");
        }
      } finally {
        pilot.stop().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
      }
      var terminal = pilot.snapshot();
      require(terminal.state() == LocalStagingPilot.State.STOPPED, "pilot did not stop");
      require(terminal.routes().peak() == PEERS && terminal.routes().failed() == 0
          && terminal.routes().rejectedCapacity() == 0 && terminal.drainDeadlineRetirements() == 0,
          "ordinary reconnect waves produced inconsistent terminal counters");
      require(verifiedReplies.get() == PEERS * WAVES * REQUESTS_PER_PEER,
          "not every request received its exact response");
      require(errors.get() == 0, "unexpected pilot errors");
    }
  }

  private static Socket connect(InetSocketAddress address) throws Exception {
    var socket = new Socket();
    try {
      socket.setSoTimeout(TIMEOUT_SECONDS * 1000);
      socket.connect(address, TIMEOUT_SECONDS * 1000);
      return socket;
    } catch (Exception failure) {
      socket.close();
      throw failure;
    }
  }

  private static void exchange(Socket socket, int wave, int peer, int sequence) throws Exception {
    byte[] request = {(byte) wave, (byte) peer, (byte) sequence, 23, 45, 70};
    socket.getOutputStream().write(request);
    require(Arrays.equals(request, socket.getInputStream().readNBytes(request.length)),
        "reply must match its own peer, wave and request sequence");
  }

  private static void await(CountDownLatch latch) throws Exception {
    require(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "workload barrier expired");
  }

  private static void require(boolean valid, String explanation) {
    if (!valid) {
      throw new AssertionError(explanation);
    }
  }
}
