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

package com.tenio.core.benchmark.live.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.outbound.packet.Packet;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/** Fixed-offered-rate synthetic clients for actual Stream and Message providers. */
public final class LiveLoadDriver {

  /** Only the disposable loopback fixture may be accessed. */
  private static final String HOST = "127.0.0.1";

  /** Wire proof field shared with the fixture. */
  private static final String PROOF = "proof";

  /** Maximum proof prefix length retained in a mismatch diagnostic. */
  private static final int MAX_PROOF_DIAGNOSTIC_CHARS = 64;

  /** Per-client in-flight limit, including work awaiting its reply. */
  private static final int PENDING_LIMIT = 64;

  /** Maximum serialized reply size including headers. */
  private static final int FRAME_LIMIT = 8192;

  /** Number of one-millisecond histogram buckets, including overflow. */
  private static final int HISTOGRAM_BUCKETS = 10001;

  /** Gives all clients time to reach their first scheduled deadline. */
  private static final Duration START_DELAY = Duration.ofMillis(500);

  /** Additional setup lead time for the large population of virtual sender tasks. */
  private static final Duration LARGE_START_DELAY = Duration.ofSeconds(5);

  /** Bound for connection setup and local provider send completion. */
  private static final Duration IO_TIMEOUT = Duration.ofSeconds(5);

  /** Maximum drain time after the last scheduled frame. */
  private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(10);

  /** Known scheduling pause used only by calibration. */
  private static final Duration CALIBRATION_PAUSE = Duration.ofMillis(200);

  /** Minimum visible lag to validate the intentionally paused run. */
  private static final Duration CALIBRATION_MIN_OBSERVED = Duration.ofMillis(100);

  /** Polling granularity while waiting for exact acknowledgement counts. */
  private static final Duration DRAIN_POLL = Duration.ofMillis(10);

  /** Number of positional arguments required by the driver. */
  private static final int ARGUMENT_COUNT = 8;

  /** Minimum calibration frequency to reveal missed ticks. */
  private static final int CALIBRATION_MIN_RATE = 10;

  /** Minimum calibration duration. */
  private static final int CALIBRATION_MIN_SECONDS = 2;

  /** Median quantile. */
  private static final double MEDIAN = 0.50;

  /** 95th percentile quantile. */
  private static final double P95 = 0.95;

  /** 99th percentile quantile. */
  private static final double P99 = 0.99;

  /** Largest explicitly selected benchmark population. */
  private static final int MAX_CLIENTS = 10_000;

  /** Population beyond which extra scheduler setup lead is required. */
  private static final int STANDARD_MAX_CLIENTS = 1000;

  /** Upper rate per peer to limit accidental local load. */
  private static final int MAX_RATE = 50;

  /** Largest duration supported by an explicitly chosen phase. */
  private static final int MAX_SECONDS = 7200;

  /** Largest synthetic proof length, excluding framing overhead. */
  private static final int MAX_PROOF_LENGTH = 4096;

  /** Smallest length permitting a complete unique proof. */
  private static final int MIN_PROOF_LENGTH = 48;

  /** Limit on source-port selection attempts to avoid loopback self-connect. */
  private static final int SOURCE_ATTEMPTS = 8;

  /** Nanoseconds used by the one-millisecond histogram. */
  private static final long NANOS_PER_MILLI = TimeUnit.MILLISECONDS.toNanos(1);

  /** Conversion between monotonic nanoseconds and seconds. */
  private static final long NANOS_PER_SECOND = TimeUnit.SECONDS.toNanos(1);

  /** Fixed interval for due-time latency cohorts in longer runs. */
  private static final int LATENCY_WINDOW_SECONDS = 60;

  /** Prevents construction of the standalone driver. */
  private LiveLoadDriver() {
  }

