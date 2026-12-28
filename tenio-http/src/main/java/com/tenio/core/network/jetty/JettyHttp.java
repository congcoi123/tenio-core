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

import com.tenio.common.logger.SystemLogger;
import com.tenio.core.http.HttpService;
import com.tenio.core.network.jetty.engine.JettyHttpServer;
import jakarta.servlet.http.HttpServlet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * This class provides methods for creating HTTP service.
 */
public final class JettyHttp extends SystemLogger implements HttpService {

  /**
   * Highest valid HTTP listener port.
   */
  private static final int MAX_PORT = 65_535;

  private String bindAddress = "127.0.0.1";
  private JettyHttpServer server;
  private int threadPoolSize;
  private int port;
  private Map<String, HttpServlet> servletMap;
  private volatile boolean initialized;
  private final AtomicBoolean stopping;

  private JettyHttp() {
    initialized = false;
    stopping = new AtomicBoolean(false);
  }

  /**
   * Initialization.
   *
   * @return an instance of {@link JettyHttp}
   */
  public static JettyHttp newInstance() {
    return new JettyHttp();
  }

  private void setup() {
    server = new JettyHttpServer(getName(), threadPoolSize, port, servletMap, bindAddress);
  }

  @Override
  public void initialize() {
    if (port < 1 || port > MAX_PORT || servletMap == null) {
      throw new IllegalArgumentException(
          "HTTP requires a fixed port and servlets");
    }
    setup();
    initialized = true;
  }

  @Override
  public void start() {
    // Jetty starts synchronously at activation so bind failures reach the launcher.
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
    } catch (Exception exception) {
      if (isErrorEnabled()) {
        error(exception);
      }
    } finally {
      server.closeConnector();
    }
  }

  @Override
  public void activate() {
    if (!initialized) {
      return;
    }

    try {
      if (stopping.get()) {
        throw new IllegalStateException("HTTP is stopping");
      }
      server.start();
      if (stopping.get() || !server.isStartedAt(port)) {
        throw new IllegalStateException("HTTP bound an unexpected endpoint");
      }
      if (isInfoEnabled()) {
        info("HTTP", "Started HTTP at " + bindAddress + ":" + port);
      }
    } catch (Exception failure) {
      try {
        server.stop();
      } catch (Exception cleanup) {
        failure.addSuppressed(cleanup);
      } finally {
        server.closeConnector();
      }
      throw new IllegalStateException("Could not start configured HTTP", failure);
    }
  }

  /**
   * Selects the server bind address before initialization.
   *
   * @param address nonblank server address
   * @throws IllegalStateException when the connector has already been prepared
   * @throws IllegalArgumentException when the address is absent
   * @since 2.0.0
   */
  @Override
  public void setBindAddress(String address) {
    if (initialized) {
      throw new IllegalStateException("Select the HTTP address before initialization");
    }
    if (address == null || address.isBlank()) {
      throw new IllegalArgumentException("HTTP bind address required");
    }
    bindAddress = address;
  }

  /**
   * Does not expose a separate activation query.
   *
   * @return never returns normally
   * @throws UnsupportedOperationException because lifecycle is coordinated by the runtime
   */
  public boolean isActivated() {
    throw new UnsupportedOperationException();
  }

  /**
   * Returns the provider worker name.
   *
   * @return Jetty HTTP worker name
   */
  public String getName() {
    return "jetty-http-worker";
  }

  /**
   * Rejects attempts to rename the provider worker.
   *
   * @param name requested worker name
   * @throws UnsupportedOperationException because the name is fixed
   */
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
  @Override
  public void setThreadPoolSize(int threadPoolSize) {
    this.threadPoolSize = threadPoolSize;
  }

  /**
   * Sets the port number.
   *
   * @param port the port number
   */
  @Override
  public void setPort(int port) {
    this.port = port;
  }

  /**
   * Sets the servlet configuration.
   *
   * @param servletMap a {@link Map} of the servlet configuration map
   */
  @Override
  public void setServletMap(Map<String, HttpServlet> servletMap) {
    this.servletMap = servletMap;
  }
}
