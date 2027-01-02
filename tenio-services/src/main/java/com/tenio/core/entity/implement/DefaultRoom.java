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

package com.tenio.core.entity.implement;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.RoomState;
import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.define.result.PlayerJoinedRoomResult;
import com.tenio.core.entity.define.result.SwitchedPlayerRoleInRoomResult;
import com.tenio.core.entity.define.room.PlayerRoleInRoom;
import com.tenio.core.entity.setting.strategy.RoomCredentialValidatedStrategy;
import com.tenio.core.entity.setting.strategy.RoomPlayerSlotGeneratedStrategy;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.PlayerJoinedRoomException;
import com.tenio.core.exception.RemovedNonExistentPlayerException;
import com.tenio.core.exception.SwitchedPlayerRoleInRoomException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Owns local membership, roles and slots for a room. Membership changes serialize on this
 * room, and a single immutable set of list snapshots is published after each change.
 */
public class DefaultRoom implements Room {

    private static final AtomicLong ID_COUNTER = new AtomicLong(1L);

    private final long id;
    private final Map<String, Object> properties;
    private final AtomicReference<RoomState> state;
    private final Map<String, Player> members;
    private volatile String name;
    private volatile String password;
    private volatile Player owner;
    private volatile int maxParticipants;
    private volatile int maxSpectators;
    private volatile RoomRemoveMode roomRemoveMode;
    private volatile boolean activated;
    private volatile MembershipSnapshot membership;
    private RoomCredentialValidatedStrategy roomCredentialValidatedStrategy;
    private RoomPlayerSlotGeneratedStrategy roomPlayerSlotGeneratedStrategy;

    /**
     * Constructor.
     */
    public DefaultRoom() {
        this(ID_COUNTER.getAndIncrement());
    }

    /**
     * Creates a room using an externally assigned identity.
     *
     * @param assignedId nonnegative unique room identity
     * @throws IllegalArgumentException if the identity is negative
     */
    protected DefaultRoom(long assignedId) {
        this.members = new HashMap<>();
        this.membership = new MembershipSnapshot(List.of(), List.of(), List.of());
        if (assignedId < 0) {
            throw new IllegalArgumentException("Room identity must be non-negative");
        }

        id = assignedId;
        properties = new ConcurrentHashMap<>();
        state = new AtomicReference<>();
        setState(null);
        setRoomRemoveMode(RoomRemoveMode.WHEN_EMPTY);
    }


