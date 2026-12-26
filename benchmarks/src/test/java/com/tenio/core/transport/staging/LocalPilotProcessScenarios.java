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

import com.tenio.core.session.internal.PlayerIncarnation;
import com.tenio.core.session.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.TransportProvider;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.protocol.ReliablePacketStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Separate JVMs and loopback sockets for a reversible routing rehearsal. */
public final class LocalPilotProcessScenarios {
  private static final int TIMEOUT_SECONDS = 12;
  private static final byte BASELINE_REPLY = 17;
  private static final byte CANDIDATE_REPLY = 42;

  private LocalPilotProcessScenarios() { }

  /**
   * Entry point for the disposable child process. The parent chooses a fixture label and port.
   *
   * @param args fixture reply label and local port
   * @throws Exception if the staged fixture cannot bind or drain
   */
  public static void main(String[] args) throws Exception {
    byte label = Byte.parseByte(args[0]);
    if (label != BASELINE_REPLY && label != CANDIDATE_REPLY) {
      throw new IllegalArgumentException("Only local pilot fixture labels are supported");
    }
    int port = Integer.parseInt(args[1]);
    var errors = new AtomicInteger();
    var identities = new AtomicInteger();
    try (var app = Executors.newFixedThreadPool(2);
         var control = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
      var plan = new LocalStagingPilot.Plan(
          new StagedPlayerEndpoint.Settings(true, port, 4, 16, 64 * 1024),
          StreamPacketEndpoint.DrainPolicy.defaults());
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan, app, (connection, player) -> {
        player.associate("local-fixture-" + identities.incrementAndGet());
        return input -> {
          var reply = ByteBuffer.allocate(input.length);
          for (byte value : input) {
            reply.put((byte) (value ^ label));
          }
          player.write(reply.flip());
        };
      }, ignored -> errors.incrementAndGet());
      try {
        pilot.start().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        System.out.println("READY " + pilot.snapshot().address().orElseThrow().getPort());
        String command = control.readLine();
        if (command != null && !command.equals("STOP")) {
          throw new IllegalArgumentException("Unknown local fixture control line");
        }
      } finally {
        pilot.stop().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
      }
      var terminal = pilot.snapshot();
      require(terminal.state() == LocalStagingPilot.State.STOPPED
              && terminal.routes().admitted() == terminal.routes().retired()
              && terminal.identities().active() == 0 && errors.get() == 0,
          "child must retire every fixture connection");
      System.out.println("STOPPED " + terminal.routes().admitted());
    }
  }

  /**
   * Reversible route rehearsal.
   *
   * @throws Exception if the fixture operation fails
   */
  static void reversibleRouteRehearsal() throws Exception {
    try (var baseline = Child.start(BASELINE_REPLY, 0);
         var candidate = Child.start(CANDIDATE_REPLY, 0);
         var existing = connect(baseline.port);
         var trial = connect(candidate.port)) {
      require(baseline.port != candidate.port, "pilot listeners must be isolated");
      exchange(existing, BASELINE_REPLY, 1);
      exchange(trial, CANDIDATE_REPLY, 2);
      exchange(existing, BASELINE_REPLY, 3);
      // A caller can exercise the baseline and candidate independently.
      candidate.stop(1);
      require(trial.getInputStream().read() == -1, "candidate peer sees retirement");
      exchange(existing, BASELINE_REPLY, 4);
      try (var reconnected = connect(baseline.port)) {
        exchange(reconnected, BASELINE_REPLY, 5);
      }
      exchange(existing, BASELINE_REPLY, 6);
      try (var replacement = Child.start(CANDIDATE_REPLY, 0);
           var fresh = connect(replacement.port)) {
        exchange(fresh, CANDIDATE_REPLY, 7);
        replacement.stop(1);
        require(fresh.getInputStream().read() == -1, "replacement peer sees retirement");
      }
      baseline.stop(2);
      require(existing.getInputStream().read() == -1, "baseline ends only on its own stop");
    }
  }

  private static Socket connect(int port) throws Exception {
    var socket = new Socket();
    try {
      socket.setSoTimeout(TIMEOUT_SECONDS * 1000);
      socket.connect(new InetSocketAddress("127.0.0.1", port), TIMEOUT_SECONDS * 1000);
      return socket;
    } catch (Exception failure) {
      socket.close();
      throw failure;
    }
  }

  private static void exchange(Socket socket, byte label, int sequence) throws Exception {
    byte[] request = {(byte) sequence, 23, 48, 71};
    socket.getOutputStream().write(request);
    byte[] expected = request.clone();
    for (int index = 0; index < expected.length; index++) {
      expected[index] ^= label;
    }
    require(Arrays.equals(expected, socket.getInputStream().readNBytes(expected.length)),
        "reply must identify the selected fixture and match the original payload");
  }

  private static void require(boolean valid, String explanation) {
    if (!valid) {
      throw new AssertionError(explanation);
    }
  }

  /**
   * Test child used by {@code LocalPilotProcessScenarios}, with {@code start}, {@code quote}, {@code readLine}
   * operations.
   */
  private static final class Child implements AutoCloseable {
    private final Process process;
    private final BufferedWriter control;
    private final BufferedReader result;
    private final Path args;
    private int port;

    private Child(Process process, Path args) {
      this.process = process;
      this.control = new BufferedWriter(
          new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
      this.result = new BufferedReader(
          new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
      this.args = args;
    }

    private static Child start(byte label, int port) throws Exception {
      var file = Files.createTempFile("tenio-local-pilot-", ".args");
      Child child = null;
      try {
        // A separate child must use the exact reactor outputs, not a stale local Maven JAR.
        // Portable verification still works when every type shares one output directory.
        var classpathEntries = new LinkedHashSet<String>();
        for (Class<?> type : List.of(LocalPilotProcessScenarios.class,
            LocalStagingPilot.class, NioTcpStreamTransportProvider.class,
            PlayerIncarnation.class,
            PlayerIncarnationRegistry.class,
            TransportProvider.class,
            ReliablePacketStream.class)) {
          classpathEntries.add(Path.of(type.getProtectionDomain().getCodeSource()
              .getLocation().toURI()).toString());
        }
        String classpath = String.join(File.pathSeparator, classpathEntries);
        Files.writeString(file, "-cp\n" + quote(classpath) + "\n"
            + LocalPilotProcessScenarios.class.getName() + "\n" + label + "\n" + port + "\n",
            StandardCharsets.UTF_8);
        var java = Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        child = new Child(new ProcessBuilder(java.toString(), "@" + file)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start(), file);
        String ready = child.readLine();
        require(ready != null && ready.matches("READY [0-9]+"), "child is not ready");
        child.port = Integer.parseInt(ready.substring("READY ".length()));
        require(child.port > 0 && child.port <= 65535, "invalid fixture port");
        return child;
      } catch (Exception | Error failure) {
        try {
          if (child == null) {
            Files.deleteIfExists(file);
          } else {
            child.close();
          }
        } catch (Exception cleanup) {
          failure.addSuppressed(cleanup);
        }
        throw failure;
      }
    }

    private static String quote(String path) {
      return "\"" + path.replace("\\", "/").replace("\"", "\\\"") + "\"";
    }

    private String readLine() throws Exception {
      // Do not join a reader executor on a stuck pipe. Only close this owned child.
      var line = new CompletableFuture<String>();
      Thread.ofVirtual().start(() -> {
        try {
          line.complete(result.readLine());
        } catch (Exception failure) {
          line.completeExceptionally(failure);
        }
      });
      return line.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private void stop(int expectedRoutes) throws Exception {
      control.write("STOP\n");
      control.flush();
      require(("STOPPED " + expectedRoutes).equals(readLine()), "wrong drained route count");
      require(process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) && process.exitValue() == 0,
          "child failed to stop cleanly");
    }

    @Override
    public void close() throws IOException {
      if (process.isAlive()) {
        process.destroyForcibly();
        try {
          if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw new IOException("Owned staging fixture did not exit after force-close");
          }
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new IOException("Interrupted while closing the owned staging fixture", interrupted);
        }
      }
      try {
        try {
          control.close();
        } finally {
          result.close();
        }
      } finally {
        Files.deleteIfExists(args);
      }
    }
  }
}
