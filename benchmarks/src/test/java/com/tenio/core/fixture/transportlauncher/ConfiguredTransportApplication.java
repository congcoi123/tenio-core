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

package com.tenio.core.fixture.transportlauncher;

import com.tenio.core.ApplicationLauncher;
import com.tenio.core.bootstrap.Bootstrapper;
import com.tenio.core.bootstrap.annotation.Bootstrap;
import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.server.Server;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Disposable application entry point used only by the actual launcher integration test. */
@Bootstrap
public final class ConfiguredTransportApplication {

  /**
   * Retry pause milliseconds for this fixture.
   */
  private static final int RETRY_PAUSE_MILLISECONDS = 25;
  private ConfiguredTransportApplication() { }

  /**
   * Runs the real Core bootstrap and waits for the owning test to request graceful shutdown.
   *
   * @param args ordinary Core configuration arguments
   * @throws Exception if startup or shutdown fails
   */
  public static void main(String[] args) throws Exception {
    var server = ApplicationLauncher.startEmbedded(
        ConfiguredTransportApplication.class, args, new Bootstrapper());
    try (var control = new BufferedReader(
        new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
      var configuration = server.getConfiguration();
      String ready;
      if (configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan()) {
        var streams = core.configuredStreams();
        if (streams.size() == 1) {
          var plan = streams.values().iterator().next();
          ready = "named-stream:" + plan.provider().id() + ":" + plan.maxConnections();
        } else {
          ready = streams.isEmpty() ? "named:no-stream"
              : "named-streams:" + String.join(",", streams.keySet());
        }
      } else {
        throw new IllegalStateException("Expected named configuration");
      }
      // Report HTTP presence from the actual loaded configuration, not an unused port.
      boolean httpConfigured = configuration.get(CoreConfigurationType.NETWORK_HTTP) != null;
      System.out.println("CONFIGURED_TRANSPORT_HTTP=" + (httpConfigured ? "enabled" : "disabled"));
      System.out.println("CONFIGURED_TRANSPORT_CAPACITY_INPUTS="
          + configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS) + ":"
          + configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS));
      System.out.println("CONFIGURED_TRANSPORT_READY selection=" + ready);
      while (true) {
        String line = control.readLine();
        if ("STOP".equals(line)) {
          break;
        }
        if ("RELEASE_ADMISSION".equals(line)) {
          ConfiguredTransportEcho.releaseAdmission();
        } else if ("RELEASE_GAMEPLAY".equals(line)) {
          ConfiguredTransportEcho.releaseGameplay();
        } else if ("DRAIN".equals(line)) {
          awaitConnections(server, 0, "CONFIGURED_TRANSPORT_CONNECTIONS_DRAINED");
        } else if ("AWAIT_TWO_CONNECTIONS".equals(line)) {
          awaitConnections(server, 2, "CONFIGURED_TRANSPORT_TWO_CONNECTIONS");
        } else {
          throw new IllegalStateException("Unknown fixture control command");
        }
      }
    } finally {
      server.shutdown();
    }
    System.out.println("CONFIGURED_TRANSPORT_STOPPED");
  }

  private static void awaitConnections(Server server, int count, String marker)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (server.getConnectionManager().getConnectionCount() != count
        && System.nanoTime() - deadline < 0) {
      Thread.sleep(RETRY_PAUSE_MILLISECONDS);
    }
    if (server.getConnectionManager().getConnectionCount() != count) {
      throw new IllegalStateException("Fixture Core connections failed to reach " + count);
    }
    System.out.println(marker);
  }
}