  /**
   * Executes warmup and a finite fixed-rate phase with authenticated loopback clients.
   *
   * @param args transport, port, clients, rate, warmup seconds, measured seconds,
   *             proof length, calibration
   * @throws Exception on invalid input, lost replies, incorrect ordering or cleanup failure
   */
  public static void main(String[] args) throws Exception {
    if (args.length != ARGUMENT_COUNT) {
      throw new IllegalArgumentException("Expected eight driver arguments");
    }
    var arguments = List.of(args).iterator();
    String transport = arguments.next();
    boolean stream = "stream".equals(transport);
    if (!stream && !"message".equals(transport)) {
      throw new IllegalArgumentException("Unknown transport");
    }
    int port = Integer.parseInt(arguments.next());
    int count = bounded(arguments.next(), 1, MAX_CLIENTS);
    int rate = bounded(arguments.next(), 1, MAX_RATE);
    int warmup = bounded(arguments.next(), 0, MAX_SECONDS);
    int measured = bounded(arguments.next(), 1, MAX_SECONDS);
    int proofLength = bounded(arguments.next(), MIN_PROOF_LENGTH, MAX_PROOF_LENGTH);
    String calibrationOption = arguments.next();
    if (!"true".equals(calibrationOption) && !"false".equals(calibrationOption)) {
      throw new IllegalArgumentException("Invalid calibration switch");
    }
    boolean calibration = Boolean.parseBoolean(calibrationOption);
    if (calibration && (count != 1 || rate < CALIBRATION_MIN_RATE
        || measured < CALIBRATION_MIN_SECONDS)) {
      throw new IllegalArgumentException("Calibration uses one client at >=10 Hz for >=2 seconds");
    }
    var peers = new ArrayList<Peer>();
    try (var http = HttpClient.newBuilder().connectTimeout(IO_TIMEOUT).build()) {
      try {
        for (int index = 0; index < count; index++) {
          var peer = new Peer(index, stream);
          peers.add(peer);
          peer.open(port, http);
        }
        System.out.println("LIVE_CLIENTS_READY " + count);
        var warm = phase(peers, rate, warmup, proofLength, false, "warmup");
        var result = phase(peers, rate, measured, proofLength, calibration, "measurement");
        var output = Map.of("transport", transport, "format", stream ? "zero" : "msgpack",
            "clients", count, "rate", rate, "proofChars", proofLength,
            "calibration", calibration, "warmup", warm.report(),
            "measurement", result.report());
        System.out.println("LIVE_RESULT " + new ObjectMapper().writeValueAsString(output));
        if (!warm.valid(false) || !result.valid(calibration)) {
          throw new IllegalStateException("Scheduled work was not fully reconciled");
        }
      } finally {
        for (var peer : peers) {
          peer.close();
        }
      }
    }
  }

  /**
   * Parses a value and rejects unsupported limits.
   *
   * @param text command-line value
   * @param min inclusive lower bound
   * @param max inclusive upper bound
   * @return validated value
   */
  private static int bounded(String text, int min, int max) {
    int value = Integer.parseInt(text);
    if (value < min || value > max) {
      throw new IllegalArgumentException("Value outside supported bounds");
    }
    return value;
  }

