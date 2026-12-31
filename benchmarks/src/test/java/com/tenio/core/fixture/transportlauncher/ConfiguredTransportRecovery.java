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
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.server.ServerImpl;
import java.util.Objects;
import java.util.function.Supplier;
import com.tenio.core.network.define.TransportKind;

/** Opt-in test-only recovery authority; tokens never leave the disposable loopback fixture. */
@Component(profile = "recovery-fixture")
public final class ConfiguredTransportRecovery implements RecoveryPolicy {

  /**
   * Creates the configured transport recovery fixture.
   */
  public ConfiguredTransportRecovery() {
  }
  /**
   * Fixture SCORE.
   */
  static final String SCORE = "fixture-score";
  /**
   * Fixture LOGICAL MARKER.
   */
  static final String LOGICAL_MARKER = "fixture-logical-marker";

  @Override
  public Credentials credentials(ReliableConnection connection, DataCollection message) {
    if (message instanceof ZeroMap map && "recover-resume".equals(map.getString("proof"))) {
      return new Credentials(map.getString("identity"), map.getString("token"),
          map.getInteger("cursor"));
    }
    if (message instanceof MsgPackMap map && "recover-resume".equals(map.getString("proof"))) {
      return new Credentials(map.getString("identity"), map.getString("token"),
          map.getInteger("cursor"));
    }
    return null;
  }

  @Override
  public Snapshot snapshot(Player player, long sequence) {
    var logical = ServerImpl.getInstance().getPlayerLifecycleManager()
        .find(player.getIdentity()).orElseThrow();
    return new Snapshot(sequence, DataUtility.newZeroMap()
        .putInteger("score", (Integer) player.getProperty(SCORE))
        .putString("logical", logical.attributes().get(LOGICAL_MARKER)));
  }

  @Override
  public void recover(Player player, ReliableConnection connection, Supplier<RecoveryManager.Result> capture) {
    synchronized (player) {
      resumed(player, connection, capture.get());
    }
  }

  @Override
  public void resumed(Player player, ReliableConnection connection, RecoveryManager.Result result) {
    var room = player.getCurrentRoom().orElseThrow();
    if (room.getOwner().orElseThrow() != player
        || room.getPlayerByIdentity(player.getIdentity()).orElseThrow() != player
        || room.getSnapshotParticipantCount() != 1) {
      throw new IllegalStateException("Recovery lost the retained Player's room membership");
    }
    var snapshot = result.snapshot();
    var map = (ZeroMap) DataUtility.binariesToCollection(snapshot.type(), snapshot.bytes());
    var binding = ServerImpl.getInstance().getPlayerLifecycleManager()
        .currentBinding(player.getIdentity()).orElseThrow();
    if (binding.physicalConnectionId() != connection.getId()
        || PlayerOwnership.incarnationOf(player).orElseThrow() != binding.incarnation()) {
      throw new IllegalStateException("Recovery reply has no current physical owner");
    }
    String marker = map.getString("logical");
    String physical = Long.toString(binding.physicalConnectionId());
    if (!Objects.equals(marker, binding.incarnation().attributes().get(LOGICAL_MARKER))) {
      throw new IllegalStateException("Recovery snapshot lost the original connection");
    }
    DataCollection reply;
    if ((connection.getTransportKind() == TransportKind.MESSAGE)) {
      var webReply = DataUtility.newMsgMap().putString("proof", "recover-resumed")
          .putString("token", result.token()).putString("identity", player.getIdentity())
          .putString("logical", marker).putString("physical", physical);
      webReply.putInteger("score", map.getInteger("score"));
      webReply.putInteger("cursor", Math.toIntExact(result.sequence()));
      reply = webReply;
    } else {
      reply = DataUtility.newZeroMap().putString("proof", "recover-resumed")
          .putString("token", result.token()).putInteger("score", map.getInteger("score"))
          .putInteger("cursor", Math.toIntExact(result.sequence()))
          .putString("identity", player.getIdentity()).putString("logical", marker)
          .putString("physical", physical);
    }
    ServerImpl.getInstance().write(ResponseImpl.newInstance()
        .setContent(reply).setRecipientConnection(connection), false);
  }
}
