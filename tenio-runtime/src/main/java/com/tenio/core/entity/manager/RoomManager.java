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

package com.tenio.core.entity.manager;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.result.RoomCreatedResult;
import com.tenio.core.entity.discovery.RoomDirectory;
import com.tenio.core.entity.discovery.implement.DefaultRoomDirectory;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomCredentialValidatedStrategy;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomPlayerSlotGeneratedStrategy;
import com.tenio.core.entity.setting.strategy.RoomCredentialValidatedStrategy;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedRoomException;
import com.tenio.core.exception.CreatedRoomException;
import com.tenio.core.manager.AbstractManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * All supported APIs for the room management.
 */
public final class RoomManager extends AbstractManager {

    /**
     * Default maximum number of rooms.
     */
    public static final int DEFAULT_MAX_ROOMS = 100;

    private final Map<Long, Room> rooms;
    private final Object roomsLock;
    private final Set<Long> roomsBeingConfigured;
    private final Set<Long> roomsBeingRemoved;
    private final Set<Player> joiningPlayers;
    private final Map<Long, Integer> pendingJoins;
    private volatile RoomDirectory directory;
    private volatile List<Room> snapshotRoomsList;
    private volatile int snapshotRoomCount;
    private volatile int maxRooms;

    /**
     * Retrieves a new room manager instance.
     *
     * @param eventManager the instance of {@link EventManager}
     */
    public RoomManager(EventManager eventManager) {
        super(eventManager);
        this.roomsBeingConfigured = new HashSet<>();
        this.roomsBeingRemoved = new HashSet<>();
        this.joiningPlayers = Collections.newSetFromMap(new IdentityHashMap<>());
        this.pendingJoins = new HashMap<>();
        rooms = new HashMap<>();
        roomsLock = new Object();
        snapshotRoomsList = new ArrayList<>();
        maxRooms = DEFAULT_MAX_ROOMS;
    }


    /**
     * Adds a new room to the server.
     *
     * @param room an instance of {@link Room}
     * @throws AddedDuplicatedRoomException when a room is already available on the server, but it
     *                                      is mentioned again
     */
    public void addRoom(Room room) {
        long roomId = room.getId();
        synchronized (roomsLock) {
            checkRoomAvailable(room, roomId);
            publishRoom(room, roomId);
        }
    }

    /**
     * Adds a new room to the server.
     *
     * @param room        an instance of {@link Room}
     * @param roomSetting all settings created by a {@link InitialRoomSetting} builder
     * @param player      a {@link Player} as the room's owner
     * @throws AddedDuplicatedRoomException when a room is already available on the server, but it
     *                                      is mentioned again
     * @since 0.5.0
     */
    public void addRoomWithOwner(Room room, InitialRoomSetting roomSetting, Player player) {
        long roomId = room.getId();
        synchronized (roomsLock) {
            checkRoomAvailable(room, roomId);
            roomsBeingConfigured.add(roomId);
        }

        // Custom room methods and strategies run outside the registry lock.
        boolean configured = false;
        try {
            configureRoom(room, roomSetting, player);
            configured = true;
        } finally {
            synchronized (roomsLock) {
                roomsBeingConfigured.remove(roomId);
                if (configured) {
                    publishRoom(room, roomId);
                }
            }
        }
    }

    /**
     * Creates a new room with an owner and adds it to the server.
     *
     * @param roomSetting all settings created by a {@link InitialRoomSetting} builder
     * @param player      a {@link Player} as the room's owner
     * @return an instance of {@link Room}
     * @throws IllegalArgumentException when an invalid setting builder is set
     * @throws CreatedRoomException     when it fails to create a new room
     */
    public Room createRoomWithOwner(InitialRoomSetting roomSetting, Player player) {
        Room room = new DefaultRoom();
        addRoomWithOwner(room, roomSetting, player);
        return room;
    }

    private void checkRoomAvailable(Room room, long roomId) {
        if (rooms.containsKey(roomId) || roomsBeingConfigured.contains(roomId)) {
            throw new AddedDuplicatedRoomException(room);
        }
        if (rooms.size() + roomsBeingConfigured.size() >= maxRooms) {
            throw new CreatedRoomException(
                    String.format("Unable to create new room, reached limited the maximum room number: %d", maxRooms),
                    RoomCreatedResult.REACHED_MAX_ROOMS);
        }
    }

    private void publishRoom(Room room, long roomId) {
        rooms.put(roomId, room);
        snapshotRoomsList = rooms.values().stream().toList();
        snapshotRoomCount = rooms.size();
    }