  /**
   * Schedules work from independent due times, not reply arrival times.
   *
   * @param peers authenticated clients
   * @param rate requested rate per client
   * @param seconds finite phase duration
   * @param proofLength synthetic proof size
   * @param calibration intentional scheduling pause
   * @param label unique phase name
   * @return recorded phase outcome
   * @throws Exception when a peer fails
   */
  private static Phase phase(List<Peer> peers, int rate, int seconds, int proofLength,
      boolean calibration, String label) throws Exception {
    long steps = (long) rate * seconds;
    long period = TimeUnit.SECONDS.toNanos(1) / rate;
    var phase = new Phase(steps * peers.size(), seconds);
    if (steps == 0) {
      return phase;
    }
    Duration startDelay = peers.size() > STANDARD_MAX_CLIENTS ? LARGE_START_DELAY : START_DELAY;
    long start = System.nanoTime() + startDelay.toNanos();
    phase.startNanos = start;
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var tasks = new ArrayList<CompletableFuture<Void>>();
      for (var peer : peers) {
        tasks.add(CompletableFuture.runAsync(() -> {
          try {
            for (long step = 0; step < steps; step++) {
              long due = start + dueOffsetNanos(step, rate, peers.size(), peer.index);
              waitUntil(due);
              if (calibration && step == 1) {
                Thread.sleep(CALIBRATION_PAUSE);
              }
              peer.check();
              long now = System.nanoTime();
              long lag = Math.max(0, now - due);
              phase.lag.record(lag);
              // Do not create a burst to compensate for unsent overdue ticks.
              if (lag >= period || peer.pending.remainingCapacity() == 0) {
                phase.recordUnsent(due);
                continue;
              }
              String prefix = "load-data-" + label + "-" + peer.index + "-" + step + "-";
              String proof = prefix
                  + "x".repeat(Math.max(0, proofLength - prefix.length()));
              peer.send(proof, due, phase);
            }
          } catch (Exception failure) {
            throw new IllegalStateException("Fixed-rate sender failed", failure);
          }
        }, pool));
      }
      CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).get(
          seconds + startDelay.toSeconds() + DRAIN_TIMEOUT.toSeconds() + IO_TIMEOUT.toSeconds(),
          TimeUnit.SECONDS);
    }
    waitUntil(start + TimeUnit.SECONDS.toNanos(seconds));
    long offerEnd = System.nanoTime();
    phase.offerNanos = Math.max(1, offerEnd - start);
    phase.ackAtOfferEnd = phase.acked.sum();
    long deadline = offerEnd + DRAIN_TIMEOUT.toNanos();
    while (phase.acked.sum() != phase.sent.sum() && System.nanoTime() - deadline < 0) {
      for (var peer : peers) {
        peer.check();
      }
      Thread.sleep(DRAIN_POLL);
    }
    for (var peer : peers) {
      peer.check();
    }
    phase.drainNanos = Math.max(0, System.nanoTime() - offerEnd);
    return phase;
  }

  /**
   * Returns the exact rational due offset, keeping each tick in its intended second.
   *
   * @param step zero-based tick for this peer
   * @param rate ticks per second
   * @param peerCount number of peers
   * @param index peer index
   * @return elapsed nanoseconds from phase start
   */
  static long dueOffsetNanos(long step, int rate, int peerCount, int index) {
    long subsecond = (step % rate) * peerCount + index;
    return TimeUnit.SECONDS.toNanos(step / rate)
        + subsecond * TimeUnit.SECONDS.toNanos(1) / ((long) rate * peerCount);
  }

  /**
   * Sleeps only until a monotonic scheduled instant.
   *
   * @param due intended timestamp
   * @throws InterruptedException if cancelled
   */
  private static void waitUntil(long due) throws InterruptedException {
    long remaining;
    while ((remaining = due - System.nanoTime()) > 0) {
      Thread.sleep(Duration.ofNanos(remaining));
    }
  }

  /** Bounded histogram with millisecond upper-bound quantiles and exact maximum. */
  private static final class Histogram {

    /** Atomic counters, one for each fixed bucket. */
    private final AtomicLongArray bins;

    /** Largest observed sample in nanoseconds. */
    private final AtomicLong max;

    /** Creates a bounded histogram. */
    private Histogram() {
      bins = new AtomicLongArray(HISTOGRAM_BUCKETS);
      max = new AtomicLong();
    }

    /**
     * Records one observation.
     *
     * @param nanos measured duration
     */
    private void record(long nanos) {
      long bucket = (nanos + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI;
      bins.incrementAndGet((int) Math.min(HISTOGRAM_BUCKETS - 1, bucket));
      max.accumulateAndGet(nanos, Math::max);
    }

    /**
     * Summarizes the bounded histogram after the phase drains.
     *
     * @return quantiles and sample population; ceiling bucket is explicit
     */
    private Map<String, Object> report() {
      long samples = 0;
      for (int index = 0; index < bins.length(); index++) {
        samples += bins.get(index);
      }
      return Map.of("samples", samples, "p50Ms", percentile(samples, MEDIAN),
        "p95Ms", percentile(samples, P95), "p99Ms", percentile(samples, P99),
        "maxMs", max.get() / (double) NANOS_PER_MILLI,
        "overflow", bins.get(HISTOGRAM_BUCKETS - 1));
    }

    /**
     * Finds a fixed upper-bound percentile.
     *
     * @param samples population
     * @param quantile requested fraction
     * @return upper-bound millisecond bucket, or -1 if no samples
     */
    private int percentile(long samples, double quantile) {
      if (samples == 0) {
        return -1;
      }
      long target = (long) Math.ceil(samples * quantile);
      long count = 0;
      for (int index = 0; index < bins.length(); index++) {
        count += bins.get(index);
        if (count >= target) {
          return index;
        }
      }
      throw new IllegalStateException("Histogram count changed during reporting");
    }
  }

  /** Per-phase scheduled, transmitted and observed outcome accounting. */
  private static final class Phase {

    /** Total due actions. */
    private final long offered;

    /** Nominal measurement interval. */
    private final int seconds;

    /** Transmitted actions. */
    private final LongAdder sent;

    /** Matched acknowledgements. */
    private final LongAdder acked;

    /** Unsent due actions. */
    private final LongAdder unsent;

    /** Due-to-ack histogram, including scheduler delay. */
    private final Histogram dueToAck;

    /** Actual send-to-ack histogram. */
    private final Histogram sendToAck;

    /** Scheduling delay for all due actions, including unsent. */
    private final Histogram lag;

    /** Bounded latency windows indexed by intended due time, only for longer phases. */
    private final MinuteWindow[] windows;

    /** Monotonic origin shared by all sender tasks. */
    private long startNanos;

    /** Actual elapsed offering window in nanoseconds. */
    private long offerNanos;

    /** Acknowledgements observed before the offering window closed. */
    private long ackAtOfferEnd;

    /** Time spent draining the last transmitted actions. */
    private long drainNanos;

    /** Encoded application packet bytes sent (excludes lower-layer overhead). */
    private final LongAdder encodedBytes;

    /**
     * Creates one phase.
     *
     * @param offered scheduled work
     * @param seconds nominal duration
     */
    private Phase(long offered, int seconds) {
      this.offered = offered;
      this.seconds = seconds;
      sent = new LongAdder();
      acked = new LongAdder();
      unsent = new LongAdder();
      dueToAck = new Histogram();
      sendToAck = new Histogram();
      lag = new Histogram();
      encodedBytes = new LongAdder();
      windows = seconds < LATENCY_WINDOW_SECONDS ? new MinuteWindow[0]
          : new MinuteWindow[(seconds + LATENCY_WINDOW_SECONDS - 1) / LATENCY_WINDOW_SECONDS];
      for (int index = 0; index < windows.length; index++) {
        int start = index * LATENCY_WINDOW_SECONDS;
        windows[index] = new MinuteWindow(start, Math.min(LATENCY_WINDOW_SECONDS, seconds - start));
      }
    }

    /**
     * Finds the bounded cohort for the intended due timestamp.
     *
     * @param due intended timestamp
     * @return the cohort or null for a short phase
     */
    private MinuteWindow window(long due) {
      return windows.length == 0 ? null
          : windows[(int) ((due - startNanos) / TimeUnit.SECONDS.toNanos(LATENCY_WINDOW_SECONDS))];
    }

    /**
     * Records one unsent action and its due-time cohort.
     *
     * @param due intended timestamp
     */
    private void recordUnsent(long due) {
      unsent.increment();
      var window = window(due);
      if (window != null) {
        window.unsent.increment();
      }
    }

    /**
     * Records one submitted action and its due-time cohort.
     *
     * @param due intended timestamp
     */
    private void recordSent(long due) {
      sent.increment();
      var window = window(due);
      if (window != null) {
        window.sent.increment();
      }
    }

    /**
     * Records one matched reply in aggregate and in its original due-time cohort.
     *
     * @param due intended timestamp
     * @param sentAt actual send timestamp
     * @param observed timestamp of verified reply
     */
    private void recordAck(long due, long sentAt, long observed) {
      long dueLatency = Math.max(0, observed - due);
      long sendLatency = Math.max(0, observed - sentAt);
      dueToAck.record(dueLatency);
      sendToAck.record(sendLatency);
      var window = window(due);
      if (window != null) {
        window.dueToAck.record(dueLatency);
        window.sendToAck.record(sendLatency);
        window.acked.increment();
      }
      acked.increment();
    }

    /**
     * Reports cohorts only after the drain completes.
     *
     * @return immutable cohort summaries
     */
    private List<Map<String, Object>> minuteReport() {
      var result = new ArrayList<Map<String, Object>>(windows.length);
      for (var window : windows) {
        result.add(window.report());
      }
      return List.copyOf(result);
    }

    /**
     * Tests exact accounting and the calibration expectation.
     *
     * @param calibration whether a pause was intentionally injected
     * @return whether the observed outcome is valid
     */
    private boolean valid(boolean calibration) {
      return offered == sent.sum() + unsent.sum() && sent.sum() == acked.sum()
        && (!calibration ? unsent.sum() == 0 : unsent.sum() > 0
          && lag.max.get() >= CALIBRATION_MIN_OBSERVED.toNanos());
    }

    /**
     * Publishes the complete phase observations.
     *
     * @return immutable phase report with counts and separate histograms
     */
    private Map<String, Object> report() {
      return Map.ofEntries(Map.entry("offered", offered), Map.entry("sent", sent.sum()),
        Map.entry("acknowledged", acked.sum()), Map.entry("unsent", unsent.sum()),
        Map.entry("outstanding", sent.sum() - acked.sum()),
        Map.entry("nominalSeconds", seconds),
        Map.entry("offeringDurationSeconds", offerNanos / (double) NANOS_PER_SECOND),
        Map.entry("drainDurationSeconds", drainNanos / (double) NANOS_PER_SECOND),
        Map.entry("acknowledgedWithinWindow", ackAtOfferEnd),
        Map.entry("encodedSendBytes", encodedBytes.sum()),
        Map.entry("ackPerSecond", offerNanos == 0 ? 0
          : ackAtOfferEnd * (double) NANOS_PER_SECOND / offerNanos),
        Map.entry("completedPerSecondIncludingDrain", offerNanos == 0 ? 0
          : acked.sum() * (double) NANOS_PER_SECOND / (offerNanos + drainNanos)),
        Map.entry("dueToAck", dueToAck.report()), Map.entry("sendToAck", sendToAck.report()),
        Map.entry("launchLag", lag.report()), Map.entry("minuteWindows", minuteReport()));
    }
  }

  /** Fixed-size latency cohort for one minute of scheduled actions. */
  private static final class MinuteWindow {
    /** Start offset in seconds. */
    private final int startSecond;
    /** Cohort duration in seconds (last may be shorter). */
    private final int durationSeconds;
    /** Submitted actions. */
    private final LongAdder sent;
    /** Verified acknowledgements. */
    private final LongAdder acked;
    /** Scheduled actions not submitted. */
    private final LongAdder unsent;
    /** Intended due time to reply latency. */
    private final Histogram dueToAck;
    /** Actual send to reply latency. */
    private final Histogram sendToAck;

    /**
     * Creates one bounded cohort.
     *
     * @param startSecond start offset in seconds
     * @param durationSeconds duration in seconds
     */
    private MinuteWindow(int startSecond, int durationSeconds) {
      this.startSecond = startSecond;
      this.durationSeconds = durationSeconds;
      sent = new LongAdder();
      acked = new LongAdder();
      unsent = new LongAdder();
      dueToAck = new Histogram();
      sendToAck = new Histogram();
    }

    /**
     * Summarizes one cohort after all replies have drained.
     *
     * @return counts and bounded latency histograms
     */
    private Map<String, Object> report() {
      return Map.of("startSecond", startSecond, "durationSeconds", durationSeconds,
          "sent", sent.sum(), "acknowledged", acked.sum(), "unsent", unsent.sum(),
          "dueToAck", dueToAck.report(), "sendToAck", sendToAck.report());
    }
  }

  /**
   * Expected FIFO acknowledgement and timestamps.
   *
   * @param proof complete unique proof
   * @param due scheduled time
   * @param sent actual send start
   * @param phase phase, null for login
   */
  private record Pending(String proof, long due, long sent, Phase phase) {
  }

  /** One authenticated actual connection with bounded outstanding work. */
  private static final class Peer implements AutoCloseable, WebSocket.Listener {

    /** Unique index within the run. */
    private final int index;

    /** Whether the connection uses a length-prefixed Stream. */
    private final boolean stream;

    /** Expected acknowledgement FIFO, including a claimed write. */
    private final ArrayBlockingQueue<Pending> pending;

    /** Login acknowledgement. */
    private final CompletableFuture<Void> login;

    /** First observed failure, retained until the run ends. */
    private final AtomicReference<Throwable> failure;

    /** Bounded accumulator for fragmented Message replies. */
    private final ByteArrayOutputStream fragments;

    /** Stream socket when applicable. */
    private Socket tcp;

    /** Message socket when applicable. */
    private WebSocket web;

    /** True only when the owning driver intentionally closes the peer. */
    private volatile boolean closing;

    /**
     * Constructs a peer before opening the connection.
     *
     * @param index unique client number
     * @param stream selected transport kind
     */
    private Peer(int index, boolean stream) {
      this.index = index;
      this.stream = stream;
      pending = new ArrayBlockingQueue<>(PENDING_LIMIT);
      login = new CompletableFuture<>();
      failure = new AtomicReference<>();
      fragments = new ByteArrayOutputStream();
    }

    /**
     * Opens and verifies the synthetic application handshake.
     *
     * @param port fixture port
     * @param http shared Message client
     * @throws Exception if handshake fails
     */
    private void open(int port, HttpClient http) throws Exception {
      if (stream) {
        tcp = bindDistinct(port);
        tcp.connect(new InetSocketAddress(HOST, port), (int) IO_TIMEOUT.toMillis());
        tcp.setTcpNoDelay(true);
        Thread.startVirtualThread(this::readStream);
      } else {
        web = http.newWebSocketBuilder().connectTimeout(IO_TIMEOUT)
          .buildAsync(URI.create("ws://" + HOST + ":" + port + "/ws"), this)
          .get(IO_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      }
      send("load-auth-" + index, System.nanoTime(), null);
      login.get(IO_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      check();
    }

    /**
     * Chooses a distinct source port to rule out loopback self-connection.
     *
     * @param port intended destination
     * @return bound socket
     * @throws IOException if no distinct port can be selected
     */
    private static Socket bindDistinct(int port) throws IOException {
      for (int attempt = 0; attempt < SOURCE_ATTEMPTS; attempt++) {
        var socket = new Socket();
        try {
          socket.bind(new InetSocketAddress(HOST, 0));
          if (socket.getLocalPort() != port) {
            return socket;
          }
        } catch (IOException failure) {
          socket.close();
          throw failure;
        }
        socket.close();
      }
      throw new IOException("Unable to select distinct source port");
    }

    /**
     * Transmits one packet using the real Core codec.
     *
     * @param proof unique complete value
     * @param due intended timestamp
     * @param phase current phase or null for login
     * @throws Exception if the transport rejects or fails the write
     */
    private void send(String proof, long due, Phase phase) throws Exception {
      check();
      DataCollection map = stream ? DataUtility.newZeroMap().putString(PROOF, proof)
          : DataUtility.newMsgMap().putString(PROOF, proof);
      var packet = new Packet();
      packet.hasLengthPrefixed(stream);
      packet.setDataType(map.getType());
      packet.setData(map.toBinaries());
      byte[] data = new BinaryPacketEncoder().encode(packet).getData();
      long sentAt = System.nanoTime();
      if (!pending.offer(new Pending(proof, due, sentAt, phase))) {
        throw new IllegalStateException("Client pending ceiling exceeded");
      }
      if (phase != null) {
        phase.recordSent(due);
        phase.encodedBytes.add(data.length);
      }
      if (stream) {
        tcp.getOutputStream().write(data);
      } else {
        web.sendBinary(ByteBuffer.wrap(data), true)
            .get(IO_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
      }
    }

    /** Reads the actual length-prefixed reliable response until intentionally closed. */
    private void readStream() {
      try {
        var input = new DataInputStream(tcp.getInputStream());
        while (!closing) {
          var header = CodecUtility.decodeFirstHeaderByte(input.readByte());
          if (!header.hasLengthPrefixed() || header.isBigSized()) {
            throw new IOException("Unexpected Stream header");
          }
          int size = input.readUnsignedShort();
          if (size <= 0 || size > FRAME_LIMIT) {
            throw new IOException("Reply outside fixture bound");
          }
          byte[] data = input.readNBytes(size);
          if (data.length != size) {
            throw new IOException("Truncated reply");
          }
          accept(new BinaryPacketDecoder().decode(header, data));
        }
      } catch (Exception error) {
        fail(error);
      }
    }

    /**
     * Matches a response exactly to the oldest admitted proof.
     *
     * @param decoded actual response
     */
    private void accept(DataCollection decoded) {
      String actual = switch (decoded) {
        case ZeroMap zero -> stream ? zero.getString(PROOF) : null;
        case MsgPackMap msg -> !stream ? msg.getString(PROOF) : null;
        default -> null;
      };
      var expected = pending.poll();
      if (expected == null || !expected.proof().equals(actual)) {
        fail(new IOException("Unexpected, duplicate or reordered reply: expected="
            + (expected == null ? "<none>" : expected.proof().substring(0, Math.min(MAX_PROOF_DIAGNOSTIC_CHARS, expected.proof().length())))
            + ", actual=" + (actual == null ? "<null>" : actual.substring(0, Math.min(MAX_PROOF_DIAGNOSTIC_CHARS, actual.length())))));
        return;
      }
      long observed = System.nanoTime();
      if (expected.phase() == null) {
        login.complete(null);
      } else {
        var phase = expected.phase();
        phase.recordAck(expected.due(), expected.sent(), observed);
      }
    }

    /**
     * Retains a real unexpected transport failure.
     *
     * @param error first observed failure
     */
    private void fail(Throwable error) {
      if (!closing) {
        failure.compareAndSet(null, error);
        login.completeExceptionally(error);
      }
    }

    /**
     * Checks the first observed failure.
     *
     * @throws IOException if the peer has failed
     */
    private void check() throws IOException {
      if (failure.get() != null) {
        throw new IOException("Peer " + index + " failed", failure.get());
      }
    }

    @Override
    public void onOpen(WebSocket socket) {
      socket.request(1);
    }

    @Override
    public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer bytes, boolean last) {
      try {
        if (fragments.size() + bytes.remaining() > FRAME_LIMIT) {
          throw new IOException("Message frame exceeds fixture bound");
        }
        byte[] part = new byte[bytes.remaining()];
        bytes.get(part);
        fragments.writeBytes(part);
        if (last) {
          byte[] data = fragments.toByteArray();
          fragments.reset();
          if (data.length == 0
              || CodecUtility.decodeFirstHeaderByte(data[0]).hasLengthPrefixed()) {
            throw new IOException("Unexpected Message frame");
          }
          accept(new BinaryPacketDecoder().decode(data));
        }
      } catch (Exception error) {
        fail(error);
      } finally {
        socket.request(1);
      }
      return null;
    }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence bytes, boolean last) {
      fail(new IOException("Unexpected text reply"));
      socket.request(1);
      return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
      fail(new IOException("Unexpected Message close " + code));
      return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable error) {
      fail(error);
    }

    @Override
    public void close() {
      closing = true;
      if (web != null) {
        web.abort();
      }
      if (tcp != null) {
        try {
          tcp.close();
        } catch (IOException error) {
          throw new IllegalStateException("Stream close failed", error);
        }
      }
    }
  }
}

