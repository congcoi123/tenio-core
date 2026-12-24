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

import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.entity.Player;
import com.tenio.core.command.client.AuthenticatedCommandScope;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.outbound.ConnectionResponse;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.server.Server;
import com.tenio.core.server.ServerImpl;
import com.tenio.core.server.session.SessionManager;
import com.tenio.core.session.internal.SessionRegistry.Binding;
import com.tenio.core.api.session.Session;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable response builder. Logical targets capture an exact incarnation and ownership generation;
 * explicitly addressed connections are reserved for connection-specific protocol replies.
 * Instances are not thread-safe and must be prepared and written by their owning caller.
 *
 * @see Response
 */
public final class ResponseImpl implements Response, ConnectionResponse, OutboundDispatch {

    /**
     * Captures a response recipient together with the logical address and owning manager.
     */
    private record Address(Player player, Session logical, Binding owner) {
    }

    /**
     * Carries a resolved player and current owner for dispatch validation.
     */
    private record Resolved(Player player, Binding owner, SessionManager manager) {
    }

    private DataCollection content;
    private Collection<Player> players;
    private Collection<Player> nonSessionPlayers;
    private Collection<Connection> socketSessions;
    private Collection<Connection> datagramSessions;
    private Collection<Connection> webSocketSessions;
    private final List<Connection> explicitConnections = new ArrayList<>();
    private final List<Address> addresses = new ArrayList<>();
    private final Map<Session, Address> logicalAddresses = new IdentityHashMap<>();
    private final Map<Player, Address> unassociatedAddresses = new IdentityHashMap<>();
    private final Map<Connection, Resolved> resolvedOwners = new IdentityHashMap<>();
    private final Map<Player, Address> preparedOffline = new IdentityHashMap<>();
    private SessionManager preparedManager;
    private DeliveryOptions deliveryOptions;
    private boolean prioritizedUdp;
    private boolean onlyUdp;
    private boolean encrypted;

    private ResponseImpl() {
        // Construct an empty response. No network or logical ownership lookup occurs until addressing.
    }

    /**
     * Creates a new response instance.
     *
     * @return an empty response builder
     */
    public static ResponseImpl newInstance() {
        return new ResponseImpl();
    }

    @Override
    public ResponseImpl delivery(DeliveryOptions options) {
        deliveryOptions = Objects.requireNonNull(options);
        return this;
    }

    @Override
    public DeliveryOptions getDeliveryOptions() {
        return deliveryOptions;
    }

    @Override
    public DataCollection getContent() {
        return content;
    }

    @Override
    public ResponseImpl setContent(DataCollection content) {
        this.content = content;
        return this;
    }

    @Override
    public DataType getDataType() {
        return content.getType();
    }

    @Override
    public Collection<Player> getRecipientPlayers() {
        if (players == null || resolvedOwners.isEmpty()) {
            return players;
        }
        List<Player> current = new ArrayList<>(players.size());
        for (Player player : players) {
            Connection connection = player.getConnection().orElse(null);
            Resolved resolved = resolvedOwners.get(connection);
            if (resolved != null && resolved.player() == player
                    && resolved.manager().isCurrent(player, connection, resolved.owner())) {
                current.add(player);
            }
        }
        return current;
    }

    @Override
    public Collection<Player> getNonConnectionRecipientPlayers() {
        if (nonSessionPlayers == null || preparedOffline.isEmpty()) {
            return nonSessionPlayers;
        }
        List<Player> detached = new ArrayList<>(nonSessionPlayers.size());
        for (Player player : nonSessionPlayers) {
            Address address = preparedOffline.get(player);
            if (address != null && isStillDetached(player, address.logical(), preparedManager)) {
                detached.add(player);
            }
        }
        return detached.isEmpty() ? null : detached;
    }

    @Override
    public Collection<Connection> getRecipientSocketConnections() {
        return currentConnections(socketSessions);
    }

    @Override
    public Collection<Connection> getRecipientDatagramConnections() {
        return currentConnections(datagramSessions);
    }

    @Override
    public Collection<Connection> getRecipientWebSocketConnections() {
        return currentConnections(webSocketSessions);
    }

    @Override
    public ResponseImpl setRecipientPlayers(Collection<Player> recipients) {
        recipients.forEach(this::setRecipientPlayer);
        return this;
    }

