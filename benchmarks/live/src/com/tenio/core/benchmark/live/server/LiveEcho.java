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

package com.tenio.core.benchmark.live.server;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.handler.event.EventConnectionEstablishedResult;
import com.tenio.core.handler.event.EventReceivedMessageFromPlayer;
import com.tenio.core.network.entity.outbound.implement.RuntimeResponse;
import com.tenio.core.server.Server;
import java.util.concurrent.atomic.LongAdder;

/** Minimal authenticated echo using the actual Core Player lifecycle and response path. */
@Component
public final class LiveEcho implements EventConnectionEstablishedResult<DataCollection>,
    EventReceivedMessageFromPlayer<Player, DataCollection> {

  /** Count of successful fixture logins. */
  private static final LongAdder LOGINS = new LongAdder();

  /** Count of executed Player callbacks, not merely decoded wire frames. */
  private static final LongAdder HANDLED = new LongAdder();

  /** Prefix for unique disposable Player identities. */
  private static final String AUTH_PREFIX = "load-auth-";

  /** Prefix for ordinary measured gameplay requests. */
  private static final String DATA_PREFIX = "load-data-";

  /** Name of the round-trip proof field. */
  private static final String PROOF = "proof";

  /** Creates the fixture event component. */
  public LiveEcho() {
  }

  /**
   * Reads completed fixture login count.
   *
   * @return exact number of authenticated fixture logins
   */
  public static long logins() {
    return LOGINS.sum();
  }

  /**
   * Reads the actual Player callback count.
   *
   * @return exact number of handled Player callbacks
   */
  public static long handled() {
    return HANDLED.sum();
  }

  @Override
  public void onConnectionEstablishedResult(ConnectionAdmission<DataCollection> admission) {
    if (admission.result().isRefused()) {
      return;
    }
    var connection = admission.connection().orElseThrow();
    var message = admission.message().orElseThrow();
    String identity = proof(message);
    if (!identity.startsWith(AUTH_PREFIX)) {
      throw new IllegalArgumentException("Invalid synthetic login");
    }
    var server = Server.getInstance();
    server.getApi().login(identity, connection);
    var player = server.getPlayerManager().getPlayerByIdentity(identity);
    if (player == null || player.getConnection().orElse(null) != connection) {
      throw new IllegalStateException(
        "Fixture login did not establish exact Player ownership");
    }
    LOGINS.increment();
    server.write(new RuntimeResponse().setContent(reply(message, identity))
        .setRecipientConnection(connection), false);
  }

  @Override
  public void onReceivedMessageFromPlayer(Player player, DataCollection message) {
    String value = proof(message);
    if (!value.startsWith(DATA_PREFIX)) {
      throw new IllegalArgumentException("Invalid synthetic request");
    }
    HANDLED.increment();
    Server.getInstance().write(new RuntimeResponse().setContent(reply(message, value))
        .setRecipientPlayer(player), false);
  }

  /**
   * Extracts the exact proof without normalizing contents.
   *
   * @param message decoded message
   * @return proof field
   */
  private static String proof(DataCollection message) {
    return switch (message) {
      case ZeroMap zero -> zero.getString(PROOF);
      case MsgPackMap msg -> msg.getString(PROOF);
      default -> throw new IllegalArgumentException("Expected a map");
    };
  }

  /**
   * Responds using the same codec as the input.
   *
   * @param message decoded request
   * @param value exact proof
   * @return response payload
   */
  private static DataCollection reply(DataCollection message, String value) {
    if (message instanceof ZeroMap) {
      return DataUtility.newZeroMap().putString(PROOF, value);
    }
    return DataUtility.newMsgMap().putString(PROOF, value);
  }
}

