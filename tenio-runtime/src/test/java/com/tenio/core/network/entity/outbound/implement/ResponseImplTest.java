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
import com.tenio.core.network.entity.connection.Connection;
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

/**
 * Exercises response impl behavior through {@code testNewInstance}, {@code testNewInstanceCreatesNonNull}, {@code
 * testDefaultDeliveryOptionsAreAbsent} and related scenarios.
 */
class ResponseImplTest {

    private ResponseImpl response;
    private Server mockServer;
    private MockedStatic<ServerImpl> mockedServerImpl;

    @BeforeEach
    void setUp() {
        mockServer = mock(Server.class);
        mockedServerImpl = mockStatic(ServerImpl.class);
        mockedServerImpl.when(ServerImpl::getInstance).thenReturn(mockServer);

        response = ResponseImpl.newInstance();
    }

    @AfterEach
    void tearDown() {
        mockedServerImpl.close();
    }

    @Test
    void testNewInstance() {
        ResponseImpl.newInstance();
    }

    @Test
    void testNewInstanceCreatesNonNull() {
        assertNotNull(response);
    }

    @Test
    void testDefaultDeliveryOptionsAreAbsent() {
        assertNull(response.getDeliveryOptions());
    }

    @Test
    void testDefaultNeedsEncryptedIsFalse() {
        assertFalse(response.needsEncrypted());
    }

    @Test
    void testDefaultRecipientCollectionsAreNull() {
        assertNull(response.getRecipientPlayers());
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    @Test
    void testSetAndGetContent() {
        DataCollection content = mock(DataCollection.class);
        response.setContent(content);
        assertEquals(content, response.getContent());
    }

    @Test
    void testGetDataTypeDelegatesToContent() {
        DataCollection content = mock(DataCollection.class);
        when(content.getType()).thenReturn(DataType.MSG_PACK);
        response.setContent(content);
        assertEquals(DataType.MSG_PACK, response.getDataType());
    }

    @Test
    void testDeliveryOptionsSetterAndGetter() {
        response.delivery(DeliveryOptions.important());
        assertEquals(DeliveryOptions.important(), response.getDeliveryOptions());
    }

    @Test
    void testEncryptedFlagIsSetByEncrypted() {
        response.encrypted();
        assertTrue(response.needsEncrypted());
    }

    @Test
    void testSetRecipientPlayerAddsSinglePlayer() {
        Player player = mock(Player.class);
        response.setRecipientPlayer(player);
        assertNotNull(response.getRecipientPlayers());
        assertTrue(response.getRecipientPlayers().contains(player));
    }

    @Test
    void testSetRecipientPlayersAddsCollection() {
        Player player1 = mock(Player.class);
        Player player2 = mock(Player.class);
        response.setRecipientPlayers(List.of(player1, player2));
        assertEquals(2, response.getRecipientPlayers().size());
    }

    @Test
    void testSetRecipientStreamGoesToReliableConnections() {
        Connection session = mock(ConnectionContext.class);
        when(session.hasReliableRoute()).thenReturn(true);
        when(session.hasDatagramRoute()).thenReturn(false);

        response.setRecipientConnection(session);

        assertNotNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientReliableConnections().contains(session));
        assertNull(response.getRecipientDatagramConnections());
    }

    @Test
    void testSetRecipientSessionTcpWithUdpAndPrioritizedUdpGoesToDatagramSessions() {
        Connection session = mock(ConnectionContext.class);
        when(session.hasReliableRoute()).thenReturn(true);
        when(session.hasDatagramRoute()).thenReturn(true);

        response.route(DeliveryRoute.PREFER_DATAGRAM).setRecipientConnection(session);

        assertNotNull(response.getRecipientDatagramConnections());
        assertTrue(response.getRecipientDatagramConnections().contains(session));
        assertNull(response.getRecipientReliableConnections());
    }

    @Test
    void testSetRecipientSessionTcpWithUdpAndOnlyUdpGoesToDatagramSessions() {
        Connection session = mock(ConnectionContext.class);
        when(session.hasReliableRoute()).thenReturn(true);
        when(session.hasDatagramRoute()).thenReturn(true);

        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(session);

        assertNotNull(response.getRecipientDatagramConnections());
        assertTrue(response.getRecipientDatagramConnections().contains(session));
        assertNull(response.getRecipientReliableConnections());
    }

