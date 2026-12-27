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

package com.tenio.core.transport.staging;

import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.protocol.ReliablePacketWriter;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;

/**
 * Staging-only association of application-approved identities with physical connections.
 * No authentication or identity extraction from network input is performed here.
 *
 * @since 2.0.0
 */
public final class StagedPlayerDirectory {
    private final Object lock = new Object();
    private final PlayerIncarnationRegistry logical = new PlayerIncarnationRegistry();
    private final Map<ConnectionId, Attachment> attached = new HashMap<>();
    private final Map<Long, Attachment> byPhysicalId = new HashMap<>();
    private final LinkedHashSet<String> dormant = new LinkedHashSet<>();
    private final int maxIdentities;
    private int activeIdentities;
    private long evictedIdentities;
    private long deniedAssociations;
    private long nextPhysicalId;

    /** Creates a staging directory with the default retention bound. */
    public StagedPlayerDirectory() {
        this(1024);
    }

    /**
     * Creates a bounded directory for logical player attachments.
     *
     * @param maxIdentities maximum combined active and dormant logical identities
     */
    public StagedPlayerDirectory(int maxIdentities) {
        if (maxIdentities < 1) {
            throw new IllegalArgumentException("Positive staging identity capacity is required");
        }
        this.maxIdentities = maxIdentities;
    }

    /**
     * Reports aggregate retention state, with no logical or physical identifiers.
     *
     * @return aggregate retention state, with no logical or physical identifiers
     */
    public IdentitySnapshot identitySnapshot() {
        synchronized (lock) {
            return new IdentitySnapshot(activeIdentities, dormant.size(), evictedIdentities,
                    deniedAssociations);
        }
    }

    /**
     * Staging logical-state counters, scoped to one directory.
     *
     * @param active number of active entries or routes
     * @param dormant retained identities without an active attachment
     * @param evicted dormant identities removed to make capacity available
     * @param denied identity associations denied by capacity
     */
    public record IdentitySnapshot(int active, int dormant, long evicted, long denied) { }

    /**
     * Registers a distinct physical connection. The writer must never be rebound.
     *
     * @param connectionId provider-issued physical connection identity
     * @param writer writer for only that physical connection
     * @return the handle that owns retirement and any later identity association
     */
    public Attachment attach(ConnectionId connectionId, ReliablePacketWriter writer) {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(writer, "writer");
        synchronized (lock) {
            if (attached.containsKey(connectionId)) {
                throw new IllegalStateException("Staged connection is already attached");
            }
            nextPhysicalId = Math.incrementExact(nextPhysicalId);
            var attachment = new Attachment(connectionId, nextPhysicalId, writer);
            attached.put(connectionId, attachment);
            byPhysicalId.put(nextPhysicalId, attachment);
            return attachment;
        }
    }

    /**
     * Returns an immutable description of the current owner.
     *
     * @param approvedPlayerId canonical application-approved identity
     * @return current attached ownership, if any
     */
    public Optional<Owner> owner(String approvedPlayerId) {
        String key = requireIdentity(approvedPlayerId);
        synchronized (lock) {
            return logical.currentBinding(key).flatMap(binding ->
                    Optional.ofNullable(byPhysicalId.get(binding.physicalConnectionId()))
                            .map(attachment -> ownerOf(attachment, binding)));
        }
    }

    /**
     * Removes dormant logical state. It cannot remove a currently attached owner.
     *
     * @param approvedPlayerId canonical application-approved identity
     * @return whether the dormant state was removed
     */
    public boolean forget(String approvedPlayerId) {
        synchronized (lock) {
            String key = requireIdentity(approvedPlayerId);
            if (!dormant.contains(key) || !logical.close(key)) {
                return false;
            }
            dormant.remove(key);
            return true;
        }
    }

    /**
     * Reports number of attached physical connections, including unassociated connections.
     *
     * @return number of attached physical connections, including unassociated connections
     */
    public int attachmentCount() {
        synchronized (lock) {
            return attached.size();
        }
    }

    private static String requireIdentity(String identity) {
        String normalized = Objects.requireNonNull(identity, "approvedPlayerId").trim();
        if (normalized.isEmpty() || normalized.length() > 256) {
            throw new IllegalArgumentException("Approved staging identity must be 1–256 characters");
        }
        return normalized;
    }