    @Override
    public ResponseImpl setRecipientPlayer(Player player) {
        Objects.requireNonNull(player, "player");
        requireLogicalMode();
        Session logical = AuthenticatedCommandScope.forPlayer(player).map(Binding::session)
                .orElseGet(() -> player.getSession().orElse(null));
        if (logical == null) {
            if (!unassociatedAddresses.containsKey(player)) {
                Address address = new Address(player, null, null);
                unassociatedAddresses.put(player, address);
                addresses.add(address);
            }
        } else {
            addressSession(player, logical);
        }
        if (players == null) {
            players = new ArrayList<>();
        }
        if (!containsIdentity(players, player)) {
            players.add(player);
        }
        return this;
    }

    @Override
    public Collection<Session> getRecipientSessions() {
        return addresses.stream().map(Address::logical).filter(Objects::nonNull).toList();
    }

    @Override
    public ResponseImpl setRecipientSession(Session session) {
        Objects.requireNonNull(session, "session");
        requireLogicalMode();
        addressSession(null, session);
        return this;
    }

    @Override
    public ResponseImpl setRecipientSessions(Collection<Session> sessions) {
        sessions.forEach(this::setRecipientSession);
        return this;
    }

    private void requireLogicalMode() {
        if (!explicitConnections.isEmpty()) {
            throw new IllegalStateException("Logical and explicit physical recipients cannot be mixed");
        }
    }

    private void addressSession(Player player, Session session) {
        if (logicalAddresses.containsKey(session)) {
            return;
        }
        Binding owner = AuthenticatedCommandScope.forSession(session).orElseGet(
                () -> ServerImpl.getInstance().getSessionManager().capture(session).orElse(null));
        Address address = new Address(player, session, owner);
        logicalAddresses.put(session, address);
        addresses.add(address);
    }

    @Override
    public ResponseImpl setRecipientConnections(Collection<Connection> connections) {
        connections.forEach(this::setRecipientConnection);
        return this;
    }

    @Override
    public ResponseImpl setRecipientConnection(Connection connection) {
        Objects.requireNonNull(connection, "connection");
        if (!addresses.isEmpty()) {
            throw new IllegalStateException("Logical and explicit physical recipients cannot be mixed");
        }
        if (!containsIdentity(explicitConnections, connection)) {
            explicitConnections.add(connection);
            checksAndAddsConnection(connection, false);
        }
        return this;
    }

    @Override
    public ResponseImpl prioritizedUdp() {
        prioritizedUdp = true;
        return this;
    }

    @Override
    public ResponseImpl onlyUdp() {
        onlyUdp = true;
        return this;
    }

    @Override
    public ResponseImpl encrypted() {
        encrypted = true;
        return this;
    }

    @Override
    public boolean needsEncrypted() {
        return encrypted;
    }

    @Override
    public void write() {
        ServerImpl.getInstance().write(this, false);
    }

    @Override
    public void writeThenClose() {
        Server server = ServerImpl.getInstance();
        prepareRecipients(server, true);
        markRecipientsForCloseAfterPendingWrite(socketSessions);
        markRecipientsForCloseAfterPendingWrite(webSocketSessions);
        try {
            server.write(this, true);
        } catch (RuntimeException | Error failure) {
            closeAfterFailedFinalWrite(socketSessions, failure);
            closeAfterFailedFinalWrite(webSocketSessions, failure);
            throw failure;
        }
    }

    /**
     * Prepares dispatch from the frozen address list. Called by the runtime before the network
     * writer sees the response. Repetition never accumulates physical recipients or redirects a
     * previously addressed logical response to a newer connection. No packets are sent here.
     *
     * @param server the runtime providing the logical and physical indexes
     * @param markedAsLast whether only explicitly addressed reliable connections are allowed
     * @throws IllegalStateException if a final write contains logical or UDP-only targets
     * @since 2.0.0
     */
    public void prepareRecipients(Server server, boolean markedAsLast) {
        if (markedAsLast && (!addresses.isEmpty() || onlyUdp)) {
            throw new IllegalStateException("Final writes require explicit reliable connection recipients");
        }
        socketSessions = null;
        datagramSessions = null;
        webSocketSessions = null;
        nonSessionPlayers = null;
        players = addresses.isEmpty() ? null : new ArrayList<>();
        resolvedOwners.clear();
        preparedOffline.clear();
        preparedManager = null;
        if (addresses.isEmpty()) {
            for (Connection connection : explicitConnections) {
                checksAndAddsConnection(connection, markedAsLast);
            }
            return;
        }
        SessionManager manager = server.getSessionManager();
        preparedManager = manager;
        for (Address address : addresses) {
            Session logical = address.logical();
            if (logical == null) {
                Player player = address.player();
                if (!onlyUdp && player.getSession().isEmpty() && player.getConnection().isEmpty()) {
                    addUnconnectedPlayer(player, address);
                }
                continue;
            }
            if (!manager.isRetained(logical)) {
                continue;
            }
            String identity = logical.playerId().orElse(null);
            Player player = identity == null ? null : server.getPlayerManager().getPlayerByIdentity(identity);
            if (player == null || player.getSession().orElse(null) != logical
                    || (address.player() != null && address.player() != player)) {
                continue;
            }
            if (address.owner() == null) {
                // Offline targets never follow an intervening reconnect. Server-side notification
                // remains available only while the same player is still detached.
                if (!onlyUdp && manager.capture(logical).isEmpty() && player.getConnection().isEmpty()) {
                    addUnconnectedPlayer(player, address);
                }
                continue;
            }
            Connection connection = manager.resolve(player, address.owner(), server.getConnectionManager())
                    .orElse(null);
            if (connection != null && !resolvedOwners.containsKey(connection)
                    && checksAndAddsConnection(connection, false)) {
                players.add(player);
                resolvedOwners.put(connection, new Resolved(player, address.owner(), manager));
            }
        }
    }

