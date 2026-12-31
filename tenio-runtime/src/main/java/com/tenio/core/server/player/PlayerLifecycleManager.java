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

package com.tenio.core.server.player;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.Binding;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.RecoveryBinding;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.binding.ConnectionBinding;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime authority for authenticated incarnations, separate from physical connection indexes.
 *
 * <p>Each authenticated player references the exact incarnation retained by this manager. Registry
 * generations fence stale physical owners; the player's monitor serializes publication, rebind and
 * permanent logout. This manager does not close sockets or emit application events while holding
 * that monitor.
 *
 * @since 2.0.0
 */
public final class PlayerLifecycleManager {

    private final PlayerIncarnationRegistry registry = new PlayerIncarnationRegistry();

    /**
     * Creates an empty runtime incarnation manager.
     */
    public PlayerLifecycleManager() {
        // Incarnations are created only after the application approves login.
    }

    /**
     * Opens a new authenticated incarnation and publishes its initial physical owner, if any.
     *
     * @param player the application-approved player
     * @param connection the initial physical connection, or null for a server-side player
     * @param physical the registered binding for the connection, or null without a connection
     * @return the newly published incarnation
     * @throws IllegalStateException if ownership cannot be published, or the identity already exists
     * @throws NullPointerException if the player is null
     */
    public PlayerIncarnation login(Player player, ReliableConnection connection, ConnectionBinding physical) {
        Objects.requireNonNull(player, "player");
        PlayerOwnership ownership = PlayerOwnership.require(player);
        synchronized (player) {
            if (PlayerOwnership.incarnationOf(player).isPresent() || (connection != null && !eligible(player, connection, physical))
                    || (connection == null && (physical != null || player.getConnection().isPresent()))) {
                throw new IllegalStateException("Login has no eligible initial owner or is already authenticated");
            }
            PlayerIncarnation logical = registry.open(player.getIdentity());
            boolean published = false;
            try {
                if (!ownership.compareAndSetIncarnation(null, logical)) {
                    throw new IllegalStateException("Player incarnation was already published");
                }
                if (connection != null && !attach(player, connection, physical)) {
                    throw new IllegalStateException("Login lost its physical association");
                }
                published = true;
                return logical;
            } finally {
                if (!published) {
                    registry.close(player.getIdentity(), logical);
                    ownership.compareAndSetIncarnation(logical, null);
                }
            }
        }
    }

    /**
     * Attaches a replacement connection to an already authenticated player. A closed connection
     * or a different Player incarnation cannot publish ownership.
     *
     * @param player the previously authenticated player
     * @param connection the new physical connection
     * @param physical the registered provider binding
     * @return whether the exact current logical owner was attached
     */
    public boolean attach(Player player, ReliableConnection connection, ConnectionBinding physical) {
        synchronized (player) {
            if (!eligible(player, connection, physical)) {
                return false;
            }
            PlayerIncarnation logical = PlayerOwnership.incarnationOf(player).orElse(null);
            if (logical == null) {
                return false;
            }
            Binding binding = registry.bindExisting(player.getIdentity(), logical, connection.getId()).orElse(null);
            if (binding == null) {
                return false;
            }
            boolean attached = false;
            try {
                attached = physical.associate(binding) && eligible(player, connection, physical)
                        && PlayerOwnership.incarnationOf(player).orElse(null) == logical
                        && physical.playerAssociation().orElse(null) == binding;
                return attached;
            } finally {
                if (!attached) {
                    registry.unbind(player.getIdentity(), connection.getId(), binding.generation());
                    physical.clearAssociation(binding);
                }
            }
        }
    }

