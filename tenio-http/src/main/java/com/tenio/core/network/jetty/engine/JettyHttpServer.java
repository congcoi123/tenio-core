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

package com.tenio.core.network.jetty.engine;

import jakarta.servlet.http.HttpServlet;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.util.Map;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.util.thread.QueuedThreadPool;

/**
 * Owns the HTTP listener and servlet mapping, without depending on game runtime services.
 *
 * @since 2.0.0
 */
public final class JettyHttpServer {

  /**
   * Minimum configured maximum size of the Jetty thread pool.
   */
  private static final int MINIMUM_MAX_THREADS = 16;

  /**
   * Minimum size of the Jetty thread pool.
   */
  private static final int MINIMUM_THREADS = 8;

  private final Server server;
  private final ServerConnector connector;

  /**
   * Prepares a Jetty server without binding it.
   *
   * @param name worker name
   * @param threadPoolSize configured thread count
   * @param port configured listener port
   * @param servletMap servlet mappings relative to the root context
   * @param bindAddress address selected by the named server plan
   */
  public JettyHttpServer(String name, int threadPoolSize, int port,
                         Map<String, HttpServlet> servletMap, String bindAddress) {
    // Create a Jetty server
    // A fixed small selector budget does not depend on the machine's processor count.
    var threadPool = new QueuedThreadPool(Math.max(threadPoolSize, MINIMUM_MAX_THREADS), MINIMUM_THREADS);
    threadPool.setName(name);
    threadPool.setDaemon(true);
    server = new Server(threadPool);
    connector = new ServerConnector(server, 1, 1);
    connector.setHost(bindAddress);
    connector.setReuseAddress(false);
    connector.setReusePort(false);
    connector.setInheritChannel(false);
    connector.setPort(port);
    server.addConnector(connector);

    ContextHandlerCollection contextHandlerCollection = new ContextHandlerCollection();
    server.setHandler(contextHandlerCollection);

    ServletContextHandler apiHandler = new ServletContextHandler(ServletContextHandler.SESSIONS);
    apiHandler.setContextPath("/");
    contextHandlerCollection.addHandler(apiHandler);

    // Configuration
    servletMap.forEach((uri, servlet) -> apiHandler.addServlet(new ServletHolder(servlet), "/" + uri));
  }

  /**
   * Starts the prepared server.
   *
   * @throws Exception on startup failure
   */
  public void start() throws Exception {
    server.start();
  }

  /**
   * Waits for the server to terminate.
   *
   * @throws InterruptedException if the wait is interrupted
   */
  public void join() throws InterruptedException {
    server.join();
  }

  /**
   * Checks that the listener owns exactly the configured endpoint.
   *
   * @param port expected port
   * @return whether the started server owns that endpoint
   * @throws java.io.IOException if the local address cannot be inspected
   */
  public boolean isStartedAt(int port) throws IOException {
    return connector.getTransport() instanceof ServerSocketChannel channel
        && new InetSocketAddress(connector.getHost(), port).equals(channel.getLocalAddress())
        && connector.getLocalPort() == port && server.isStarted();
  }

  /**
   * Stops the server.
   *
   * @throws Exception if stopping fails
   */
  public void stop() throws Exception {
    server.stop();
  }

  /** Closes the private connector, including after failed startup. */
  public void closeConnector() {
    connector.close();
  }
}
