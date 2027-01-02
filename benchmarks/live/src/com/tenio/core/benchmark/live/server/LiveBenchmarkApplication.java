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

package com.tenio.core.benchmark.live.server;

import com.sun.management.OperatingSystemMXBean;
import com.tenio.core.ApplicationLauncher;
import com.tenio.core.bootstrap.Bootstrapper;
import com.tenio.core.bootstrap.annotation.Bootstrap;
import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.server.Server;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Disposable loopback server with explicit lifecycle and bounded resource samples. */
@Bootstrap
public final class LiveBenchmarkApplication {

  /** Maximum time allowed for released connections and players to disappear. */
  private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(15);

  /** Interval between checks of resource owners after clients close. */
  private static final Duration DRAIN_POLL = Duration.ofMillis(25);

  /** Prevents construction of the standalone entry point. */
  private LiveBenchmarkApplication() {
  }

  /**
   * Starts real Core and accepts only benchmark control commands on standard input.
   *
   * @param args ordinary Core configuration arguments
   * @throws Exception if startup, drain or shutdown fails
   */
  public static void main(String[] args) throws Exception {
    var server = ApplicationLauncher.startEmbedded(
        LiveBenchmarkApplication.class, args, new Bootstrapper());
    try (var control = new BufferedReader(
        new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
      System.out.println("LIVE_READY");
      long sequence = 1;
      sample(server, sequence);
      String command;
      while ((command = control.readLine()) != null) {
        switch (command) {
          case "SAMPLE" -> sample(server, ++sequence);
          case "DRAIN" -> {
            drain(server);
            sample(server, ++sequence);
            System.out.println("LIVE_DRAINED");
          }
          case "STOP" -> {
            return;
          }
          default -> throw new IllegalArgumentException("Invalid control command");
        }
      }
    } finally {
      server.shutdown();
      System.out.println("LIVE_STOPPED");
    }
  }

  /**
   * Verifies that all framework-owned connections and Players are retired.
   *
   * @param server started disposable server
   * @throws InterruptedException if interrupted
   */
  private static void drain(Server server) throws InterruptedException {
    long deadline = System.nanoTime() + DRAIN_TIMEOUT.toNanos();
    while (server.getConnectionManager().getConnectionCount() != 0
      || server.getPlayerManager().getPlayerCount() != 0
      || server.getRoomManager().getRoomCount() != 0
      || server.getClientCommandManager().outstandingCommands() != 0
      || server.getConnectionManager().outboundBudgetUsedBytes() != 0) {
      if (System.nanoTime() - deadline >= 0) {
        throw new IllegalStateException("Live connection or Player did not retire");
      }
      Thread.sleep(DRAIN_POLL);
    }
  }

  /**
   * Emits one JSON resource snapshot from actual JVM and framework counters.
   *
   * @param server started disposable server
   * @param sequence strictly increasing snapshot sequence
   */
  private static void sample(Server server, long sequence) {
    var memory = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
    var threads = ManagementFactory.getThreadMXBean();
    var os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    long direct = 0;
    long directCount = 0;
    for (var pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
      if ("direct".equals(pool.getName())) {
        direct = pool.getMemoryUsed();
        directCount = pool.getCount();
      }
    }
    long gcCount = 0;
    long gcMillis = 0;
    for (var gc : ManagementFactory.getGarbageCollectorMXBeans()) {
      gcCount += Math.max(0, gc.getCollectionCount());
      gcMillis += Math.max(0, gc.getCollectionTime());
    }
    var configuration = (CoreConfiguration) server.getConfiguration();
    int listenerCapacity = configuration.configuredStreams().isEmpty()
        ? Integer.parseInt(configuration.configuredMessages().get("game").config().options().get("max-connections"))
        : configuration.configuredStreams().get("game").maxConnections();
    System.out.printf(
        "LIVE_SAMPLE {\"sequence\":%d,\"effectiveProcessors\":%d,\"effectiveHeapBytes\":%d,\"timeMillis\":%d,\"connections\":%d,\"players\":%d,"
        + "\"rooms\":%d,\"handled\":%d,\"loginCount\":%d,\"heapUsed\":%d,"
        + "\"commandRejected\":%d,\"commandOutstanding\":%d,"
        + "\"commandCapacity\":%d,\"commandLaneCapacity\":%d,\"pendingCommandByteCapacity\":%d,"
        + "\"admissionCapacity\":%d,\"adminCapacity\":%d,\"maxPlayers\":%d,\"maxRooms\":%d,"
        + "\"listenerCapacity\":%d,"
        + "\"outboundBudgetUsedBytes\":%d,\"outboundBudgetCapacityBytes\":%d,"
        + "\"heapCommitted\":%d,\"heapMax\":%d,\"directBytes\":%d,\"directCount\":%d,"
        + "\"platformThreads\":%d,\"gcCount\":%d,\"gcMillis\":%d,"
        + "\"processCpuNanos\":%d,\"freePhysicalBytes\":%d,\"totalPhysicalBytes\":%d}%n",
        sequence, Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory(),
        System.currentTimeMillis(), server.getConnectionManager().getConnectionCount(),
        server.getPlayerManager().getPlayerCount(), server.getRoomManager().getRoomCount(),
        LiveEcho.handled(), LiveEcho.logins(), memory.getUsed(),
        server.getClientCommandManager().rejectedCommands(),
        server.getClientCommandManager().outstandingCommands(),
        configuration.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMANDS),
        configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_COMMAND_LANES),
        configuration.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMAND_BYTES),
        configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS),
        configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMIN_COMMANDS),
        configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS),
        configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_ROOMS),
        listenerCapacity,
        server.getConnectionManager().outboundBudgetUsedBytes(),
        server.getConnectionManager().outboundBudgetCapacityBytes(), memory.getCommitted(),
        memory.getMax(), direct, directCount, threads.getThreadCount(), gcCount, gcMillis,
        os.getProcessCpuTime(), os.getFreeMemorySize(), os.getTotalMemorySize());
  }
}