    @Override
    public long getId() {
        return id;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public void setName(String name) {
        roomCredentialValidatedStrategy.validateName(name);
        this.name = name;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public void setPassword(String password) {
        roomCredentialValidatedStrategy.validatePassword(password);
        this.password = password;
    }

    @Override
    public boolean isState(RoomState state) {
        return getState() == state;
    }

    @Override
    public RoomState getState() {
        return state.get();
    }

    @Override
    public void setState(RoomState state) {
        this.state.set(state);
    }

    @Override
    public boolean transitionState(RoomState expectedState, RoomState newState) {
        return state.compareAndSet(expectedState, newState);
    }

    @Override
    public boolean isPublic() {
        return password == null;
    }

    @Override
    public Optional<Player> getOwner() {
        return Optional.ofNullable(owner);
    }

    @Override
    public void setOwner(Player owner) {
        this.owner = owner;
    }

    @Override
    public boolean isActivated() {
        return activated;
    }

    @Override
    public void setActivated(boolean activated) {
        this.activated = activated;
    }

    @Override
    public RoomRemoveMode getRoomRemoveMode() {
        return roomRemoveMode;
    }

    @Override
    public void setRoomRemoveMode(RoomRemoveMode roomRemoveMode) {
        this.roomRemoveMode = roomRemoveMode;
    }

    @Override
    public Object getProperty(String key) {
        return properties.get(key);
    }

    @Override
    public void setProperty(String key, Object value) {
        properties.put(key, value);
    }

    @Override
    public boolean containsProperty(String key) {
        return properties.containsKey(key);
    }

    @Override
    public void removeProperty(String key) {
        properties.remove(key);
    }

    @Override
    public void clearProperties() {
        properties.clear();
    }

    @Override
    public int getSnapshotPlayerCount() {
        return membership.players().size();
    }

    @Override
    public int getSnapshotParticipantCount() {
        return getSnapshotParticipantsList().size();
    }

    @Override
    public int getSnapshotSpectatorCount() {
        return getSnapshotSpectatorsList().size();
    }

    @Override
    public synchronized boolean containsPlayerIdentity(String playerIdentity) {
        return members.containsKey(playerIdentity);
    }

    @Override
    public synchronized Optional<Player> getPlayerByIdentity(String playerIdentity) {
        return Optional.ofNullable(members.get(playerIdentity));
    }

    @Override
    public void computePlayers(Consumer<Iterator<Player>> onComputed) {
        onComputed.accept(new ArrayList<>(membership.players()).iterator());
    }

    @Override
    public List<Player> getSnapshotPlayersList() {
        return membership.players();
    }

    @Override
    public List<Player> getSnapshotParticipantsList() {
        return membership.participants();
    }

    @Override
    public List<Player> getSnapshotSpectatorsList() {
        return membership.spectators();
    }

    @Override
    public synchronized void addPlayer(Player player, String password, boolean asSpectator, int targetSlot) {
        if (this.password != null && !this.password.equals(password)) {
            throw new PlayerJoinedRoomException(
                String.format("Unable to add player: %s to room due to invalid password provided", player.getIdentity()),
                PlayerJoinedRoomResult.INVALID_CREDENTIALS);
        }

        boolean validated;
        if (asSpectator) {
            validated = getSnapshotSpectatorCount() < getMaxSpectators();
        } else {
            validated = getSnapshotParticipantCount() < getMaxParticipants();
        }

        if (!validated) {
            throw new PlayerJoinedRoomException(
                String.format("Unable to add player: %s to room, room is full with maximum participants: %d, spectators: %d",
                    player.getIdentity(), getMaxParticipants(), getMaxSpectators()),
                PlayerJoinedRoomResult.ROOM_IS_FULL);
        }

        if (members.containsKey(player.getIdentity())) {
            throw new AddedDuplicatedPlayerException(player);
        }

        int previousSlot = player.getPlayerSlotInCurrentRoom();
        PlayerRoleInRoom previousRole = player.getRoleInRoom();
        int slot = asSpectator ? NIL_SLOT : reserveParticipantSlot(player, targetSlot);
        try {
            player.setPlayerSlotInCurrentRoom(slot);
            player.setRoleInRoom(asSpectator ? PlayerRoleInRoom.SPECTATOR : PlayerRoleInRoom.PARTICIPANT);
            player.setCurrentRoom(this);
            members.put(player.getIdentity(), player);
            publishMembership();
        } catch (RuntimeException exception) {
            members.remove(player.getIdentity());
            if (!asSpectator) {
                roomPlayerSlotGeneratedStrategy.freeSlotWhenPlayerLeft(slot);
            }
            if (player.getCurrentRoom().orElse(null) == this) {
                player.setCurrentRoom(null);
            }
            player.setPlayerSlotInCurrentRoom(previousSlot);
            player.setRoleInRoom(previousRole);
            throw exception;
        }
    }

    @Override
    public synchronized void removePlayer(Player player) {
        if (members.get(player.getIdentity()) != player) {
            throw new RemovedNonExistentPlayerException(player.getIdentity());
        }
        if (player.getRoleInRoom() == PlayerRoleInRoom.PARTICIPANT) {
            roomPlayerSlotGeneratedStrategy.freeSlotWhenPlayerLeft(player.getPlayerSlotInCurrentRoom());
        }
        members.remove(player.getIdentity());
        player.setCurrentRoom(null);
        getOwner().ifPresent(owner -> {
            if (owner.getIdentity().equals(player.getIdentity())) {
                setOwner(null);
            }
        });

        publishMembership();
    }

    @Override
    public synchronized void switchParticipantToSpectator(Player player) {
        if (members.get(player.getIdentity()) != player) {
            throw new SwitchedPlayerRoleInRoomException(
                String.format("Player %s was not in room", player.getIdentity()),
                SwitchedPlayerRoleInRoomResult.PLAYER_NOT_IN_ROOM);
        }

        if (player.getRoleInRoom() == PlayerRoleInRoom.SPECTATOR) {
            return;
        }
        if (getSnapshotSpectatorCount() >= getMaxSpectators()) {
            throw new SwitchedPlayerRoleInRoomException("All spectator slots were already taken",
                SwitchedPlayerRoleInRoomResult.TARGET_ROLE_FULL);
        }

        roomPlayerSlotGeneratedStrategy.freeSlotWhenPlayerLeft(player.getPlayerSlotInCurrentRoom());
        player.setPlayerSlotInCurrentRoom(NIL_SLOT);
        player.setRoleInRoom(PlayerRoleInRoom.SPECTATOR);

        publishMembership();
    }

    @Override
    public synchronized void switchSpectatorToParticipant(Player player, int targetSlot) {
        if (members.get(player.getIdentity()) != player) {
            throw new SwitchedPlayerRoleInRoomException(
                String.format("Player %s was not in room", player.getIdentity()),
                SwitchedPlayerRoleInRoomResult.PLAYER_NOT_IN_ROOM);
        }

        if (player.getRoleInRoom() == PlayerRoleInRoom.PARTICIPANT) {
            return;
        }
        if (getSnapshotParticipantCount() >= getMaxParticipants()) {
            throw new SwitchedPlayerRoleInRoomException("All participant slots were already taken",
                SwitchedPlayerRoleInRoomResult.TARGET_ROLE_FULL);
        }

        if (targetSlot == DEFAULT_SLOT) {
            player.setPlayerSlotInCurrentRoom(roomPlayerSlotGeneratedStrategy.getFreePlayerSlotInRoom());
            player.setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
        } else {
            try {
                roomPlayerSlotGeneratedStrategy.tryTakeSlot(targetSlot);
                player.setPlayerSlotInCurrentRoom(targetSlot);
                player.setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
            } catch (IllegalArgumentException exception) {
                throw new SwitchedPlayerRoleInRoomException(String
                    .format("Unable to set the target slot: %d for the participant: %s", targetSlot, player.getIdentity()),
                    SwitchedPlayerRoleInRoomResult.TARGET_SLOT_UNAVAILABLE);
            }
        }

        publishMembership();
    }

    private void publishMembership() {
        List<Player> players = List.copyOf(members.values());
        var participants = players.stream()
            .filter(player -> player.getRoleInRoom() == PlayerRoleInRoom.PARTICIPANT)
            .toList();
        var spectators = players.stream()
            .filter(player -> player.getRoleInRoom() == PlayerRoleInRoom.SPECTATOR)
            .toList();
        membership = new MembershipSnapshot(players, participants, spectators);
    }

    private int reserveParticipantSlot(Player player, int targetSlot) {
        if (targetSlot == DEFAULT_SLOT) {
            return roomPlayerSlotGeneratedStrategy.getFreePlayerSlotInRoom();
        }
        try {
            roomPlayerSlotGeneratedStrategy.tryTakeSlot(targetSlot);
            return targetSlot;
        } catch (IllegalArgumentException exception) {
            throw new PlayerJoinedRoomException(String
                .format("Unable to set the target slot: %d for the participant: %s", targetSlot,
                    player.getIdentity()), PlayerJoinedRoomResult.SLOT_UNAVAILABLE_IN_ROOM);
        }
    }

    @Override
    public boolean isSnapshotEmpty() {
        return membership.players().isEmpty();
    }

    @Override
    public boolean isSnapshotFull() {
        return membership.players().size() == getCapacity();
    }

    @Override
    public int getMaxParticipants() {
        return maxParticipants;
    }

    @Override
    public void setMaxParticipants(int maxParticipants) {
        this.maxParticipants = maxParticipants;
    }

    @Override
    public int getMaxSpectators() {
        return maxSpectators;
    }

    @Override
    public void setMaxSpectators(int maxSpectators) {
        this.maxSpectators = maxSpectators;
    }

    @Override
    public int getCapacity() {
        return maxParticipants + maxSpectators;
    }

    @Override
    public void setCapacity(int maxParticipants, int maxSpectators) {
        this.maxParticipants = maxParticipants;
        this.maxSpectators = maxSpectators;
    }

    @Override
    public synchronized void changeCapacity(int maxParticipants, int maxSpectators) {
        int participantCount = getSnapshotParticipantCount();
        if (maxParticipants <= participantCount) {
            throw new IllegalArgumentException(String.format(
                "Unable to assign the new max participants number: %d, "
                    + "because it's less than the current number of participants: %d",
                maxParticipants, participantCount));
        }
        int spectatorCount = getSnapshotSpectatorCount();
        if (maxSpectators <= spectatorCount) {
            throw new IllegalArgumentException(String.format(
                "Unable to assign the new max spectator number: %d, "
                    + "because it's less than the current number of spectator: %d",
                maxSpectators, spectatorCount));
        }
        this.maxParticipants = maxParticipants;
        this.maxSpectators = maxSpectators;
    }

    @Override
    public void configurePlayerSlotGeneratedStrategy(RoomPlayerSlotGeneratedStrategy roomPlayerSlotGeneratedStrategy) {
        this.roomPlayerSlotGeneratedStrategy = roomPlayerSlotGeneratedStrategy;
        roomPlayerSlotGeneratedStrategy.setRoom(this);
        roomPlayerSlotGeneratedStrategy.initialize();
    }

    @Override
    public void configureRoomCredentialValidatedStrategy(
        RoomCredentialValidatedStrategy roomCredentialValidatedStrategy) {
        this.roomCredentialValidatedStrategy = roomCredentialValidatedStrategy;
    }

    @Override
    public boolean equals(Object object) {
        return (object instanceof Room room) && (room.getId() == id);
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }

    @Override
    public String toString() {
        var currentState = state.get();
        var roomOwner = owner;
        var currentMembership = membership;
        return "DefaultRoom{" +
            "id=" + id +
            ", propertyCount=" + properties.size() +
            ", ownerIdentity=" + (roomOwner == null ? null : roomOwner.getIdentity()) +
            ", stateType=" + (currentState == null ? null : currentState.getClass().getName()) +
            ", name='" + name + '\'' +
            ", passwordProtected=" + (password != null) +
            ", participantCount=" + currentMembership.participants().size() +
            ", maxParticipants=" + maxParticipants +
            ", spectatorCount=" + currentMembership.spectators().size() +
            ", maxSpectators=" + maxSpectators +
            ", roomRemoveMode=" + roomRemoveMode +
            ", activated=" + activated +
            '}';
    }

    /**
     * Publishes the member and role lists together for readers outside the room lock.
     */
    private record MembershipSnapshot(List<Player> players, List<Player> participants,
                                      List<Player> spectators) {
    }
}