    private PlayerIncarnationRegistry.Binding bindBounded(String key, long physicalId) {
        boolean replacing = logical.currentBinding(key).isPresent();
        boolean resuming = dormant.contains(key);
        if (!replacing && !resuming && activeIdentities + dormant.size() >= maxIdentities) {
            if (dormant.isEmpty()) {
                deniedAssociations++;
                throw new RejectedExecutionException("Staged player identity capacity exceeded");
            }
            String oldest = dormant.getFirst();
            if (!logical.close(oldest)) {
                throw new IllegalStateException("Dormant staging identity could not be retired");
            }
            dormant.removeFirst();
            evictedIdentities++;
        }
        var next = logical.bind(key, physicalId);
        if (!replacing) {
            activeIdentities++;
        }
        if (resuming) {
            dormant.remove(key);
        }
        return next;
    }

    private static Owner ownerOf(Attachment attachment, PlayerIncarnationRegistry.Binding binding) {
        return new Owner(attachment.connectionId, binding.generation(), binding.incarnation().id());
    }

    /**
     * Immutable ownership description; no credentials or application objects are exported.
     *
     * @param connectionId exact physical connection identifier
     * @param generation positive generation fencing a registration or connection binding
     * @param incarnationId stable connection identifier
     */
    public record Owner(ConnectionId connectionId, long generation, String incarnationId) { }

    /** Physical ownership handle; a retired or superseded handle never reassociates. */
    public final class Attachment implements ReliablePacketWriter {
        private final ConnectionId connectionId;
        private final long physicalId;
        private final ReliablePacketWriter writer;
        private String playerId;
        private PlayerIncarnationRegistry.Binding binding;
        private boolean closed;

        private Attachment(ConnectionId connectionId, long physicalId, ReliablePacketWriter writer) {
            this.connectionId = connectionId;
            this.physicalId = physicalId;
            this.writer = writer;
        }

        /**
         * Reports physical connection ID associated with this handle.
         *
         * @return physical connection ID associated with this handle
         */
        public ConnectionId connectionId() {
            return connectionId;
        }

        /**
         * Associates the physical connection once the caller has independently approved the identity.
         * A different freshly attached connection may supersede this association.
         *
         * @param approvedPlayerId identity provided by the application, not the network input
         * @return immutable owner description
         */
        public Owner associate(String approvedPlayerId) {
            String key = requireIdentity(approvedPlayerId);
            synchronized (lock) {
                if (closed) {
                    throw new IllegalStateException("Staged connection is retired");
                }
                if (binding != null) {
                    if (!playerId.equals(key) || !isCurrent()) {
                        throw new IllegalStateException("Staged connection cannot reassociate");
                    }
                } else {
                    binding = bindBounded(key, physicalId);
                    playerId = key;
                }
                return ownerOf(this, binding);
            }
        }

        /**
         * Submits only from the current approved ownership. A write admitted before replacement
         * can finish on the original connection; it is never redirected to the replacement.
         */
        @Override
        public CompletionStage<Void> write(ByteBuffer encodedPacket) {
            Objects.requireNonNull(encodedPacket, "encodedPacket");
            synchronized (lock) {
                if (closed || binding == null || !isCurrent()) {
                    return CompletableFuture.failedStage(
                            new IllegalStateException("Staged player ownership is not current"));
                }
            }
            // Never call a user-supplied writer under the directory's lock.
            try {
                return Objects.requireNonNull(writer.write(encodedPacket), "writer stage");
            } catch (RuntimeException failure) {
                return CompletableFuture.failedStage(failure);
            }
        }

        /**
         * Permits initial protocol input before association and stops admitting further
         * input once a previously associated connection is superseded. The application
         * must fence shared-state changes from callbacks already in flight.
         *
         * @return whether input can be handed to this physical connection's receiver
         */
        public boolean acceptsInput() {
            synchronized (lock) {
                return !closed && (binding == null || isCurrent());
            }
        }

        /**
         * Retires this exact attachment. This cannot detach a more recent owner or
         * remove dormant logical state; retention and explicit forgetting are separate.
         *
         * @return whether this was the first retirement
         */
        public boolean retire() {
            synchronized (lock) {
                if (closed) {
                    return false;
                }
                closed = true;
                attached.remove(connectionId, this);
                byPhysicalId.remove(physicalId, this);
                if (binding != null && logical.unbind(playerId, physicalId, binding.generation())) {
                    activeIdentities--;
                    dormant.add(playerId);
                }
                return true;
            }
        }

        private boolean isCurrent() {
            return logical.currentBinding(playerId)
                    .filter(current -> current.physicalConnectionId() == physicalId
                            && current.generation() == binding.generation())
                    .isPresent();
        }
    }
}
