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

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.command.client.AuthenticatedCommandScope;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.outbound.ConnectionResponse;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.server.Server;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.Binding;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Mutable response builder. Logical targets capture an exact incarnation and ownership generation;
 * explicitly addressed connections are reserved for connection-specific protocol replies.
 * Instances are not thread-safe and must be prepared and written by their owning caller.
 *
 * @see Response
 * @since 2.0.0
 */
public final class RuntimeResponse implements Response, ConnectionResponse, OutboundDispatch {

    /**
     * Captures a response recipient together with the logical address and owning manager.
     */
    private record Address(Player player, PlayerIncarnation logical, Binding owner) {
    }

    /**
     * Carries a resolved player and current owner for dispatch validation.
     */
    private record Resolved(Player player, Binding owner, PlayerLifecycleManager manager) {
    }

    private DataCollection content;
    private Collection<Player> players;
    private Collection<Player> disconnectedPlayers;
    private Collection<ReliableConnection> reliableConnections;
    private Collection<ReliableConnection> datagramConnections;
    private final List<ReliableConnection> explicitConnections;
    private final List<Address> addresses;
    private final Map<PlayerIncarnation, Address> logicalAddresses;
    private final Map<Player, Address> unassociatedAddresses;
    private final Map<ReliableConnection, Resolved> resolvedOwners;
    private final Map<Player, Address> preparedOffline;
    private PlayerLifecycleManager preparedManager;
    private DeliveryOptions deliveryOptions;
    private DeliveryRoute deliveryRoute;
    private boolean encrypted;

    /**
     * Creates a new response instance.
     *
     */
    public RuntimeResponse() {
        this.explicitConnections = new ArrayList<>();
        this.addresses = new ArrayList<>();
        this.logicalAddresses = new IdentityHashMap<>();
        this.unassociatedAddresses = new IdentityHashMap<>();
        this.resolvedOwners = new IdentityHashMap<>();
        this.preparedOffline = new IdentityHashMap<>();
        this.deliveryRoute = DeliveryRoute.RELIABLE;
        // Construct an empty response. No network or logical ownership lookup occurs until addressing.
    }


