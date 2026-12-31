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

package com.tenio.core.entity.define.result;

import com.tenio.common.data.DataCollection;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.ConnectionRefusal;

import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of a connection establishment attempt, before Player authentication.
 * Every non-success result is a refusal. A pre-registration refusal carries immutable peer metadata
 * instead of a registered connection. An accepted admission or a post-registration capacity refusal
 * carries the connection and, if available, its initial request. Only registered refusals
 * can request a final reliable response through ConnectionResponse.writeThenClose().
 *
 * @param <D>        initial message data type
 * @param result     establishment outcome
 * @param connection registered connection, absent on address refusal
 * @param message    initial application request, absent on address refusal
 * @param refusal    refused peer metadata, present only on pre-registration refusal
 * @since 2.0.0
 */
public record ConnectionAdmission<D extends DataCollection>(
    ConnectionEstablishedResult result, Optional<ReliableConnection> connection,
    Optional<D> message, Optional<ConnectionRefusal> refusal) {

    /**
     * Validates that pre-registration and post-registration outcomes cannot be mixed.
     */
    public ConnectionAdmission {
        Objects.requireNonNull(result);
        Objects.requireNonNull(connection);
        Objects.requireNonNull(message);
        Objects.requireNonNull(refusal);
        boolean rejectedAddress = result == ConnectionEstablishedResult.ADDRESS_BANNED
            || result == ConnectionEstablishedResult.REACHED_MAX_CONNECTION_PER_IP;
        if (rejectedAddress != refusal.isPresent() || rejectedAddress == connection.isPresent()
            || (rejectedAddress && message.isPresent())) {
            throw new IllegalArgumentException("Invalid connection admission outcome");
        }
    }

    /**
     * Reports whether admission was refused, independently of the presence of a connection
     * or pre-registration peer metadata.
     *
     * @return true if admission was refused
     * @since 2.0.0
     */
    public boolean isRefused() {
        return result.isRefused();
    }

    /**
     * Reports accepted admission after the connection was registered.
     *
     * @param connection the registered connection
     * @param message    the initial request, if any
     * @param <D>        request data type
     * @return the outcome
     */
    public static <D extends DataCollection> ConnectionAdmission<D> accepted(ReliableConnection connection, D message) {
        return new ConnectionAdmission<>(ConnectionEstablishedResult.SUCCESS, Optional.of(connection),
            Optional.ofNullable(message), Optional.empty());
    }

    /**
     * Reports a refused admission after registration because the server reached Player capacity.
     * The connection is available for a final reliable response via ConnectionResponse.writeThenClose(),
     * but application login must not proceed.
     *
     * @param connection the registered connection that will be closed
     * @param message    the initial request, if any
     * @param <D>        request data type
     * @return the refused outcome
     */
    public static <D extends DataCollection> ConnectionAdmission<D> refused(ReliableConnection connection, D message) {
        return new ConnectionAdmission<>(ConnectionEstablishedResult.REACHED_MAX_PLAYERS, Optional.of(connection),
            Optional.ofNullable(message), Optional.empty());
    }

    /**
     * Reports a registered connection rejected before authentication due to the live admission limit.
     *
     * @param connection the registered connection that will be closed
     * @param message the initial request, if any
     * @param <D> request data type
     * @return the refused outcome
     * @since 2.0.0
     */
    public static <D extends DataCollection> ConnectionAdmission<D> admissionCapacityRefused(ReliableConnection connection,
            D message) {
        return new ConnectionAdmission<>(ConnectionEstablishedResult.REACHED_MAX_CONCURRENT_ADMISSIONS,
                Optional.of(connection), Optional.ofNullable(message), Optional.empty());
    }

    /**
     * Reports a refused physical peer without exposing a registered connection.
     *
     * @param refusal immutable observation of the rejected peer
     * @param result  address policy outcome
     * @param <D>     request data type
     * @return the outcome
     */
    public static <D extends DataCollection> ConnectionAdmission<D> refused(
        ConnectionRefusal refusal, ConnectionEstablishedResult result) {
        return new ConnectionAdmission<>(result, Optional.empty(), Optional.empty(), Optional.of(refusal));
    }
}
