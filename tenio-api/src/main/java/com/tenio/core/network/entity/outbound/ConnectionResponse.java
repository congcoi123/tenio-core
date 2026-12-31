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

package com.tenio.core.network.entity.outbound;

import com.tenio.common.data.DataCollection;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;

import java.util.Collection;

/**
 * Builds an explicitly connection-scoped protocol response for authentication, recovery,
 * transport control or final reliable replies. Ordinary game messages use {@link Response}.
 *
 * <p>These addresses never follow a reconnect. The builder is single-caller and not thread-safe.
 * Use this contract to address a specific physical endpoint.
 *
 * @since 2.0.0
 */
public interface ConnectionResponse {

    /**
     * Sets the payload to encode for the connection.
     *
     * @param content the data collection carrying the reply
     * @return this builder
     */
    ConnectionResponse setContent(DataCollection content);

    /**
     * Addresses one specific physical connection.
     *
     * @param connection the connection receiving the protocol reply
     * @return this builder
     */
    ConnectionResponse setRecipientConnection(ReliableConnection connection);

    /**
     * Addresses multiple explicit physical connections.
     *
     * @param connections connections receiving the protocol reply
     * @return this builder
     */
    ConnectionResponse setRecipientConnections(Collection<ReliableConnection> connections);

    /**
     * Selects a delivery capability independently of outbound queue behavior.
     * The default is reliable delivery; unavailable datagrams fall back only
     * when the selected route permits it. No send is retried on another path.
     *
     * @param route the non-null delivery route
     * @return this builder
     * @since 2.0.0
     */
    ConnectionResponse route(DeliveryRoute route);

    /**
     * Requests supported application packet encryption.
     *
     * @return this builder
     */
    ConnectionResponse encrypted();

    /**
     * Sets explicit outbound queue behavior for this response.
     *
     * @param options the delivery options
     * @return this builder
     */
    ConnectionResponse delivery(DeliveryOptions options);

    /**
     * Dispatches the protocol reply to the addressed physical connection generation.
     */
    void write();

    /**
     * Writes a final reply and closes the explicitly addressed reliable connections.
     * Datagram-only delivery is not permitted. If the last packet cannot be admitted or written,
     * the recipients close without waiting for that unsent packet.
     *
     * @throws IllegalStateException if the builder specifies Datagram-only or player targets
     */
    void writeThenClose();
}