    @Test
    void testSetRecipientSessionWithoutUdpIsIgnoredWhenOnlyUdp() {
        Connection session = mock(ConnectionContext.class);
        when(session.hasReliableRoute()).thenReturn(true);
        when(session.hasDatagramRoute()).thenReturn(false);

        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(session);

        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
    }

    @Test
    void testSetRecipientWebSocketIsIgnoredWhenOnlyUdp() {
        Connection session = mock(ConnectionContext.class);

        when(session.hasReliableRoute()).thenReturn(true);

        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(session);

        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
    }

    @Test
    void testSetRecipientMessageGoesToReliableConnections() {
        Connection session = mock(ConnectionContext.class);

        when(session.hasReliableRoute()).thenReturn(true);

        response.setRecipientConnection(session);

        assertNotNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientReliableConnections().contains(session));
        assertNull(response.getRecipientDatagramConnections());
    }

    /**
     * A preferred datagram can fall back before dispatch on either reliable framing.
     */
    @Test
    void preferredDatagramFallsBackWithoutConsultingProtocol() {
        Connection connection = mock(ConnectionContext.class);
        when(connection.hasReliableRoute()).thenReturn(true);
        response.route(DeliveryRoute.PREFER_DATAGRAM).setRecipientConnection(connection);
        assertEquals(List.of(connection), response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        verify(connection, never()).isStream();
        verify(connection, never()).isMessage();
        verify(connection, never()).hasDatagramAssociation();
    }

    @Test
    void testSetRecipientSessionsAddsMultiple() {
        Connection s1 = mock(ConnectionContext.class);
        Connection s2 = mock(ConnectionContext.class);
        when(s1.hasReliableRoute()).thenReturn(true);
        when(s1.hasDatagramRoute()).thenReturn(false);
        when(s2.hasReliableRoute()).thenReturn(true);
        when(s2.hasDatagramRoute()).thenReturn(false);

        response.setRecipientConnections(List.of(s1, s2));

        assertEquals(2, response.getRecipientReliableConnections().size());
    }

    @Test
    void testToStringIsNotNull() {
        assertNotNull(response.toString());
        assertTrue(response.toString().contains("Response"));
    }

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

    @Test
    void playerWithPhysicalConnectionButNoLogicalAuthenticationCannotRoute() {
        Player player = mock(Player.class);
        Connection connection = mock(ConnectionContext.class);
        when(player.getConnection()).thenReturn(Optional.of(connection));
        response.setRecipientPlayer(player);
        response.prepareRecipients(mockServer, false);
        assertNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientPlayers().isEmpty());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    @Test
    void unassociatedServerSidePlayerReceivesOnlyOutboundNotification() {
        Player player = mock(Player.class);
        response.setRecipientPlayer(player);
        response.prepareRecipients(mockServer, false);
        assertNotNull(response.getNonConnectionRecipientPlayers());
        assertTrue(response.getNonConnectionRecipientPlayers().contains(player));
        assertTrue(response.getRecipientPlayers().isEmpty());
    }

    @Test
    void unassociatedPlayerIsIgnoredWhenOnlyUdp() {
        Player player = mock(Player.class);
        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientPlayer(player);
        response.prepareRecipients(mockServer, false);
        assertTrue(response.getRecipientPlayers().isEmpty());
        assertNull(response.getNonConnectionRecipientPlayers());
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
    }

    @Test
    void unassociatedAddressCannotAcquireLaterPhysicalConnection() {
        Player player = mock(Player.class);
        response.setRecipientPlayer(player);
        Connection lateConnection = mock(ConnectionContext.class);
        when(player.getConnection()).thenReturn(Optional.of(lateConnection));
        response.prepareRecipients(mockServer, false);
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    @Test
    @DisplayName("write() calls ServerImpl.getInstance().write(this, false)")
    void testWriteCallsServerWrite() {
        assertDoesNotThrow(() -> response.write());
        verify(mockServer).write(response, false);
    }

    @Test
    @DisplayName("writeThenClose() calls ServerImpl.getInstance().write(this, true)")
    void testWriteThenCloseCallsServerWriteWithTrue() {
        assertDoesNotThrow(() -> response.writeThenClose());
        verify(mockServer).write(response, true);
    }
}
