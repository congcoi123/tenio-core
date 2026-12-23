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

package com.tenio.core.transport.api;

import java.net.SocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Lifecycle contract for a listening transport endpoint.
 *
 * @since 2.0.0
 */
public interface TransportServer {

    /**
     * Installs the connection listener. It must be called before {@link #start()}.
     * Listener callbacks may be concurrent and must not be assumed to run on an
     * application thread or a particular executor.
     *
     * @param listener listener for accepted connections and server failures
     */
    void setListener(TransportListener listener);

    /**
     * Starts the listener. Completion means the endpoint is bound and ready to
     * accept connections; it does not imply any client has connected.
     *
     * @return stage completed when startup succeeds or fails
     */
    CompletionStage<Void> start();

    /**
     * Reports the actual listener address while bound. An implementation without an
     * addressable endpoint may return empty. Readiness never implies an accepted client.
     *
     * @return the observed bound endpoint, or empty before bind or after shutdown
     * @since 2.0.0
     */
    default Optional<? extends SocketAddress> localAddress() {
        return Optional.empty();
    }

    /**
     * Stops accepting connections and releases server-owned resources. The
     * provider must document whether established connections are also closed.
     * Implementations should make repeated stop calls safe.
     *
     * @return stage completed when shutdown and resource cleanup finish
     */
    CompletionStage<Void> stop();
}
