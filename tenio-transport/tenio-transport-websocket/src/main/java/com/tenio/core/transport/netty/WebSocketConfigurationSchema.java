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

package com.tenio.core.transport.netty;

import com.tenio.core.transport.configuration.TransportConfigurationSchema;
import com.tenio.core.transport.configuration.TransportOption;
import java.util.Map;

/**
 * Declares the public Netty WebSocket listener configuration and validation rules.
 *
 * @since 2.0.0
 */
public final class WebSocketConfigurationSchema implements TransportConfigurationSchema {

    /**
     * Default configured provider buffer size in bytes.
     */
    private static final int DEFAULT_BUFFER = 1024;

    /** Maximum socket buffer hint accepted by the provider. */
    private static final int MAX_BUFFER_BYTES = 1024 * 1024;

    /** Absolute ceiling for an explicitly selected listener event-loop group. */
    private static final int MAX_WORKERS = 64;
    /** Physical child limit per listener, including pending negotiations. */
    static final String MAX_CONNECTIONS = "max-connections";

    /** Time budget from physical acceptance through upgrade. */
    static final String HANDSHAKE_TIMEOUT = "handshake-timeout-seconds";

    /** Time budget from upgrade through the first complete application message. */
    static final String FIRST_MESSAGE_TIMEOUT = "first-message-timeout-seconds";

    /** Default simultaneous physical children per named listener. */
    private static final int DEFAULT_CONNECTIONS = 2_048;

    /** Maximum supported physical child limit. */
    private static final int CONNECTION_CEILING = 65_535;

    /** Default absolute upgrade deadline in seconds. */
    private static final int DEFAULT_HANDSHAKE_SECONDS = 10;

    /** Default first complete message deadline in seconds. */
    private static final int DEFAULT_FIRST_MESSAGE_SECONDS = 15;

    /** Maximum negotiation and first message deadline in seconds. */
    private static final int MAX_TIMEOUT_SECONDS = 300;

    private static final Map<String, TransportOption> OPTIONS = Map.of(
            MAX_CONNECTIONS, TransportOption.integer(DEFAULT_CONNECTIONS, 1, CONNECTION_CEILING),
            HANDSHAKE_TIMEOUT, TransportOption.integer(DEFAULT_HANDSHAKE_SECONDS, 1, MAX_TIMEOUT_SECONDS),
            FIRST_MESSAGE_TIMEOUT, TransportOption.integer(DEFAULT_FIRST_MESSAGE_SECONDS, 1, MAX_TIMEOUT_SECONDS),
            "producer-workers", TransportOption.integer(1, 1, MAX_WORKERS),
            "consumer-workers", TransportOption.integer(1, 1, MAX_WORKERS),
            "sender-buffer-size", TransportOption.integer(DEFAULT_BUFFER, 1, MAX_BUFFER_BYTES),
            "receiver-buffer-size", TransportOption.integer(DEFAULT_BUFFER, 1, MAX_BUFFER_BYTES),
            "ssl", TransportOption.bool(false));

    /** Creates the Netty WebSocket schema for service discovery. */
    public WebSocketConfigurationSchema() {
    }

    @Override
    public String id() {
        return "netty-websocket";
    }

    @Override
    public Map<String, TransportOption> options() {
        return OPTIONS;
    }

    @Override
    public boolean datagramPort() {
        return false;
    }
}
