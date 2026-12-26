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

package com.tenio.core.transport.channel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises reliable stream connection lifecycle behavior through {@code
 * staleGenerationCannotRetireReplacementRegistration}, {@code duplicateAndFailedRegistrationsLeaveNoLifecycleEntry},
 * {@code unversionedUnregisterKeepsLifecycleBookkeepingConsistent} and related scenarios.
 */
class ReliableStreamConnectionLifecycleTest {

    /**
     * Creates a test instance for JUnit.
     */
    ReliableStreamConnectionLifecycleTest() {
    }

  /**
   * Tests stale generation cannot retire replacement registration.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void staleGenerationCannotRetireReplacementRegistration() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);

    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();
    ReliableStreamConnectionLifecycle lifecycle = new ReliableStreamConnectionLifecycle(registry);
    SelectorSocketChannelReliableStream oldStream = stream(channel, key, selector, 41);
    SelectorSocketChannelReliableStream replacement = stream(channel, key, selector, 42);

    long oldGeneration = lifecycle.register(key, oldStream);
    assertTrue(lifecycle.retire(key, oldStream, oldGeneration));
    long replacementGeneration = lifecycle.register(key, replacement);

    assertTrue(replacementGeneration > oldGeneration);
    assertFalse(lifecycle.retire(key, oldStream, oldGeneration));
    assertEquals(1, lifecycle.size());
    assertEquals(1, registry.size());
    assertTrue(lifecycle.retire(key, replacement, replacementGeneration));
    assertEquals(0, lifecycle.size());
    assertEquals(0, registry.size());
  }

  /**
   * Tests duplicate and failed registrations leave no lifecycle entry.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void duplicateAndFailedRegistrationsLeaveNoLifecycleEntry() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);

    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();
    ReliableStreamConnectionLifecycle lifecycle = new ReliableStreamConnectionLifecycle(registry);
    SelectorSocketChannelReliableStream first = stream(channel, key, selector, 51);
    SelectorSocketChannelReliableStream duplicate = stream(channel, key, selector, 52);

    long generation = lifecycle.register(key, first);
    assertThrows(IllegalStateException.class, () -> lifecycle.register(key, duplicate));
    assertEquals(1, lifecycle.size());
    assertEquals(1, registry.size());
    assertTrue(lifecycle.retire(key, first, generation));
    assertEquals(0, lifecycle.size());
  }

  /**
   * Tests unversioned unregister keeps lifecycle bookkeeping consistent.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void unversionedUnregisterKeepsLifecycleBookkeepingConsistent() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);

    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();
    ReliableStreamConnectionLifecycle lifecycle = new ReliableStreamConnectionLifecycle(registry);
    SelectorSocketChannelReliableStream stream = stream(channel, key, selector, 56);
    lifecycle.register(key, stream);

    assertTrue(lifecycle.unregister(key, stream));
    assertEquals(0, lifecycle.size());
    assertEquals(0, registry.size());
  }

  /**
   * Tests registry failure does not create lifecycle entry.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void registryFailureDoesNotCreateLifecycleEntry() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);

    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();
    SelectorSocketChannelReliableStream alreadyRegistered = stream(channel, key, selector, 61);
    registry.register(key, alreadyRegistered);
    ReliableStreamConnectionLifecycle lifecycle = new ReliableStreamConnectionLifecycle(registry);

    assertThrows(IllegalStateException.class,
        () -> lifecycle.register(key, stream(channel, key, selector, 62)));
    assertEquals(0, lifecycle.size());
    assertEquals(1, registry.size());
  }


  /**
   * Tests registration handle retires only once and does not close socket.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void registrationHandleRetiresOnlyOnceAndDoesNotCloseSocket() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);

    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();
    ReliableStreamConnectionLifecycle lifecycle = new ReliableStreamConnectionLifecycle(registry);
    SelectorSocketChannelReliableStream stream = stream(channel, key, selector, 71);
    long generation = lifecycle.register(key, stream);
    ReliableStreamRegistration registration = new ReliableStreamRegistration(
        lifecycle, key, stream, generation);

    assertTrue(registration.retire());
    assertFalse(registration.retire());
    assertEquals(0, lifecycle.size());
    assertEquals(0, registry.size());
    Mockito.verify(channel, Mockito.never()).close();
  }

  private static SelectorSocketChannelReliableStream stream(SocketChannel channel,
      SelectionKey key, Selector selector, int id) {
    return new SelectorSocketChannelReliableStream(new StreamId(id), channel, key, selector);
  }
}
