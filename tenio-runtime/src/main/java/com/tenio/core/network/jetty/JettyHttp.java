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

package com.tenio.core.network.jetty;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.jetty.engine.JettyHttpServer;
import com.tenio.core.service.Service;
import jakarta.servlet.http.HttpServlet;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * This class provides methods for creating HTTP service.
 */
public final class JettyHttp extends AbstractManager implements Service, Runnable {

  private static final String LOCAL_HOST = "127.0.0.1";
  private JettyHttpServer server;
  private boolean localReplacement;
  private ExecutorService executorService;
  private int threadPoolSize;
  private int port;
  private Map<String, HttpServlet> servletMap;
  private volatile boolean initialized;
  private final AtomicBoolean stopping;

  private JettyHttp(EventManager eventManager) {
    super(eventManager);
    initialized = false;
    stopping = new AtomicBoolean(false);
  }

  /**
   * Initialization.
   *
   * @param eventManager an instance of {@link EventManager}
   * @return an instance of {@link JettyHttp}
   */
  public static JettyHttp newInstance(EventManager eventManager) {
    return new JettyHttp(eventManager);
  }

  private void setup() {
    server = new JettyHttpServer(getName(), threadPoolSize, port, servletMap, localReplacement);
  }

  @Override
  public void run() {
    try {
      server.start();
      server.join();
    } catch (Throwable cause) {
      if (isErrorEnabled()) {
        error(cause);
      }
    }
  }


  @Override
  public void initialize() {
    if (localReplacement && (port < 1 || port > 65_535 || servletMap == null)) {
      throw new IllegalArgumentException(
          "Private replacement HTTP requires a fixed port and servlets");
    }
    setup();
    initialized = true;
  }

  @Override
  public void start() {
    if (!initialized) {
      return;
    }

    if (localReplacement) {
      // Synchronous activation below owns the actual startup result.
      return;
    }
    var threadFactory =
        new ThreadFactoryBuilder().setDaemon(true).setNameFormat("jetty-http-management-%d").build();
    executorService = Executors.newSingleThreadExecutor(threadFactory);
    if (isInfoEnabled()) {
      info("START ENGINE", buildgen(getName(), " (", 1, ")"));
      info("Http Info",
          buildgen("Started at port: ", port, ", Endpoints: ", servletMap.keySet().toString()));
    }


  }

  @Override
  public void shutdown() {
    if (!initialized) {
      return;
    }

    if (!stopping.compareAndSet(false, true)) {
      return;
    }

    try {
      server.stop();
      if (executorService != null) {
        executorService.shutdown();
        if (!executorService.awaitTermination(10, TimeUnit.SECONDS)) {
          executorService.shutdownNow();
          if (!executorService.awaitTermination(10, TimeUnit.SECONDS) && isErrorEnabled()) {
            error("Jetty HTTP management executor did not terminate cleanly");
          }
        }
      }
      if (isInfoEnabled()) {
        info("STOPPED ENGINE", buildgen(getName(), " (", 1, ")"));
      }
    } catch (InterruptedException exception) {
      if (executorService != null) {
        executorService.shutdownNow();
      }
      Thread.currentThread().interrupt();
      if (isErrorEnabled()) {
        error(exception);
      }
    } catch (Exception exception) {
      if (isErrorEnabled()) {
        error(exception);
      }
    } finally {
      if (localReplacement) {
        server.closeConnector();
      }
    }
  }

  @Override
  public void activate() {
    if (!initialized) {
      return;
    }

    if (localReplacement) {
      activateLocalReplacement();
    } else {
      executorService.execute(this);
    }
  }

  private void activateLocalReplacement() {
    try {
      if (stopping.get()) {
        throw new IllegalStateException("Private HTTP is stopping");
      }
      server.start();
      if (stopping.get() || !server.isLocalStarted(port)) {
        throw new IllegalStateException("Private HTTP bound an unexpected endpoint");
      }
      if (isInfoEnabled()) {
        info("HTTP", "Started private HTTP at " + LOCAL_HOST + ":" + port);
      }
    } catch (Exception failure) {
      try {
        server.stop();
      } catch (Exception cleanup) {
        failure.addSuppressed(cleanup);
      } finally {
        server.closeConnector();
      }
      throw new IllegalStateException("Could not start private replacement HTTP", failure);
    }
  }

  /**
   * Selects loopback-only, synchronous HTTP startup for the explicit replacement mode.
   * Legacy callers retain the existing asynchronous management service.
   */
  public void requireLocalReplacement() {
    if (initialized) {
      throw new IllegalStateException("Select private HTTP before initialization");
    }
    localReplacement = true;
  }

  @Override
  public boolean isActivated() {
    throw new UnsupportedOperationException();
  }

  @Override
  public String getName() {
    return "jetty-http-worker";
  }

  @Override
  public void setName(String name) {
    throw new UnsupportedOperationException();
  }

  @Override
  public int getMaximumStartingTimeInMilliseconds() {
    return 0;
  }

  /**
   * Sets the thread pool size.
   *
   * @param threadPoolSize thread pool size value
   */
  public void setThreadPoolSize(int threadPoolSize) {
    this.threadPoolSize = threadPoolSize;
  }

  /**
   * Sets the port number.
   *
   * @param port the port number
   */
  public void setPort(int port) {
    this.port = port;
  }

  /**
   * Sets the servlet configuration.
   *
   * @param servletMap a {@link Map} of the servlet configuration map
   */
  public void setServletMap(Map<String, HttpServlet> servletMap) {
    this.servletMap = servletMap;
  }
}