    private void configureRoom(Room room, InitialRoomSetting roomSetting, Player player) {
        var slotStrategy = roomSetting.getRoomPlayerSlotGeneratedStrategy();
        room.configurePlayerSlotGeneratedStrategy(
                slotStrategy == null ? new DefaultRoomPlayerSlotGeneratedStrategy() : slotStrategy);
        var credentialStrategy = roomSetting.getRoomCredentialValidatedStrategy();
        room.configureRoomCredentialValidatedStrategy(
                credentialStrategy == null ? new DefaultRoomCredentialValidatedStrategy() : credentialStrategy);
        room.setRoomRemoveMode(roomSetting.getRoomRemoveMode());
        room.setName(roomSetting.getName());
        room.setPassword(roomSetting.getPassword());
        room.setActivated(roomSetting.isActivated());
        room.setCapacity(roomSetting.getMaxParticipants(), roomSetting.getMaxSpectators());
        room.setOwner(player);
        if (roomSetting.getProperties() != null) {
            roomSetting.getProperties().forEach(room::setProperty);
        }
    }

    /**
     * Determines whether a room is in the management list by looking for its unique ID.
     *
     * @param roomId the {@code long} value of room's ID
     * @return {@code true} if the searching room is available, otherwise returns {@code false}
     */
    public boolean containsRoomId(long roomId) {
        synchronized (roomsLock) {
            return rooms.containsKey(roomId);
        }
    }

    /**
     * Determines whether a room is in the management list by looking for its name.
     * This method works on a snapshot so will not guarantee the lastest state of the room list.
     *
     * @param roomName the {@link String} value room's name
     * @return {@code true} if the searching room is available, otherwise returns {@code false}
     * @since 0.7.3
     */
    public boolean containsSnapshotRoomName(String roomName) {
        return snapshotRoomsList.stream().anyMatch(room -> room.getName().equals(roomName));
    }

    /**
     * Retrieves a room instance by looking for its unique ID.
     *
     * @param roomId the {@code long} value of room's ID
     * @return an instance of {@link Room} if present, otherwise {@code null}
     */
    public Room getRoomById(long roomId) {
        synchronized (roomsLock) {
            return rooms.get(roomId);
        }
    }

    /**
     * Retrieves the most recent rooms in the management list by searching with the room's name.
     *
     * @param roomName the room's name that is in inquiring
     * @return a most recent up-to-date list of all {@link Room}s sharing the same name in the management list
     * @see List
     * @since 0.7.3
     */
    public List<Room> getSnapshotRoomsListByName(String roomName) {
        return snapshotRoomsList.stream().filter(room -> room.getName().equals(roomName))
                .collect(Collectors.toList());
    }

    /**
     * Ensures the calculation on the room list is thread-safe.
     *
     * @param onComputed a {@link Consumer} to handle the logic
     * @since 0.6.6
     */
    public void computeRooms(Consumer<Iterator<Room>> onComputed) {
        List<Room> roomsSnapshot;
        synchronized (roomsLock) {
            roomsSnapshot = new ArrayList<>(rooms.values());
        }
        onComputed.accept(roomsSnapshot.iterator());
    }

    /**
     * Retrieves the most recent rooms in the room management list.
     *
     * @return a most recent up-to-date list of all {@link Room}s in the management list
     * @see List
     * @since 0.7.3
     */
    public List<Room> getSnapshotRoomsList() {
        return snapshotRoomsList;
    }

    /**
     * Retrieves the current rooms in the room management list.
     * This method is costly, use with caution.
     *
     * @return a current up-to-date list of all {@link Room}s in the management list
     * @see List
     * @since 0.7.3
     */
    public List<Room> getRoomsList() {
        synchronized (roomsLock) {
            snapshotRoomsList = rooms.values().stream().toList();
            return getSnapshotRoomsList();
        }
    }

    /**
     * Removes a room from the management list.
     *
     * @param roomId the unique {@code long} room's ID
     */
    public void removeRoomById(long roomId) {
        synchronized (roomsLock) {
            if (!roomsBeingRemoved.contains(roomId) && !pendingJoins.containsKey(roomId)) {
                removePublishedRoom(roomId);
            }
        }
    }

    /**
     * Reserves a join against the exact published room and Player.
     *
     * @param room target room
     * @param player joining player
     * @return whether the caller acquired the join reservation
     */
    public boolean beginJoin(Room room, Player player) {
        long id = room.getId();
        synchronized (roomsLock) {
            if (rooms.get(id) != room || roomsBeingRemoved.contains(id) || !joiningPlayers.add(player)) {
                return false;
            }
            pendingJoins.merge(id, 1, Integer::sum);
            return true;
        }
    }

    /**
     * Releases a reservation previously acquired by the caller.
     *
     * @param room target room
     * @param player joining player
     */
    public void finishJoin(Room room, Player player) {
        long id = room.getId();
        synchronized (roomsLock) {
            joiningPlayers.remove(player);
            pendingJoins.computeIfPresent(id, (ignored, count) -> count == 1 ? null : count - 1);
        }
    }