    private static boolean isStillDetached(Player player, Session logical, SessionManager manager) {
        if (player.getConnection().isPresent() || player.getSession().orElse(null) != logical) {
            return false;
        }
        return logical == null || (manager.isRetained(logical) && manager.capture(logical).isEmpty());
    }

    private void addUnconnectedPlayer(Player player, Address address) {
        if (nonSessionPlayers == null) {
            nonSessionPlayers = new ArrayList<>();
        }
        if (!containsIdentity(nonSessionPlayers, player)) {
            nonSessionPlayers.add(player);
            preparedOffline.put(player, address);
        }
    }

    private static <T> boolean containsIdentity(Collection<T> values, T candidate) {
        return values.stream().anyMatch(value -> value == candidate);
    }

    private Collection<Connection> currentConnections(Collection<Connection> connections) {
        if (connections == null || resolvedOwners.isEmpty()) {
            return connections;
        }
        // Recheck the frozen owner after outbound event callbacks and immediately before the
        // network selects recipients. Never resolve a newer physical connection in this path.
        List<Connection> current = new ArrayList<>(connections.size());
        for (Connection connection : connections) {
            Resolved resolved = resolvedOwners.get(connection);
            if (resolved != null && resolved.manager().isCurrent(resolved.player(), connection, resolved.owner())) {
                current.add(connection);
            }
        }
        return current.isEmpty() ? null : current;
    }

    private boolean checksAndAddsConnection(Connection connection, boolean markedAsLast) {
        if (connection.isTcp()) {
            if (!markedAsLast && (prioritizedUdp || onlyUdp) && connection.containsUdp()) {
                if (datagramSessions == null) {
                    datagramSessions = new ArrayList<>();
                }
                datagramSessions.add(connection);
                return true;
            }
            if (onlyUdp) {
                return false;
            }
            if (socketSessions == null) {
                socketSessions = new ArrayList<>();
            }
            socketSessions.add(connection);
            return true;
        }
        if (connection.isWebSocket() && !onlyUdp) {
            if (webSocketSessions == null) {
                webSocketSessions = new ArrayList<>();
            }
            webSocketSessions.add(connection);
            return true;
        }
        return false;
    }

    private void closeAfterFailedFinalWrite(Collection<Connection> connections, Throwable failure) {
        if (connections == null) {
            return;
        }
        for (Connection connection : connections) {
            try {
                if (connection.isActivated()) {
                    connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
                }
            } catch (IOException | RuntimeException closeFailure) {
                if (closeFailure != failure) {
                    failure.addSuppressed(closeFailure);
                }
            }
        }
    }

    private void markRecipientsForCloseAfterPendingWrite(Collection<Connection> connections) {
        if (connections != null) {
            connections.forEach(connection -> ConnectionContext.require(connection).markCloseAfterPendingWrite());
        }
    }

    @Override
    public String toString() {
        return "Response{" + "contentType=" + (content == null ? null : content.getClass().getName())
                + ", logicalTargets=" + addresses.size() + ", explicitConnections=" + explicitConnections.size()
                + ", deliveryOptions=" + deliveryOptions + ", prioritizedUdp=" + prioritizedUdp
                + ", onlyUdp=" + onlyUdp + ", encrypted=" + encrypted + '}';
    }
}
