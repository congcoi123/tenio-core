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

import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.configuration.TransportServerConfig;

/**
 * Factory and descriptor for one transport implementation. Implementations
 * must keep transport-library types behind this public contract.
 *
 * @since 2.0.0
 */
public interface TransportProvider {

    /**
     * Reports stable, non-blank provider identifier used for configuration.
     *
     * @return stable, non-blank provider identifier used for configuration
     */
    String id();

    /**
     * Reports immutable capabilities supported by connections from this provider.
     *
     * @return immutable capabilities supported by connections from this provider
     */
    TransportCapabilities capabilities();

    /**
     * Creates, but does not start, a transport server.
     *
     * @param config transport-neutral server configuration
     * @return an unstarted server
     */
    TransportServer createServer(TransportServerConfig config);
}
