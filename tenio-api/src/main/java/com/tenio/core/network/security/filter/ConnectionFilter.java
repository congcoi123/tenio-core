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

package com.tenio.core.network.security.filter;

import com.tenio.core.entity.define.result.ConnectionEstablishedResult;

/**
 * Defines the interface for connection filtering and security management.
 * This interface provides mechanisms to control and validate incoming connections
 * based on IP addresses, connection limits, and banned address lists.
 *
 * <p>Key features:
 * <ul>
 *   <li>IP address validation and tracking</li>
 *   <li>Connection limit enforcement per IP</li>
 *   <li>Banned address management</li>
 *   <li>Verified address tracking</li>
 *   <li>Configurable connection limits</li>
 * </ul>
 *
 * <p>Note: This interface is crucial for implementing security measures
 * and preventing abuse of the server's resources. Register an implementation as an
 * active application bean. The same instance handles concurrent admissions and retirements
 * across reliable listeners; validation and reservation must be atomic, thread-safe and
 * nonblocking. Refusals must not reserve a slot; release only the reservation belonging
 * to a previously accepted physical connection.
 *
 * @see ConnectionEstablishedResult
 * @since 0.3.0
 */
public interface ConnectionFilter {

    /**
     * Default maximum number of connections per ip.
     */
    int DEFAULT_MAX_CONNECTIONS_PER_IP = 10;

    /**
     * Appends an IP address into the banned list.
     *
     * @param addressIp a {@link String} IP address appended into the banned list
     */
    void addBannedAddress(String addressIp);

    /**
     * Removes an IP address from the banned list.
     *
     * @param addressIp a {@link String} IP address removed from the banned list
     */
    void removeBannedAddress(String addressIp);

    /**
     * Retrieves all banned IP addresses.
     *
     * @return an array of {@link String} banned IP addresses
     */
    String[] getBannedAddresses();

    /**
     * Validates the remote address and reserves one physical connection slot before Core
     * Connection registration. Only success reserves a slot; a banned or over-limit address
     * returns a refusal result; the connection manager exposes peer metadata to the application
     * event, without a registered response recipient.
     *
     * @param addressIp remote IP address
     * @return the admission result; only success reserves an address slot
     */
    ConnectionEstablishedResult validateAndAddAddress(String addressIp);

    /**
     * Releases one previously reserved address slot when its physical connection is retired
     * or registration is rolled back. Does not remove a Player or change an address ban.
     *
     * @param addressIp remote IP address whose slot is released
     */
    void removeAddress(String addressIp);

    /**
     * Configures the shared concurrent connection limit per IP. The default filter counts
     * admitted reliable connections, including those awaiting authentication, across listeners.
     * Datagram companions, HTTP requests, Cluster exchanges and retained Players are not
     * additional connection reservations in this filter.
     *
     * @param maxConnections positive maximum simultaneous admitted Connections per IP
     */
    void configureMaxConnectionsPerIp(int maxConnections);
}
