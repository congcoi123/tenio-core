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
import jakarta.servlet.http.HttpServlet;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.util.thread.QueuedThreadPool;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the Jetty HTTP service, its configured listener, servlet mappings and worker resources.
 * The runtime coordinates its lifecycle through {@link HttpService}; binding occurs only at activation.
 */
public final class JettyHttp extends SystemLogger implements HttpService {

    /**
     * Highest valid HTTP listener port.
     */
    private static final int MAX_PORT = 65_535;

    /**
     * Minimum configured maximum size of the Jetty thread pool.
     */
    private static final int MINIMUM_MAX_THREADS = 16;

    /**
     * Minimum size of the Jetty thread pool.
     */
    private static final int MINIMUM_THREADS = 8;

    private final AtomicBoolean stopping;
    private String bindAddress;
    private Server server;
    private ServerConnector connector;
    private int threadPoolSize;
    private int port;
    private Map<String, HttpServlet> servletMap;
    private volatile boolean initialized;

    /**
     * Initialization.
     *
     */
    public JettyHttp() {
        this.bindAddress = "127.0.0.1";
        initialized = false;
        stopping = new AtomicBoolean(false);
    }

    private void setup() {
        var threadPool = new QueuedThreadPool(Math.max(threadPoolSize, MINIMUM_MAX_THREADS), MINIMUM_THREADS);
        threadPool.setName(getName());
        threadPool.setDaemon(true);
        var preparedServer = new Server(threadPool);
        // A fixed small selector budget does not depend on the machine's processor count.
        var preparedConnector = new ServerConnector(preparedServer, 1, 1);
        preparedConnector.setHost(bindAddress);
        preparedConnector.setReuseAddress(false);
        preparedConnector.setReusePort(false);
        preparedConnector.setInheritChannel(false);
        preparedConnector.setPort(port);
        preparedServer.addConnector(preparedConnector);

        var contexts = new ContextHandlerCollection();
        preparedServer.setHandler(contexts);
        var apiHandler = new ServletContextHandler(ServletContextHandler.SESSIONS);
        apiHandler.setContextPath("/");
        contexts.addHandler(apiHandler);
        servletMap.forEach((uri, servlet) -> apiHandler.addServlet(new ServletHolder(servlet), "/" + uri));

        server = preparedServer;
        connector = preparedConnector;
    }

    private boolean isStartedAt(int expectedPort) throws IOException {
        return connector.getTransport() instanceof ServerSocketChannel channel
            && new InetSocketAddress(connector.getHost(), expectedPort).equals(channel.getLocalAddress())
            && connector.getLocalPort() == expectedPort && server.isStarted();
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
            connector.close();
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
            if (stopping.get() || !isStartedAt(port)) {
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
                connector.close();
            }
            throw new IllegalStateException("Could not start configured HTTP", failure);
        }
    }

    /**
     * Selects the server bind address before initialization.
     *
     * @param address nonblank server address
     * @throws IllegalStateException    when the connector has already been prepared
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
