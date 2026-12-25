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

package com.tenio.core.configuration.legacy;

import com.tenio.common.configuration.ConfigurationType;

/**
 * Scalar keys needed exclusively by the historical unversioned startup fixtures.
 * Named provider plans never read or synthesize these properties. This enum is
 * removed with the raw fixture startup path rather than expanding the provider SPI.
 *
 * @since 2.0.0
 */
public enum LegacyProviderConfigurationType implements ConfigurationType {

    /**
     * The number of threads using for handlers to read new messages from client sockets on the
     * server.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    WORKER_SOCKET_READER("socket-reader"),
    /**
     * The number of threads using for handlers to write new messages to client sockets on the server.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    WORKER_SOCKET_WRITER("socket-writer"),
    /**
     * The number of threads using for handlers of WebSocket producers on the server.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    WORKER_WEBSOCKET_PRODUCER("websocket-producer"),
    /**
     * The number of threads using for handlers of WebSocket consumers on the server.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    WORKER_WEBSOCKET_CONSUMER("websocket-consumer"),
    /**
     * Determines whether the WebSocket connection could use SSL configuration.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    NETWORK_PROP_WEBSOCKET_USING_SSL("websocket-using-ssl"),
    /**
     * Sets packet handling buffer size in bytes for the WebSocket sender.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    NETWORK_PROP_WEBSOCKET_SENDER_BUFFER_SIZE("websocket-sender-buffer-size"),
    /**
     * Sets packet handling buffer size in bytes for the WebSocket receiver.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    NETWORK_PROP_WEBSOCKET_RECEIVER_BUFFER_SIZE("websocket-receiver-buffer-size"),
    /**
     * Sets packet handling buffer size in bytes for the socket acceptor (Accepting new incoming
     * client sockets).
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    NETWORK_PROP_SOCKET_ACCEPTOR_BUFFER_SIZE("socket-acceptor-buffer-size"),
    /**
     * Sets packet handling buffer size in bytes for the socket receiver.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    NETWORK_PROP_SOCKET_READER_BUFFER_SIZE("socket-reader-buffer-size"),
    /**
     * Sets packet handling buffer size in bytes for the socket sender.
     * Historical unversioned fixture setting only; named provider plans do not populate it.
     */
    NETWORK_PROP_SOCKET_WRITER_BUFFER_SIZE("socket-writer-buffer-size"),
    /** NIO TCP startup selection for normal or isolated local staging endpoints. */
    NETWORK_TCP_TRANSPORT_SELECTION("tcp-transport-selection");

    private final String value;

    LegacyProviderConfigurationType(String value) {
        this.value = value;
    }

    /**
     * Resolves an exact historical scalar name without accepting aliases.
     * @param value XML property or worker name
     * @return matching historical key, or null when not a historical key
     */
    public static LegacyProviderConfigurationType getByValue(String value) {
        for (var key : values()) {
            if (key.value.equals(value)) {
                return key;
            }
        }
        return null;
    }

    /**
     * Returns the historical XML property or worker name.
     *
     * @return the exact historical configuration key
     */
    public String getValue() {
        return value;
    }
}
