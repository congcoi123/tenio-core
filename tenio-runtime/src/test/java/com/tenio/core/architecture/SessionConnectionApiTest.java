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

package com.tenio.core.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.server.Server;
import com.tenio.core.server.session.PlayerLifecycleManager;
import com.tenio.core.session.internal.PlayerIncarnation;
import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Checks the new names and role boundary at the start of the 2.0 migration. */
class SessionConnectionApiTest {

  /**
   * Creates a test instance for JUnit.
   */
  SessionConnectionApiTest() {
  }

  /**
   * Tests player and connection have distinct public types.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void playerAndConnectionHaveDistinctPublicTypes() throws Exception {
    assertNotEquals(Player.class, Connection.class);
    var logical = (ParameterizedType) Player.class
        .getMethod("getIncarnationId").getGenericReturnType();
    assertThrows(NoSuchMethodException.class, () -> Player.class.getMethod("getSession"));
    assertThrows(NoSuchMethodException.class, () -> Player.class.getMethod("getIncarnation"));
    var physical = (ParameterizedType) Player.class
        .getMethod("getConnection").getGenericReturnType();
    assertEquals(String.class, logical.getActualTypeArguments()[0]);
    assertEquals(Connection.class, physical.getActualTypeArguments()[0]);
    assertEquals(ConnectionManager.class, Server.class.getMethod("getConnectionManager")
        .getReturnType());
    assertEquals(PlayerLifecycleManager.class, Server.class.getMethod("getPlayerLifecycleManager").getReturnType());
    assertThrows(NoSuchMethodException.class, () -> ConnectionManager.class.getMethod("getPlayerSession", String.class));
  }

  /**
   * Tests incarnation does not expose raw network channel types.
   */
  @Test
  void incarnationDoesNotExposeRawNetworkChannelTypes() {
    assertFalse(Arrays.stream(PlayerIncarnation.class.getMethods()).anyMatch(method ->
        networkType(method.getReturnType())
            || Arrays.stream(method.getParameterTypes()).anyMatch(SessionConnectionApiTest::networkType)));
  }

  /**
   * Tests old physical and logical type names are not compatibility aliases.
   */
  @Test
  void oldPhysicalAndLogicalTypeNamesAreNotCompatibilityAliases() {
    for (String name : new String[] {
        "com.tenio.core.api.session.Session",
        "com.tenio.core.network.entity.session.Session",
        "com.tenio.core.network.entity.session.implement.SessionImpl",
        "com.tenio.core.network.entity.session.manager.SessionManager",
        "com.tenio.core.server.session.SessionManager",
        "com.tenio.core.transport.session.PlayerSession",
        "com.tenio.core.transport.session.DefaultPlayerSession",
        "com.tenio.core.transport.session.SessionBinding"}) {
      assertThrows(ClassNotFoundException.class, () -> Class.forName(name));
    }
  }

  private static boolean networkType(Class<?> type) {
    String name = type.getName();
    return name.startsWith("java.nio.channels.") || name.startsWith("io.netty.")
        || name.startsWith("java.net.") || name.startsWith("com.tenio.core.network.");
  }
}