    /**
     * Reserves retirement of the exact registered room before callbacks run.
     *
     * @param room expected registered room
     * @return whether the caller acquired the retirement reservation
     */
    public boolean beginRemoval(Room room) {
        long id = room.getId();
        synchronized (roomsLock) {
            return rooms.get(id) == room && !pendingJoins.containsKey(id) && roomsBeingRemoved.add(id);
        }
    }

    /**
     * Releases an abandoned retirement reservation, keeping the room published.
     *
     * @param room expected registered room
     */
    public void cancelRemoval(Room room) {
        long id = room.getId();
        synchronized (roomsLock) {
            if (rooms.get(id) == room) {
                roomsBeingRemoved.remove(id);
            }
        }
    }

    /**
     * Retires the reserved room and releases its ID for subsequent registration.
     *
     * @param room expected registered room
     */
    public void finishRemoval(Room room) {
        long id = room.getId();
        synchronized (roomsLock) {
            if (rooms.get(id) == room && roomsBeingRemoved.remove(id)) {
                removePublishedRoom(id);
            }
        }
    }

    private void removePublishedRoom(long id) {
        rooms.remove(id);
        snapshotRoomsList = rooms.values().stream().toList();
        snapshotRoomCount = rooms.size();
        if (directory != null) {
            directory.remove(id);
        }
    }

    /**
     * Updates a room's name.
     *
     * @param room     the updating {@link Room}
     * @param roomName new {@link String} value of room's name
     * @throws IllegalArgumentException when invalid name is set
     * @see RoomCredentialValidatedStrategy
     */
    public void changeRoomName(Room room, String roomName) {
        room.setName(roomName);
        refreshDiscovery(room);
    }

    /**
     * Updates a room's password.
     *
     * @param room         the updating {@link Room}
     * @param roomPassword new {@link String} value of room's password
     * @throws IllegalArgumentException when invalid password is set
     * @see RoomCredentialValidatedStrategy
     */
    public void changeRoomPassword(Room room, String roomPassword) {
        room.setPassword(roomPassword);
    }

    /**
     * Updates a room's capacity.
     *
     * @param room            the updating {@link Room}
     * @param maxParticipants the maximum number of participants allows in the room
     *                        ({@code integer} value)
     * @param maxSpectators   the maximum number of spectators allows in the room
     *                        ({@code integer} value)
     * @throws IllegalArgumentException when invalid value is set
     */
    public void changeRoomCapacity(Room room, int maxParticipants, int maxSpectators) {
        room.changeCapacity(maxParticipants, maxSpectators);
        refreshDiscovery(room);
    }

    /**
     * Fetches the most recent number of rooms in the management list.
     *
     * @return the most recent number of rooms ({@code integer} value)
     * @since 0.7.3
     */
    public int getSnapshotRoomCount() {
        return snapshotRoomCount;
    }

    /**
     * Fetches the current number of rooms in the management list.
     * This method is costly, use with caution.
     *
     * @return the current number of rooms ({@code integer} value)
     * @since 0.7.3
     */
    public int getRoomCount() {
        synchronized (roomsLock) {
            snapshotRoomCount = rooms.size();
            return getSnapshotRoomCount();
        }
    }

    /**
     * Sets the maximum number of room on the server.
     *
     * @param maxRooms the maximum number of rooms ({@code integer} value)
     */
    public void configureMaxRooms(int maxRooms) {
        this.maxRooms = maxRooms;
    }

    /**
     * Enables an explicitly published public room directory before accepting application requests.
     *
     * @param fields               public application attribute allowlist
     * @param maximumRooms         published room bound
     * @param maximumSubscriptions total subscription bound
     * @return the newly enabled directory
     */
    public RoomDirectory enableDiscovery(Set<String> fields, int maximumRooms, int maximumSubscriptions) {
        synchronized (roomsLock) {
            if (directory != null) {
                throw new IllegalStateException("Room discovery already enabled");
            }
            directory = new DefaultRoomDirectory(fields, maximumRooms, maximumSubscriptions);
            return directory;
        }
    }

    /**
     * Gets the configured room directory.
     *
     * @return enabled directory, or null when discovery is disabled
     */
    public RoomDirectory getDirectory() {
        return directory;
    }


    /**
     * Creates a new room without an owner and adds it to the server.
     *
     * @param roomSetting all settings created by a {@link InitialRoomSetting} builder
     * @return an instance of {@link Room}
     * @throws IllegalArgumentException when an invalid setting builder is set
     */
    public Room createRoom(InitialRoomSetting roomSetting) throws IllegalArgumentException, CreatedRoomException {
        return createRoomWithOwner(roomSetting, null);
    }

    /**
     * Refreshes an already published room after an application mutation.
     *
     * @param room room whose discovery entry changed
     */
    public void refreshDiscovery(Room room) {
        var directory = getDirectory();
        if (directory != null) {
            directory.refresh(room);
        }
    }
}
