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

package com.tenio.core.http;

import jakarta.servlet.http.HttpServlet;

import java.util.Map;

/**
 * Lifecycle contract for an optional HTTP servlet service. Implementations own
 * the HTTP server and its resources; the runtime only coordinates activation.
 *
 * @since 2.0.0
 */
public interface HttpService {

    /**
     * Prepares the configured service without accepting requests.
     */
    void initialize();

    /**
     * Performs the provider startup stage.
     */
    void start();

    /**
     * Activates the endpoint and reports bind failure to the launcher.
     */
    void activate();

    /**
     * Retires the provider and releases all owned HTTP resources, including
     * partial resources after an unsuccessful initialization.
     */
    void shutdown();

    /**
     * Reports the maximum asynchronous startup wait.
     *
     * @return maximum wait in milliseconds
     */
    int getMaximumStartingTimeInMilliseconds();

    /**
     * Sets the address before initialization.
     *
     * @param address configured bind address
     */
    void setBindAddress(String address);

    /**
     * Sets the requested HTTP worker capacity.
     *
     * @param threadPoolSize configured worker count
     */
    void setThreadPoolSize(int threadPoolSize);

    /**
     * Selects the endpoint port.
     *
     * @param port configured fixed port
     */
    void setPort(int port);

    /**
     * Selects registered servlet mappings.
     *
     * @param servletMap paths and application servlets
     */
    void setServletMap(Map<String, HttpServlet> servletMap);
}
