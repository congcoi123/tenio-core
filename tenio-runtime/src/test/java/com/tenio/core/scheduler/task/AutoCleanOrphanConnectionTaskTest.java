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
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises auto clean orphan connection task behavior through {@code testNewInstance}, {@code
 * testSetConnectionManager}, {@code testLambdaBodyClosesAndRemovesOrphanConnection} and related scenarios.
 */
@DisplayName("Unit Test Cases For AutoCleanOrphanConnectionTask")
class AutoCleanOrphanConnectionTaskTest {

    /**
     * Creates a test instance for JUnit.
     */
    AutoCleanOrphanConnectionTaskTest() {
    }

  private ConnectionManager connectionManager;
  private AutoCleanOrphanConnectionTask task;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    connectionManager = Mockito.mock(ConnectionManager.class);
    task = new AutoCleanOrphanConnectionTask();
    task.setConnectionManager(connectionManager);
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
   * Tests connection manager setter.
   */
  @Test
  @DisplayName("Test connection manager setter")
  void testSetConnectionManager() {
    task.setConnectionManager(connectionManager);
    // No exception means success
  }

  /**
   * Tests lambda body: orphan connection is closed and removed.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("lambda body: orphan connection is closed and removed")
  void testLambdaBodyClosesAndRemovesOrphanConnection() throws IOException {
    ReliableConnection orphan = Mockito.mock(ManagedConnection.class);
    Mockito.when(orphan.isOrphan()).thenReturn(true);
    Mockito.when(connectionManager.getSnapshotConnectionsList()).thenReturn(List.of(orphan));
    Mockito.when(connectionManager.getSnapshotConnectionCount()).thenReturn(1);

    task.scan();

    Mockito.verify(orphan).close(ConnectionDisconnectMode.ORPHAN, PlayerDisconnectMode.CONNECTION_LOST);
    Mockito.verify(ManagedConnection.require(orphan)).remove();
  }

  /**
   * Tests lambda body: non-orphan connection is not closed.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("lambda body: non-orphan connection is not closed")
  void testLambdaBodySkipsNonOrphanConnection() throws IOException {
    ReliableConnection connection = Mockito.mock(ManagedConnection.class);
    Mockito.when(connection.isOrphan()).thenReturn(false);
    Mockito.when(connectionManager.getSnapshotConnectionsList()).thenReturn(List.of(connection));
    Mockito.when(connectionManager.getSnapshotConnectionCount()).thenReturn(1);

    task.scan();

    Mockito.verify(connection, Mockito.never()).close(Mockito.any(), Mockito.any());
  }

  /**
   * Tests lambda body: IOException during connection.close() is caught without propagation.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("lambda body: IOException during connection.close() is caught without propagation")
  void testLambdaBodyHandlesIOExceptionDuringClose() throws IOException {
    ReliableConnection orphan = Mockito.mock(ManagedConnection.class);
    Mockito.when(orphan.isOrphan()).thenReturn(true);
    Mockito.doThrow(IOException.class).when(orphan).close(Mockito.any(), Mockito.any());
    Mockito.when(connectionManager.getSnapshotConnectionsList()).thenReturn(List.of(orphan));
    Mockito.when(connectionManager.getSnapshotConnectionCount()).thenReturn(1);

    assertDoesNotThrow(() -> task.scan());
    Mockito.verify(ManagedConnection.require(orphan)).remove();
  }
}