    @Override
    public RuntimeResponse delivery(DeliveryOptions options) {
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
    public RuntimeResponse setContent(DataCollection content) {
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
            ReliableConnection connection = player.getConnection().orElse(null);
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
        if (disconnectedPlayers == null || preparedOffline.isEmpty()) {
            return disconnectedPlayers;
        }
        List<Player> detached = new ArrayList<>(disconnectedPlayers.size());
        for (Player player : disconnectedPlayers) {
            Address address = preparedOffline.get(player);
            if (address != null && isStillDetached(player, address.logical(), preparedManager)) {
                detached.add(player);
            }
        }
        return detached.isEmpty() ? null : detached;
    }

    @Override
    public Collection<ReliableConnection> getRecipientReliableConnections() {
        return currentConnections(reliableConnections);
    }

    @Override
    public Collection<ReliableConnection> getRecipientDatagramConnections() {
        return currentConnections(datagramConnections);
    }

    @Override
    public RuntimeResponse setRecipientPlayers(Collection<Player> recipients) {
        recipients.forEach(this::setRecipientPlayer);
        return this;
    }

    @Override
    public RuntimeResponse setRecipientPlayer(Player player) {
        Objects.requireNonNull(player, "player");
        requireLogicalMode();
        PlayerIncarnation logical = AuthenticatedCommandScope.forPlayer(player).map(Binding::incarnation)
                .orElseGet(() -> PlayerOwnership.incarnationOf(player).orElse(null));
        if (logical == null) {
            if (!unassociatedAddresses.containsKey(player)) {
                Address address = new Address(player, null, null);
                unassociatedAddresses.put(player, address);
                addresses.add(address);
            }
        } else {
            addressIncarnation(player, logical);
        }
        if (players == null) {
            players = new ArrayList<>();
        }
        if (!containsIdentity(players, player)) {
            players.add(player);
        }
        return this;
    }

    private void requireLogicalMode() {
        if (!explicitConnections.isEmpty()) {
            throw new IllegalStateException("Logical and explicit physical recipients cannot be mixed");
        }
    }

    private void addressIncarnation(Player player, PlayerIncarnation connection) {
        if (logicalAddresses.containsKey(connection)) {
            return;
        }
        Binding owner = AuthenticatedCommandScope.forPlayer(player).orElseGet(
                () -> Server.getInstance().getPlayerLifecycleManager().capture(connection).orElse(null));
        Address address = new Address(player, connection, owner);
        logicalAddresses.put(connection, address);
        addresses.add(address);
    }

    @Override
    public RuntimeResponse setRecipientConnections(Collection<ReliableConnection> connections) {
        connections.forEach(this::setRecipientConnection);
        return this;
    }

    @Override
    public RuntimeResponse setRecipientConnection(ReliableConnection connection) {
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
    public RuntimeResponse route(DeliveryRoute route) {
        deliveryRoute = Objects.requireNonNull(route, "route");
        return this;
    }

    @Override
    public RuntimeResponse encrypted() {
        encrypted = true;
        return this;
    }

    @Override
    public boolean needsEncrypted() {
        return encrypted;
    }

    @Override
    public void write() {
        Server.getInstance().write(this, false);
    }

    @Override
    public void writeThenClose() {
        Server server = Server.getInstance();
        prepareRecipients(server, true);
        markRecipientsForCloseAfterPendingWrite(reliableConnections);
        try {
            server.write(this, true);
        } catch (RuntimeException | Error failure) {
            closeAfterFailedFinalWrite(reliableConnections, failure);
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
     * @throws IllegalStateException if a final write contains logical or Datagram-only targets
     * @since 2.0.0
     */
    public void prepareRecipients(Server server, boolean markedAsLast) {
        if (markedAsLast && (!addresses.isEmpty() || deliveryRoute == DeliveryRoute.DATAGRAM_ONLY)) {
            throw new IllegalStateException("Final writes require explicit reliable connection recipients");
        }
        reliableConnections = null;
        datagramConnections = null;
        disconnectedPlayers = null;
        players = addresses.isEmpty() ? null : new ArrayList<>();
        resolvedOwners.clear();
        preparedOffline.clear();
        preparedManager = null;
        if (addresses.isEmpty()) {
            for (ReliableConnection connection : explicitConnections) {
                checksAndAddsConnection(connection, markedAsLast);
            }
            return;
        }
        PlayerLifecycleManager manager = server.getPlayerLifecycleManager();
        preparedManager = manager;
        for (Address address : addresses) {
            PlayerIncarnation logical = address.logical();
            if (logical == null) {
                Player player = address.player();
                if (deliveryRoute != DeliveryRoute.DATAGRAM_ONLY && PlayerOwnership.incarnationOf(player).isEmpty() && player.getConnection().isEmpty()) {
                    addUnconnectedPlayer(player, address);
                }
                continue;
            }
            if (!manager.isRetained(logical)) {
                continue;
            }
            Player player = address.player();
            if (server.getPlayerManager().getPlayerByIdentity(player.getIdentity()) != player
                    || PlayerOwnership.incarnationOf(player).orElse(null) != logical) {
                continue;
            }
            if (address.owner() == null) {
                // Offline targets never follow an intervening reconnect. Server-side notification
                // remains available only while the same player is still detached.
                if (deliveryRoute != DeliveryRoute.DATAGRAM_ONLY && manager.capture(logical).isEmpty() && player.getConnection().isEmpty()) {
                    addUnconnectedPlayer(player, address);
                }
                continue;
            }
            ReliableConnection connection = manager.resolve(player, address.owner(), server.getConnectionManager())
                    .orElse(null);
            if (connection != null && !resolvedOwners.containsKey(connection)
                    && checksAndAddsConnection(connection, false)) {
                players.add(player);
                resolvedOwners.put(connection, new Resolved(player, address.owner(), manager));
            }
        }
    }

    private static boolean isStillDetached(Player player, PlayerIncarnation logical, PlayerLifecycleManager manager) {
        if (player.getConnection().isPresent() || PlayerOwnership.incarnationOf(player).orElse(null) != logical) {
            return false;
        }
        return logical == null || (manager.isRetained(logical) && manager.capture(logical).isEmpty());
    }

    private void addUnconnectedPlayer(Player player, Address address) {
        if (disconnectedPlayers == null) {
            disconnectedPlayers = new ArrayList<>();
        }
        if (!containsIdentity(disconnectedPlayers, player)) {
            disconnectedPlayers.add(player);
            preparedOffline.put(player, address);
        }
    }

    private static <T> boolean containsIdentity(Collection<T> values, T candidate) {
        return values.stream().anyMatch(value -> value == candidate);
    }

    private Collection<ReliableConnection> currentConnections(Collection<ReliableConnection> connections) {
        if (connections == null || resolvedOwners.isEmpty()) {
            return connections;
        }
        // Recheck the frozen owner after outbound event callbacks and immediately before the
        // network selects recipients. Never resolve a newer physical connection in this path.
        List<ReliableConnection> current = new ArrayList<>(connections.size());
        for (ReliableConnection connection : connections) {
            Resolved resolved = resolvedOwners.get(connection);
            if (resolved != null && resolved.manager().isCurrent(resolved.player(), connection, resolved.owner())) {
                current.add(connection);
            }
        }
        return current.isEmpty() ? null : current;
    }

    private boolean checksAndAddsConnection(ReliableConnection connection, boolean markedAsLast) {
        if (!markedAsLast && deliveryRoute != DeliveryRoute.RELIABLE
                && connection.getDatagramConnection().filter(DatagramConnection::isAvailable).isPresent()) {
            if (datagramConnections == null) {
                datagramConnections = new ArrayList<>();
            }
            datagramConnections.add(connection);
            return true;
        }
        if (deliveryRoute != DeliveryRoute.DATAGRAM_ONLY && connection.hasReliableRoute()) {
            if (reliableConnections == null) {
                reliableConnections = new ArrayList<>();
            }
            reliableConnections.add(connection);
            return true;
        }
        return false;
    }

    private void closeAfterFailedFinalWrite(Collection<ReliableConnection> connections, Throwable failure) {
        if (connections == null) {
            return;
        }
        for (ReliableConnection connection : connections) {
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

    private void markRecipientsForCloseAfterPendingWrite(Collection<ReliableConnection> connections) {
        if (connections != null) {
            connections.forEach(connection -> ManagedConnection.require(connection).markCloseAfterPendingWrite());
        }
    }

    @Override
    public String toString() {
        return "Response{" + "contentType=" + (content == null ? null : content.getClass().getName())
                + ", logicalTargets=" + addresses.size() + ", explicitConnections=" + explicitConnections.size()
                + ", deliveryOptions=" + deliveryOptions + ", deliveryRoute=" + deliveryRoute + ", encrypted=" + encrypted + '}';
    }
}
