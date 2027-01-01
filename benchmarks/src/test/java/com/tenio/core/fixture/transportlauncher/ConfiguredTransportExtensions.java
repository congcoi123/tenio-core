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

package com.tenio.core.fixture.transportlauncher;

import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.server.Server;

/**
 * Independent application bean that overrides address admission for an opt-in fixture profile.
 * The configured limit is intentionally stricter than the server value to distinguish the override.
 */
@Component(profile = "extension-fixture")
public final class ConfiguredTransportExtensions implements ConnectionFilter {

    private final DefaultConnectionFilter delegate;

    /** Creates the profile-scoped application filter. */
    public ConfiguredTransportExtensions() {
        this.delegate = new DefaultConnectionFilter();
    }

    @Override
    public void addBannedAddress(String addressIp) {
        delegate.addBannedAddress(addressIp);
    }

    @Override
    public void removeBannedAddress(String addressIp) {
        delegate.removeBannedAddress(addressIp);
    }

    @Override
    public String[] getBannedAddresses() {
        return delegate.getBannedAddresses();
    }

    @Override
    public ConnectionEstablishedResult validateAndAddAddress(String addressIp) {
        var result = delegate.validateAndAddAddress(addressIp);
        System.out.println("CUSTOM_FILTER_RESULT " + result);
        return result;
    }

    @Override
    public void removeAddress(String addressIp) {
        delegate.removeAddress(addressIp);
    }

    @Override
    public void configureMaxConnectionsPerIp(int maxConnections) {
        System.out.println("CUSTOM_FILTER_CONFIGURED " + maxConnections);
        delegate.configureMaxConnectionsPerIp(1);
    }

    /**
     * Registers and joins application-defined Player and Room subclasses through public operations.
     *
     * @param identity disposable visitor identity
     * @param connection authenticated physical connection
     */
    public static void registerEntities(String identity, ReliableConnection connection) {
        var api = Server.getInstance().getApi();
        Player player = new CustomPlayer(identity, connection);
        Room room = new CustomRoom();
        api.login(player);
        api.addRoom(room, new InitialRoomSetting.Builder().setName("Extension fixture")
                .setMaxParticipants(1).build(), player);
        api.joinRoom(player, room);
        if (api.getPlayerByIdentity(identity).orElseThrow() != player
                || api.getRoomById(room.getId()).orElseThrow() != room
                || room.getPlayerByIdentity(identity).orElseThrow() != player
                || player.getCurrentRoom().orElseThrow() != room
                || player.getConnection().orElseThrow() != connection) {
            throw new IllegalStateException("Custom entity registration changed object identity");
        }
        System.out.println("CUSTOM_ENTITIES_REGISTERED");
    }

    /** Application-specific Player subclass retaining the default ownership implementation. */
    public static final class CustomPlayer extends DefaultPlayer {
        /**
         * Creates a custom player on the admitted connection.
         *
         * @param identity unique visitor identity
         * @param connection admitted reliable connection
         */
        public CustomPlayer(String identity, ReliableConnection connection) {
            super(identity, connection);
        }
    }

    /** Application-specific Room subclass retaining the default membership implementation. */
    public static final class CustomRoom extends DefaultRoom {
        /** Creates an unregistered custom room. */
        public CustomRoom() {
        }
    }
}
