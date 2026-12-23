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

package com.tenio.core.network.entity.outbound.internal;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;

import java.util.Collection;

/**
 * Internal network writer view of a resolved outbound response.
 *
 * <p>Logical ownership is resolved by the runtime before dispatch. Physical groups are
 * queried again following outgoing events to reject invalidated generations. This contract
 * is not an application response builder or a transport-provider interface.
 *
 * @since 2.0.0
 */
public interface OutboundDispatch {

    /**
     * Retrieves the response payload.
     *
     * @return the application data collection
     */
    DataCollection getContent();

    /**
     * Retrieves the payload encoding type.
     *
     * @return the data type used by packet encoding
     */
    DataType getDataType();

    /**
     * Retrieves the current connected player notification recipients.
     *
     * @return player recipients, or null when no such group exists
     */
    Collection<Player> getRecipientPlayers();

    /**
     * Retrieves the currently detached player notification recipients.
     *
     * @return detached recipients, or null when no such group exists
     */
    Collection<Player> getNonConnectionRecipientPlayers();

    /**
     * Retrieves the still-current TCP recipient group.
     *
     * @return TCP connections, or null when empty
     */
    Collection<Connection> getRecipientSocketConnections();

    /**
     * Retrieves the still-current UDP recipient group.
     *
     * @return datagram-associated connections, or null when empty
     */
    Collection<Connection> getRecipientDatagramConnections();

    /**
     * Retrieves the still-current WebSocket recipient group.
     *
     * @return WebSocket connections, or null when empty
     */
    Collection<Connection> getRecipientWebSocketConnections();

    /**
     * Determines whether the packet needs application encryption.
     *
     * @return whether the response requested encryption
     */
    boolean needsEncrypted();

    /**
     * Retrieves the queue policy associated with the response.
     *
     * @return delivery options, or null for default FIFO
     */
    DeliveryOptions getDeliveryOptions();
}
