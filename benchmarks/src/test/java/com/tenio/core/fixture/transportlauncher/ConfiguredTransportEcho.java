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

import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.handler.event.EventConnectionEstablishedResult;
import com.tenio.core.handler.event.EventReceivedMessageFromPlayer;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.outbound.implement.RuntimeResponse;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.server.Server;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import com.tenio.core.network.define.TransportKind;

/** Responds to an actual connection request, identifying the physical Core connection route. */
@Component
public final class ConfiguredTransportEcho
    implements EventConnectionEstablishedResult<DataCollection>,
    EventReceivedMessageFromPlayer<Player, DataCollection> {

  /**
   * Latch wait seconds for this fixture.
   */
  private static final int LATCH_WAIT_SECONDS = 15;

  /**
   * Creates the configured transport echo fixture.
   */
  public ConfiguredTransportEcho() {
  }
  private static final CountDownLatch ADMISSION_RELEASE = new CountDownLatch(1);
  private static final CountDownLatch GAMEPLAY_RELEASE = new CountDownLatch(1);

  /** Releases a controlled admission callback in the disposable launcher fixture. */
  static void releaseAdmission() {
    ADMISSION_RELEASE.countDown();
  }
  /** Releases the controlled Player input callback from the fixture control loop. */
  static void releaseGameplay() {
    GAMEPLAY_RELEASE.countDown();
  }

  /**
   * Observes a bounded real-client ordering workload without sharing a second request queue.
   * @param player authenticated Player
   * @param proof unique input marker
   * @param route selected application dispatch path
   */
  static void serialGameplay(Player player, String proof, String route) {
    System.out.println("CONFIGURED_GAMEPLAY " + route + " " + proof
        + " virtual=" + Thread.currentThread().isVirtual());
    if (proof.endsWith("-first")) {
      try {
        if (!GAMEPLAY_RELEASE.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS)) {
          throw new IllegalStateException("Gameplay fixture release timed out");
        }
      } catch (InterruptedException stopped) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    Server.getInstance().write(new RuntimeResponse()
        .setContent(DataUtility.newZeroMap().putString("proof", proof).putString("dispatch", route))
        .setRecipientPlayer(player), false);
  }

  @Override
  public void onConnectionEstablishedResult(ConnectionAdmission<DataCollection> admission) {
    var result = admission.result();
    if (admission.refusal().isPresent()) {
      var refusal = admission.refusal().orElseThrow();
      var address = (InetSocketAddress) refusal.remoteAddress().orElseThrow();
      if (refusal.connectionId().isBlank() || !address.getAddress().isLoopbackAddress()
          || admission.connection().isPresent() || admission.message().isPresent()
          || result != ConnectionEstablishedResult.REACHED_MAX_CONNECTION_PER_IP) {
        throw new IllegalStateException("Invalid physical refusal evidence");
      }
      System.out.println("CONFIGURED_TRANSPORT_REFUSED provider=" + refusal.providerId()
          + " remote=" + address.getAddress().getHostAddress());
      return;
    }
    var connection = admission.connection().orElseThrow();
    var message = admission.message().orElseThrow();
    if (result.isRefused()) {
      DataCollection finalReply = null;
      if (message instanceof ZeroMap zero && "capacity-refusal-reply".equals(zero.getString("proof"))) {
        finalReply = DataUtility.newZeroMap().putString("result", result.name());
      } else if (message instanceof MsgPackMap msg && "capacity-refusal-reply".equals(msg.getString("proof"))) {
        finalReply = DataUtility.newMsgMap().putString("result", result.name());
      }
      if (finalReply != null) {
        new RuntimeResponse().setContent(finalReply).setRecipientConnection(connection).writeThenClose();
      }
      return;
    }
    String route = ManagedConnection.hasManagedStream(connection)
        ? Server.getInstance().getConnectionManager().getConnectionBinding(connection.getId())
                .orElseThrow().clientConnection().orElseThrow().providerId()
        : (connection.getTransportKind() == TransportKind.MESSAGE) ? "websocket" : "unexpected";
    DataCollection reply;
    if (message instanceof ZeroMap zero) {
      String proof = zero.getString("proof");
      if ("admission-hold".equals(proof)) {
        System.out.println("CONFIGURED_ADMISSION_HELD virtual=" + Thread.currentThread().isVirtual());
        try {
          if (!ADMISSION_RELEASE.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Admission fixture release timed out");
          }
        } catch (InterruptedException stopped) {
          Thread.currentThread().interrupt();
          return;
        }
      }
      if (proof.startsWith("custom-extension-")) {
        ConfiguredTransportExtensions.registerEntities(proof, connection);
      }
      if (proof.startsWith("udp-auth-")) {
        // A unique disposable fixture credential exercises real player/connection association.
        Server.getInstance().getApi().login(proof, connection);
        verifyInitialOwner(proof, connection);
      }
      var zeroReply = DataUtility.newZeroMap().putString("proof", proof).putString("route", route);
      zeroReply.putInteger("datagramPort",
          Server.getInstance().getApi().getDatagramPort(connection).orElse(-1));
      if (proof.startsWith("udp-auth-recovery-")) {
        var enrollment = enroll(proof, connection);
        zeroReply.putString("token", enrollment.getString("token"));
        zeroReply.putString("logical", enrollment.getString("logical"));
        zeroReply.putString("physical", enrollment.getString("physical"));
      }
      reply = zeroReply;
    } else if (message instanceof MsgPackMap msg) {
      String proof = msg.getString("proof");
      if (proof.startsWith("ws-auth-")) {
        Server.getInstance().getApi().login(proof, connection);
        verifyInitialOwner(proof, connection);
      }
      var webReply = DataUtility.newMsgMap().putString("proof", proof).putString("route", route);
      webReply.putInteger("datagramPort",
          Server.getInstance().getApi().getDatagramPort(connection).orElse(-1));
      Server.getInstance().getConnectionManager().getConnectionBinding(connection.getId())
          .flatMap(binding -> binding.clientConnection())
          .ifPresent(provider -> webReply.putString("messageProvider", provider.providerId()));
      if (proof.startsWith("ws-auth-recovery-")) {
        var enrollment = enroll(proof, connection);
        webReply.putString("token", enrollment.getString("token"));
        webReply.putString("logical", enrollment.getString("logical"));
        webReply.putString("physical", enrollment.getString("physical"));
      }
      reply = webReply;
    } else {
      throw new IllegalArgumentException("Expected a map in the launcher fixture");
    }
    Server.getInstance().write(new RuntimeResponse()
        .setContent(reply).setRecipientConnection(connection), false);
  }

  @Override
  public void onReceivedMessageFromPlayer(Player player, DataCollection message) {
    if (message instanceof MsgPackMap msg) {
      String proof = msg.getString("proof");
      var connection = player.getConnection().orElseThrow();
      if (!(connection.getTransportKind() == TransportKind.MESSAGE) || !proof.startsWith("ws-data-")) {
        throw new IllegalArgumentException("Unexpected fixture WebSocket message");
      }
      var reply = DataUtility.newMsgMap().putString("proof", proof);
      if (proof.startsWith("ws-data-recovery-")) {
        synchronized (ConfiguredTransportRecovery.RECOVERY_STATE_LOCK) {
          var mutation = mutate(player);
          reply.putInteger("score", mutation.getInteger("score"));
          reply.putInteger("cursor", mutation.getInteger("cursor"));
        }
      }
      Server.getInstance().write(new RuntimeResponse()
          .setContent(reply).setRecipientPlayer(player), false);
      return;
    }
    if (!(message instanceof ZeroMap zero)) {
      throw new IllegalArgumentException("Expected a Zero map in the UDP fixture");
    }
    String proof = zero.getString("proof");
    if (proof.startsWith("tcp-data-serial-")) {
      serialGameplay(player, proof, "event");
      return;
    }
    var connection = player.getConnection().orElseThrow();
    var reply = DataUtility.newZeroMap().putString("proof", proof);
    if (proof.startsWith("tcp-data-recovery-")) {
      synchronized (ConfiguredTransportRecovery.RECOVERY_STATE_LOCK) {
        var mutation = mutate(player);
        reply.putInteger("score", mutation.getInteger("score")).putInteger("cursor", mutation.getInteger("cursor"));
      }
    }
    var response = new RuntimeResponse().setContent(reply);
    if (proof.startsWith("udp-data-")) {
      response.route(DeliveryRoute.DATAGRAM_ONLY);
    } else if (!proof.startsWith("tcp-data-")) {
      throw new IllegalArgumentException("Unexpected fixture message");
    }
    Server.getInstance().write(response.setRecipientPlayer(player), false);
  }
  private static void verifyInitialOwner(String identity, ReliableConnection connection) {
    var server = Server.getInstance();
    var player = server.getPlayerManager().getPlayerByIdentity(identity);
    var logical = PlayerOwnership.incarnationOf(player).orElseThrow();
    var initial = server.getPlayerLifecycleManager().currentBinding(identity).orElseThrow();
    if (initial.incarnation() != logical || initial.physicalConnectionId() != connection.getId()
        || server.getPlayerLifecycleManager().find(identity).orElseThrow() != logical) {
      throw new IllegalStateException("Authenticated login has inconsistent logical ownership");
    }
  }

  private static ZeroMap enroll(String identity, ReliableConnection connection) {
    var server = Server.getInstance();
    var player = server.getPlayerManager().getPlayerByIdentity(identity);
    player.setProperty(ConfiguredTransportRecovery.SCORE, 0);
    long lastLogin = player.getLastLoggedInTime();
    Room room = server.getApi().createRoom(new InitialRoomSetting.Builder()
        .setName("Recovery fixture").setMaxParticipants(1).build(), player);
    server.getApi().joinRoom(player, room, null, Room.DEFAULT_SLOT, false);
    if (room.getPlayerByIdentity(identity).orElseThrow() != player
        || player.getCurrentRoom().orElseThrow() != room || player.getLastLoggedInTime() != lastLogin) {
      throw new IllegalStateException("Room admission changed the authenticated Player lifecycle");
    }
    var binding = server.getPlayerLifecycleManager().currentBinding(identity).orElseThrow();
    if (binding.physicalConnectionId() != connection.getId()
        || PlayerOwnership.incarnationOf(player).orElseThrow() != binding.incarnation()) {
      throw new IllegalStateException("Enrollment has no current physical owner");
    }
    String logical = binding.incarnation().id();
    return DataUtility.newZeroMap().putString("token", server.getRecoveryManager().issue(player))
        .putString("logical", logical).putString("physical", Long.toString(binding.physicalConnectionId()));
  }

  private static ZeroMap mutate(Player player) {
    int score = (Integer) player.getProperty(ConfiguredTransportRecovery.SCORE) + 1;
    player.setProperty(ConfiguredTransportRecovery.SCORE, score);
    long cursor = Server.getInstance().getRecoveryManager().record(player,
        DataUtility.newZeroMap().putInteger("score", score));
    return DataUtility.newZeroMap().putInteger("score", score)
        .putInteger("cursor", Math.toIntExact(cursor));
  }

}
