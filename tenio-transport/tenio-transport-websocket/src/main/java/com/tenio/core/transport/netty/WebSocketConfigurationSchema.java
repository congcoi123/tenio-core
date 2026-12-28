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
    private static final Map<String, TransportOption> OPTIONS = Map.of(
            "producer-workers", TransportOption.integer(1, 1, Integer.MAX_VALUE),
            "consumer-workers", TransportOption.integer(1, 1, Integer.MAX_VALUE),
            "sender-buffer-size", TransportOption.integer(DEFAULT_BUFFER, 1, Integer.MAX_VALUE),
            "receiver-buffer-size", TransportOption.integer(DEFAULT_BUFFER, 1, Integer.MAX_VALUE),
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
