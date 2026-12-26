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

package com.tenio.core.scheduler.task;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises auto clean orphan connection task behavior through {@code testNewInstance}, {@code
 * testSetSessionManager}, {@code testLambdaBodyClosesAndRemovesOrphanSession} and related scenarios.
 */
@DisplayName("Unit Test Cases For AutoCleanOrphanSessionTask")
class AutoCleanOrphanConnectionTaskTest {

    /**
     * Creates a test instance for JUnit.
     */
    AutoCleanOrphanConnectionTaskTest() {
    }

  private ConnectionManager sessionManager;
  private AutoCleanOrphanConnectionTask task;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    sessionManager = Mockito.mock(ConnectionManager.class);
    task = new AutoCleanOrphanConnectionTask();
    task.setConnectionManager(sessionManager);
  }

  /**
   * Tests creating a new instance.
   */
  @Test
  @DisplayName("Test creating a new instance")
  void testNewInstance() {
    assertNotNull(new AutoCleanOrphanConnectionTask());
  }

  /**
   * Tests session manager setter.
   */
  @Test
  @DisplayName("Test session manager setter")
  void testSetSessionManager() {
    task.setConnectionManager(sessionManager);
    // No exception means success
  }

  /**
   * Tests lambda body: orphan session is closed and removed.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("lambda body: orphan session is closed and removed")
  void testLambdaBodyClosesAndRemovesOrphanSession() throws IOException {
    Connection orphan = Mockito.mock(ConnectionContext.class);
    Mockito.when(orphan.isOrphan()).thenReturn(true);
    Mockito.when(sessionManager.getSnapshotConnectionsList()).thenReturn(List.of(orphan));
    Mockito.when(sessionManager.getSnapshotConnectionCount()).thenReturn(1);

    task.scan();

    Mockito.verify(orphan).close(ConnectionDisconnectMode.ORPHAN, PlayerDisconnectMode.CONNECTION_LOST);
    Mockito.verify(ConnectionContext.require(orphan)).remove();
  }

  /**
   * Tests lambda body: non-orphan session is not closed.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("lambda body: non-orphan session is not closed")
  void testLambdaBodySkipsNonOrphanSession() throws IOException {
    Connection session = Mockito.mock(ConnectionContext.class);
    Mockito.when(session.isOrphan()).thenReturn(false);
    Mockito.when(sessionManager.getSnapshotConnectionsList()).thenReturn(List.of(session));
    Mockito.when(sessionManager.getSnapshotConnectionCount()).thenReturn(1);

    task.scan();

    Mockito.verify(session, Mockito.never()).close(Mockito.any(), Mockito.any());
  }

  /**
   * Tests lambda body: IOException during session.close() is caught without propagation.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("lambda body: IOException during session.close() is caught without propagation")
  void testLambdaBodyHandlesIOExceptionDuringClose() throws IOException {
    Connection orphan = Mockito.mock(ConnectionContext.class);
    Mockito.when(orphan.isOrphan()).thenReturn(true);
    Mockito.doThrow(IOException.class).when(orphan).close(Mockito.any(), Mockito.any());
    Mockito.when(sessionManager.getSnapshotConnectionsList()).thenReturn(List.of(orphan));
    Mockito.when(sessionManager.getSnapshotConnectionCount()).thenReturn(1);

    assertDoesNotThrow(() -> task.scan());
    Mockito.verify(ConnectionContext.require(orphan)).remove();
  }
}
