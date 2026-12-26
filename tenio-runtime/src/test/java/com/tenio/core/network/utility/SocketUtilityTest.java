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

package com.tenio.core.network.utility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises socket utility behavior through {@code testCloseSocketChannelAndSelectionKey}, {@code
 * testCloseSocketChannelNulls}, and related scenarios.
 */
@DisplayName("Unit Test Cases For SocketUtility")
class SocketUtilityTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketUtilityTest() {
    }

  /**
   * Tests closing socket channel and its selection key.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("Test closing socket channel and its selection key")
  void testCloseSocketChannelAndSelectionKey() throws IOException {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    when(socketChannel.isOpen()).thenReturn(true);
    when(socketChannel.socket()).thenReturn(mock(Socket.class));
    doNothing().when(socketChannel).close();
    SocketUtility.closeSocket(socketChannel, selectionKey);
    verify(selectionKey).cancel();
    verify(socketChannel).close();
  }

  /**
   * Tests close a null socket channel should not do anything.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("Close a null socket channel should not do anything")
  void testCloseSocketChannelNulls() throws IOException {
    // Should not throw
    ServerSocketChannel serverSocketChannel = null;
    SocketUtility.closeServerSocket(serverSocketChannel, null);
    SocketChannel socketChannel = null;
    SocketUtility.closeSocket(socketChannel, null);
  }

  /**
   * Tests creating a DIRECT reader buffer.
   */
  @Test
  @DisplayName("Test creating a DIRECT reader buffer")
  void testCreateReaderBuffer() {
    ByteBuffer buffer = SocketUtility.createReaderBuffer(128);
    assertNotNull(buffer);
    assertTrue(buffer.isDirect());
    assertEquals(128, buffer.capacity());
  }

  /**
   * Tests creating a DIRECT writer buffer.
   */
  @Test
  @DisplayName("Test creating a DIRECT writer buffer")
  void testCreateWriterBuffer() {
    ByteBuffer buffer = SocketUtility.createWriterBuffer(256);
    assertNotNull(buffer);
    assertTrue(buffer.isDirect());
    assertEquals(256, buffer.capacity());
  }

  /**
   * Tests close a non-null open datagram channel with selection key.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("Close a non-null open datagram channel with selection key")
  void testCloseDatagramChannelNonNull() throws IOException {
    DatagramChannel datagramChannel = mock(DatagramChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    when(datagramChannel.isOpen()).thenReturn(true);
    SocketUtility.closeDatagramChannel(datagramChannel, selectionKey);
    verify(selectionKey).cancel();
    verify(datagramChannel).close();
  }

  /**
   * Tests close null datagram channel should not throw.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("Close null datagram channel should not throw")
  void testCloseDatagramChannelNull() throws IOException {
    SocketUtility.closeDatagramChannel(null, null);
  }

  /**
   * Tests close a non-null open server socket channel with selection key.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("Close a non-null open server socket channel with selection key")
  void testCloseServerSocketNonNullOpen() throws IOException {
    ServerSocketChannel serverSocketChannel = mock(ServerSocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    when(serverSocketChannel.isOpen()).thenReturn(true);
    SocketUtility.closeServerSocket(serverSocketChannel, selectionKey);
    verify(selectionKey).cancel();
    verify(serverSocketChannel).close();
  }

  /**
   * Tests socketUtility constructor throws UnsupportedOperationException via reflection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("SocketUtility constructor throws UnsupportedOperationException via reflection")
  void testConstructorThrowsUnsupportedOperation() throws Exception {
    Constructor<SocketUtility> ctor = SocketUtility.class.getDeclaredConstructor();
    ctor.setAccessible(true);
    InvocationTargetException ex = assertThrows(InvocationTargetException.class, ctor::newInstance);
    assertTrue(ex.getCause() instanceof UnsupportedOperationException);
  }
}
