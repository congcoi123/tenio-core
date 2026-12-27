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

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.handler.event.EventAccessDatagramChannelRequestValidation;
import com.tenio.core.handler.event.EventAccessDatagramChannelRequestValidationResult;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.server.ServerImpl;
import java.util.Optional;

/** Verifies a real UDP access request reaches Core and rejects a nonexistent player. */
@Component
public final class ConfiguredTransportDatagram
    implements EventAccessDatagramChannelRequestValidation<DataCollection>,
    EventAccessDatagramChannelRequestValidationResult<Player> {

    /**
     * Creates the configured transport datagram fixture.
     */
    public ConfiguredTransportDatagram() {
    }

  @Override
  public Optional<Player> onAccessDatagramChannelRequestValidation(DataCollection message) {
    if (message instanceof ZeroMap map) {
      String proof = map.getString("proof");
      if (proof != null && (proof.startsWith("udp-auth-")
          || proof.startsWith("ws-auth-recovery-"))) {
        return Optional.ofNullable(
            ServerImpl.getInstance().getPlayerManager().getPlayerByIdentity(proof));
      }
    }
    return Optional.empty();
  }

  @Override
  public void onAccessDatagramChannelRequestValidationResult(Player player, int udpConv,
      AccessDatagramChannelResult result) {
    if (player == null) {
      if (udpConv != Connection.EMPTY_DATAGRAM_CONVEY_ID
          || result != AccessDatagramChannelResult.PLAYER_NOT_FOUND) {
        throw new IllegalStateException("Unexpected UDP fixture result");
      }
      System.out.println("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
      return;
    }
    // Access results use the current reliable route's format. WebSocket is never a UDP owner.
    var connection = player.getConnection().orElse(null);
    if (connection == null) {
      if (udpConv != Connection.EMPTY_DATAGRAM_CONVEY_ID
          || result != AccessDatagramChannelResult.CONNECTION_NOT_FOUND) {
        throw new IllegalStateException("Unexpected detached UDP fixture result");
      }
      return;
    }
    DataCollection response;
    if (connection.isMessage()) {
      var web = DataUtility.newMsgMap().putString("result", result.name());
      web.putInteger("convey", udpConv);
      response = web;
    } else {
      response = DataUtility.newZeroMap().putInteger("convey", udpConv)
          .putString("result", result.name());
    }
    ServerImpl.getInstance().write(ResponseImpl.newInstance().setContent(response)
        .setRecipientConnection(connection), false);
  }
}
