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

package com.tenio.core.network.entity.outbound.implement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.server.Server;
import com.tenio.core.server.ServerImpl;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Exercises response impl behavior through {@code testNewInstance}, {@code testNewInstanceCreatesNonNull}, {@code
 * testDefaultDeliveryOptionsAreAbsent} and related scenarios.
 */
class ResponseImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    ResponseImplTest() {
    }

    private ResponseImpl response;
    private Server mockServer;
    private MockedStatic<ServerImpl> mockedServerImpl;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
    void setUp() {
        mockServer = mock(Server.class);
        mockedServerImpl = mockStatic(ServerImpl.class);
        mockedServerImpl.when(ServerImpl::getInstance).thenReturn(mockServer);

        response = ResponseImpl.newInstance();
    }

    /**
     * Releases resources allocated by the test.
     */
    @AfterEach
    void tearDown() {
        mockedServerImpl.close();
    }

    /**
     * Verifies that the factory creates an instance.
     */
    @Test
    void testNewInstance() {
        ResponseImpl.newInstance();
    }

    /**
     * Tests new instance creates non null.
     */
    @Test
    void testNewInstanceCreatesNonNull() {
        assertNotNull(response);
    }

    /**
     * Tests default delivery options are absent.
     */
    @Test
    void testDefaultDeliveryOptionsAreAbsent() {
        assertNull(response.getDeliveryOptions());
    }

    /**
     * Tests default needs encrypted is false.
     */
    @Test
    void testDefaultNeedsEncryptedIsFalse() {
        assertFalse(response.needsEncrypted());
    }

    /**
     * Tests default recipient collections are null.
     */
    @Test
    void testDefaultRecipientCollectionsAreNull() {
        assertNull(response.getRecipientPlayers());
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    /**
     * Tests set and get content.
     */
    @Test
    void testSetAndGetContent() {
        DataCollection content = mock(DataCollection.class);
        response.setContent(content);
        assertEquals(content, response.getContent());
    }

    /**
     * Tests get data type delegates to content.
     */
    @Test
    void testGetDataTypeDelegatesToContent() {
        DataCollection content = mock(DataCollection.class);
        when(content.getType()).thenReturn(DataType.MSG_PACK);
        response.setContent(content);
        assertEquals(DataType.MSG_PACK, response.getDataType());
    }

    /**
     * Tests delivery options setter and getter.
     */
    @Test
    void testDeliveryOptionsSetterAndGetter() {
        response.delivery(DeliveryOptions.important());
        assertEquals(DeliveryOptions.important(), response.getDeliveryOptions());
    }

    /**
     * Tests encrypted flag is set by encrypted.
     */
    @Test
    void testEncryptedFlagIsSetByEncrypted() {
        response.encrypted();
        assertTrue(response.needsEncrypted());
    }

    /**
     * Tests set recipient player adds single player.
     */
    @Test
    void testSetRecipientPlayerAddsSinglePlayer() {
        Player player = mock(Player.class);
        response.setRecipientPlayer(player);
        assertNotNull(response.getRecipientPlayers());
        assertTrue(response.getRecipientPlayers().contains(player));
    }

    /**
     * Tests set recipient players adds collection.
     */
    @Test
    void testSetRecipientPlayersAddsCollection() {
        Player player1 = mock(Player.class);
        Player player2 = mock(Player.class);
        response.setRecipientPlayers(List.of(player1, player2));
        assertEquals(2, response.getRecipientPlayers().size());
    }

    /**
     * Tests set recipient stream goes to reliable connections.
     */
    @Test
    void testSetRecipientStreamGoesToReliableConnections() {
        ReliableConnection connection = mock(ConnectionContext.class);
        when(connection.hasReliableRoute()).thenReturn(true);
        when(connection.getDatagramConnection()).thenReturn(Optional.empty());

        response.setRecipientConnection(connection);

        assertNotNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientReliableConnections().contains(connection));
        assertNull(response.getRecipientDatagramConnections());
    }

    /**
     * Tests set recipient connection stream with datagram and prioritized datagram goes to datagram connections.
     */
    @Test
    void testSetRecipientConnectionStreamWithDatagramAndPrioritizedDatagramGoesToDatagramConnections() {
        ReliableConnection connection = mock(ConnectionContext.class);
        when(connection.hasReliableRoute()).thenReturn(true);
        var connectionDatagram = mock(DatagramConnection.class);
        when(connectionDatagram.isAvailable()).thenReturn(true);
        when(connection.getDatagramConnection()).thenReturn(Optional.of(connectionDatagram));

        response.route(DeliveryRoute.PREFER_DATAGRAM).setRecipientConnection(connection);

        assertNotNull(response.getRecipientDatagramConnections());
        assertTrue(response.getRecipientDatagramConnections().contains(connection));
        assertNull(response.getRecipientReliableConnections());
    }

    /**
     * Tests set recipient connection stream with datagram and only datagram goes to datagram connections.
     */
    @Test
    void testSetRecipientConnectionStreamWithDatagramAndOnlyDatagramGoesToDatagramConnections() {
        ReliableConnection connection = mock(ConnectionContext.class);
        when(connection.hasReliableRoute()).thenReturn(true);
        var connectionDatagram = mock(DatagramConnection.class);
        when(connectionDatagram.isAvailable()).thenReturn(true);
        when(connection.getDatagramConnection()).thenReturn(Optional.of(connectionDatagram));

        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(connection);

        assertNotNull(response.getRecipientDatagramConnections());
        assertTrue(response.getRecipientDatagramConnections().contains(connection));
        assertNull(response.getRecipientReliableConnections());
    }

    /**
     * Tests set recipient connection without datagram is ignored when only datagram.
     */
    @Test
    void testSetRecipientConnectionWithoutDatagramIsIgnoredWhenOnlyDatagram() {
        ReliableConnection connection = mock(ConnectionContext.class);
        when(connection.hasReliableRoute()).thenReturn(true);
        when(connection.getDatagramConnection()).thenReturn(Optional.empty());

        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(connection);

        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
    }

    /**
     * Tests set recipient message is ignored when only datagram.
     */
    @Test
    void testSetRecipientMessageIsIgnoredWhenOnlyDatagram() {
        ReliableConnection connection = mock(ConnectionContext.class);

        when(connection.hasReliableRoute()).thenReturn(true);

        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(connection);

        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
    }

    /**
     * Tests set recipient message goes to reliable connections.
     */
    @Test
    void testSetRecipientMessageGoesToReliableConnections() {
        ReliableConnection connection = mock(ConnectionContext.class);

        when(connection.hasReliableRoute()).thenReturn(true);

        response.setRecipientConnection(connection);

        assertNotNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientReliableConnections().contains(connection));
        assertNull(response.getRecipientDatagramConnections());
    }

    /**
     * A preferred datagram can fall back before dispatch on either reliable framing.
     */
    @Test
    void preferredDatagramFallsBackWithoutConsultingProtocol() {
        ReliableConnection connection = mock(ConnectionContext.class);
        when(connection.hasReliableRoute()).thenReturn(true);
        response.route(DeliveryRoute.PREFER_DATAGRAM).setRecipientConnection(connection);
        assertEquals(List.of(connection), response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        verify(connection, never()).getTransportKind();
    }

    /**
     * Tests set recipient connections adds multiple.
     */
    @Test
    void testSetRecipientConnectionsAddsMultiple() {
        ReliableConnection s1 = mock(ConnectionContext.class);
        ReliableConnection s2 = mock(ConnectionContext.class);
        when(s1.hasReliableRoute()).thenReturn(true);
        when(s1.getDatagramConnection()).thenReturn(Optional.empty());
        when(s2.hasReliableRoute()).thenReturn(true);
        when(s2.getDatagramConnection()).thenReturn(Optional.empty());

        response.setRecipientConnections(List.of(s1, s2));

        assertEquals(2, response.getRecipientReliableConnections().size());
    }

    /**
     * Tests to string is not null.
     */
    @Test
    void testToStringIsNotNull() {
        assertNotNull(response.toString());
        assertTrue(response.toString().contains("Response"));
    }

    /**
     * Tests set recipient players second call uses add all.
     */
    @Test
    void testSetRecipientPlayersSecondCallUsesAddAll() {
        Player p1 = mock(Player.class);
        Player p2 = mock(Player.class);
        response.setRecipientPlayers(new ArrayList<>(List.of(p1)));
        response.setRecipientPlayers(List.of(p2));
        assertEquals(2, response.getRecipientPlayers().size());
        assertTrue(response.getRecipientPlayers().contains(p1));
        assertTrue(response.getRecipientPlayers().contains(p2));
    }

    /**
     * Tests player with physical connection but no logical authentication cannot route.
     */
    @Test
    void playerWithPhysicalConnectionButNoLogicalAuthenticationCannotRoute() {
        Player player = mock(Player.class);
        ReliableConnection connection = mock(ConnectionContext.class);
        when(player.getConnection()).thenReturn(Optional.of(connection));
        response.setRecipientPlayer(player);
        response.prepareRecipients(mockServer, false);
        assertNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientPlayers().isEmpty());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    /**
     * Tests unassociated server side player receives only outbound notification.
     */
    @Test
    void unassociatedServerSidePlayerReceivesOnlyOutboundNotification() {
        Player player = mock(Player.class);
        response.setRecipientPlayer(player);
        response.prepareRecipients(mockServer, false);
        assertNotNull(response.getNonConnectionRecipientPlayers());
        assertTrue(response.getNonConnectionRecipientPlayers().contains(player));
        assertTrue(response.getRecipientPlayers().isEmpty());
    }

    /**
     * Tests unassociated player is ignored when only datagram.
     */
    @Test
    void unassociatedPlayerIsIgnoredWhenOnlyDatagram() {
        Player player = mock(Player.class);
        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientPlayer(player);
        response.prepareRecipients(mockServer, false);
        assertTrue(response.getRecipientPlayers().isEmpty());
        assertNull(response.getNonConnectionRecipientPlayers());
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
    }

    /**
     * Tests unassociated address cannot acquire later physical connection.
     */
    @Test
    void unassociatedAddressCannotAcquireLaterPhysicalConnection() {
        Player player = mock(Player.class);
        response.setRecipientPlayer(player);
        ReliableConnection lateConnection = mock(ConnectionContext.class);
        when(player.getConnection()).thenReturn(Optional.of(lateConnection));
        response.prepareRecipients(mockServer, false);
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    /**
     * Tests write() calls ServerImpl.getInstance().write(this, false).
     */
    @Test
    @DisplayName("write() calls ServerImpl.getInstance().write(this, false)")
    void testWriteCallsServerWrite() {
        assertDoesNotThrow(() -> response.write());
        verify(mockServer).write(response, false);
    }

    /**
     * Tests writeThenClose() calls ServerImpl.getInstance().write(this, true).
     */
    @Test
    @DisplayName("writeThenClose() calls ServerImpl.getInstance().write(this, true)")
    void testWriteThenCloseCallsServerWriteWithTrue() {
        assertDoesNotThrow(() -> response.writeThenClose());
        verify(mockServer).write(response, true);
    }
}