    private static boolean eligible(Player player, ReliableConnection connection, ConnectionBinding physical) {
        return connection != null && physical != null && player.getConnection().orElse(null) == connection
                && Objects.equals(player.getIdentity(), connection.getName()) && connection.isActivated()
                && connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE);
    }

    /**
     * Detaches a retired connection only when the token still identifies the current physical owner.
     *
     * @param physicalConnectionId the exact retiring connection identifier
     * @param physical the registered physical binding
     * @return whether the logical owner was detached
     */
    public boolean detach(long physicalConnectionId, ConnectionBinding physical) {
        Binding token = physical.playerAssociation().orElse(null);
        if (token == null || token.physicalConnectionId() != physicalConnectionId) {
            return false;
        }
        String identity = token.incarnation().playerId().orElseThrow();
        boolean detached = registry.unbind(identity, physicalConnectionId, token.generation());
        physical.clearAssociation(token);
        return detached;
    }

    /**
     * Detaches a captured owner during explicit logout. A newer physical owner or a different
     * logical player incarnation cannot be detached by this operation.
     *
     * @param player the authenticated player
     * @param connection the captured connection being logged out
     * @return whether that exact owner was detached
     */
    public boolean detach(Player player, ReliableConnection connection) {
        synchronized (player) {
            PlayerIncarnation logical = PlayerOwnership.incarnationOf(player).orElse(null);
            return logical != null && currentBinding(player.getIdentity())
                    .filter(binding -> binding.incarnation() == logical
                            && binding.physicalConnectionId() == connection.getId())
                    .map(binding -> registry.unbind(player.getIdentity(), connection.getId(), binding.generation()))
                    .orElse(false);
        }
    }

    /**
     * Checks authoritative logical and physical ownership for an application packet.
     *
     * @param player the authenticated player
     * @param connection the connection sending the packet
     * @return whether the exact player and connection are still current
     */
    public boolean isCurrent(Player player, ReliableConnection connection) {
        PlayerIncarnation logical = PlayerOwnership.incarnationOf(player).orElse(null);
        return logical != null && player.getConnection().orElse(null) == connection
                && registry.currentBinding(player.getIdentity())
                .filter(binding -> binding.incarnation() == logical && binding.physicalConnectionId() == connection.getId())
                .isPresent();
    }

    /**
     * Captures the current physical ownership generation for an authenticated incarnation.
     * This snapshot never follows a later replacement or a new login with the same identity.
     *
     * @param incarnation the exact Player incarnation
     * @return the frozen owner token, or empty when detached or no longer retained
     * @since 2.0.0
     */
    public Optional<Binding> capture(PlayerIncarnation incarnation) {
        Objects.requireNonNull(incarnation, "incarnation");
        return incarnation.playerId().flatMap(registry::currentBinding)
                .filter(binding -> binding.incarnation() == incarnation);
    }

    /**
     * Determines whether the exact incarnation is still retained, even while detached.
     *
     * @param incarnation the Player incarnation
     * @return whether the same incarnation remains registered
     * @since 2.0.0
     */
    public boolean isRetained(PlayerIncarnation incarnation) {
        Objects.requireNonNull(incarnation, "incarnation");
        return incarnation.playerId().flatMap(registry::find).orElse(null) == incarnation;
    }

    /**
     * Checks a captured ownership token against the current authenticated physical owner.
     * An already-running handler is not interrupted; queued work can use this check at execution.
     *
     * @param player the authenticated player
     * @param connection the captured physical connection
     * @param expected the captured logical and physical generation
     * @return whether the exact generation remains eligible
     * @since 2.0.0
     */
    public boolean isCurrent(Player player, ReliableConnection connection, Binding expected) {
        return expected != null && PlayerOwnership.incarnationOf(player).orElse(null) == expected.incarnation()
                && player.getConnection().orElse(null) == connection
                && connection.getId() == expected.physicalConnectionId()
                && connection.isActivated() && connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)
                && registry.matches(expected);
    }

    /**
     * Resolves a captured token to the exact registered physical connection. The lookup never
     * selects a newer physical generation, and the returned connection is not a delivery guarantee.
     *
     * @param player the authenticated player
     * @param expected the captured ownership token
     * @param connections the physical connection index
     * @return the exact currently eligible physical connection, or empty
     * @since 2.0.0
     */
    public Optional<ReliableConnection> resolve(Player player, Binding expected, ConnectionManager connections) {
        if (expected == null || connections == null) {
            return Optional.empty();
        }
        ReliableConnection physical = connections.getConnectionById(expected.physicalConnectionId());
        if (physical == null || !isCurrent(player, physical, expected)) {
            return Optional.empty();
        }
        return connections.getConnectionBinding(expected.physicalConnectionId())
                .flatMap(ConnectionBinding::playerAssociation)
                .filter(current -> sameOwner(current, expected) && isCurrent(player, physical, expected))
                .map(ignored -> physical);
    }

    private static boolean sameOwner(Binding first, Binding second) {
        return first.incarnation() == second.incarnation() && first.generation() == second.generation()
                && first.physicalConnectionId() == second.physicalConnectionId();
    }

    /**
     * Retrieves a retained incarnation independently of physical connection presence.
     *
     * @param playerId the approved player identity
     * @return the incarnation, if retained
     */
    public Optional<PlayerIncarnation> find(String playerId) {
        return registry.find(playerId);
    }

    /**
     * Retrieves the currently published physical ownership token for a incarnation.
     *
     * @param playerId the approved player identity
     * @return the current physical binding, or empty when detached
     */
    public Optional<Binding> currentBinding(String playerId) {
        return registry.currentBinding(playerId);
    }

    /**
     * Claims recovery for the exact incarnation referenced by the authenticated player.
     *
     * @param player the authenticated player
     * @return a fenced claim token, or empty if no eligible incarnation remains
     */
    public Optional<RecoveryBinding> claimRecovery(Player player) {
        synchronized (player) {
            return PlayerOwnership.incarnationOf(player).flatMap(incarnation -> registry.claimRecovery(player.getIdentity(), incarnation));
        }
    }

    /**
     * Completes the exact recovery claim.
     *
     * @param claim the original claim token
     * @return whether the current claim was completed
     */
    public boolean finishRecovery(RecoveryBinding claim) {
        return registry.finishRecovery(claim);
    }

    /**
     * Aborts the exact recovery claim.
     *
     * @param claim the original claim token
     * @return whether the current claim was aborted
     */
    public boolean abortRecovery(RecoveryBinding claim) {
        return registry.abortRecovery(claim);
    }

    /**
     * Closes the exact detached incarnation and removes only that player's reference.
     *
     * @param player the player being permanently logged out
     * @return whether the retained incarnation was closed
     */
    public boolean close(Player player) {
        synchronized (player) {
            PlayerIncarnation logical = PlayerOwnership.incarnationOf(player).orElse(null);
            if (logical == null) {
                return false;
            }
            PlayerOwnership ownership = PlayerOwnership.require(player);
            if (!registry.close(player.getIdentity(), logical)) {
                return false;
            }
            ownership.compareAndSetIncarnation(logical, null);
            return true;
        }
    }

    /**
     * Retires remaining incarnations after physical connection and processor shutdown.
     * Clears only closed incarnation references from the final registered Player snapshot.
     * Admission and recovery must be stopped before invoking this operation.
     *
     * @param players the final registered-player snapshot
     * @since 2.0.0
     */
    public void shutdown(Iterable<Player> players) {
        Objects.requireNonNull(players, "players");
        registry.shutdown();
        for (Player player : players) {
            synchronized (player) {
                if (player instanceof PlayerOwnership ownership) {
                    var incarnation = ownership.getIncarnation().orElse(null);
                    if (incarnation != null && incarnation.state() == PlayerIncarnation.State.CLOSED) {
                        ownership.compareAndSetIncarnation(incarnation, null);
                    }
                }
            }
        }
    }
}
