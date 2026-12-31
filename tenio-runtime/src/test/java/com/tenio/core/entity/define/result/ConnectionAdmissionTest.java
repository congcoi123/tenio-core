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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.tenio.common.data.DataCollection;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Verifies the two admission shapes and rejects mixed lifecycle outcomes. */
class ConnectionAdmissionTest {

    /** Creates the fixture for JUnit. */
    ConnectionAdmissionTest() {
    }

    /** Address refusals retain peer metadata and cannot expose live connections or input. */
    @Test
    void refusesWithoutRegisteredConnection() {
        var peer = new ConnectionRefusal("peer", "provider", Optional.empty());
        for (var result : new ConnectionEstablishedResult[] {
                ConnectionEstablishedResult.ADDRESS_BANNED,
                ConnectionEstablishedResult.REACHED_MAX_CONNECTION_PER_IP}) {
            var admission = ConnectionAdmission.refused(peer, result);
            assertEquals(result, admission.result());
            assertTrue(result.isRefused());
            assertTrue(admission.isRefused());
            assertEquals(peer, admission.refusal().orElseThrow());
            assertTrue(admission.connection().isEmpty());
            assertTrue(admission.message().isEmpty());
        }
    }

    /** The registered path preserves exact ReliableConnection and initial message identity. */
    @Test
    void registeredResultKeepsConnectionAndRequest() {
        var connection = mock(ReliableConnection.class);
        var message = mock(DataCollection.class);
        var accepted = ConnectionAdmission.accepted(connection, message);
        var refused = ConnectionAdmission.refused(connection, message);
        var saturated = ConnectionAdmission.admissionCapacityRefused(connection, message);
        assertEquals(ConnectionEstablishedResult.SUCCESS, accepted.result());
        assertEquals(ConnectionEstablishedResult.REACHED_MAX_PLAYERS, refused.result());
        assertFalse(accepted.result().isRefused());
        assertFalse(accepted.isRefused());
        assertTrue(refused.result().isRefused());
        assertTrue(refused.isRefused());
        assertEquals(ConnectionEstablishedResult.REACHED_MAX_CONCURRENT_ADMISSIONS, saturated.result());
        assertTrue(saturated.isRefused());
        for (var admission : new ConnectionAdmission<?>[] {accepted, refused, saturated}) {
            assertSame(connection, admission.connection().orElseThrow());
            assertSame(message, admission.message().orElseThrow());
            assertTrue(admission.refusal().isEmpty());
        }
    }

    /** Invalid mixed outcomes cannot accidentally imply authentication or a reply route. */
    @Test
    void rejectsMixedAdmissionShapes() {
        var peer = new ConnectionRefusal("peer", "provider", Optional.empty());
        var connection = mock(ReliableConnection.class);
        var message = mock(DataCollection.class);
        assertThrows(IllegalArgumentException.class, () -> ConnectionAdmission.refused(
                peer, ConnectionEstablishedResult.SUCCESS));
        assertThrows(IllegalArgumentException.class, () -> new ConnectionAdmission<>(
                ConnectionEstablishedResult.ADDRESS_BANNED, Optional.of(connection), Optional.of(message), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> ConnectionAdmission.refused(
                peer, ConnectionEstablishedResult.REACHED_MAX_PLAYERS));
        assertThrows(IllegalArgumentException.class, () -> new ConnectionAdmission<>(
                ConnectionEstablishedResult.ADDRESS_BANNED, Optional.empty(), Optional.of(message), Optional.of(peer)));
    }
}
