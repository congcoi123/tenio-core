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

package com.tenio.core.command.system;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.exception.AddedDuplicatedCommandException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises system command manager behavior through {@code testRegisterAndGetHandler}, {@code
 * testRegisterCommandNormalizesLabelToLowercase}, {@code testRegisterDuplicateLabelThrows} and related scenarios.
 */
@DisplayName("Unit Test Cases For SystemCommandManager")
class SystemCommandManagerTest {

  /**
   * Latch wait seconds for this fixture.
   */
  private static final int LATCH_WAIT_SECONDS = 2;

    /**
     * Creates a test instance for JUnit.
     */
    SystemCommandManagerTest() {
    }

  private SystemCommandManager manager;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    manager = new SystemCommandManager();
  }

  /**
   * Tests registerCommand stores handler and makes it retrievable.
   */
  @Test
  @DisplayName("registerCommand stores handler and makes it retrievable")
  void testRegisterAndGetHandler() {
    var handler = new StubCommandHandler();
    manager.registerCommand("cmd", handler);
    assertEquals(handler, manager.getHandler("cmd"));
  }

  /**
   * Tests registerCommand normalizes label to lowercase.
   */
  @Test
  @DisplayName("registerCommand normalizes label to lowercase")
  void testRegisterCommandNormalizesLabelToLowercase() {
    var handler = new StubCommandHandler();
    manager.registerCommand("CMD", handler);
    assertNotNull(manager.getHandler("cmd"));
    assertNull(manager.getHandler("CMD"));
  }

  /**
   * Tests registerCommand with duplicate label throws AddedDuplicatedCommandException.
   */
  @Test
  @DisplayName("registerCommand with duplicate label throws AddedDuplicatedCommandException")
  void testRegisterDuplicateLabelThrows() {
    manager.registerCommand("cmd", new StubCommandHandler());
    assertThrows(AddedDuplicatedCommandException.class,
        () -> manager.registerCommand("cmd", new StubCommandHandler()));
  }

  /**
   * Tests getHandler for unknown label returns null.
   */
  @Test
  @DisplayName("getHandler for unknown label returns null")
  void testGetHandlerUnknownLabelReturnsNull() {
    assertNull(manager.getHandler("unknown"));
  }

  /**
   * Tests getHandlers returns all registered handlers.
   */
  @Test
  @DisplayName("getHandlers returns all registered handlers")
  void testGetHandlersReturnsAll() {
    manager.registerCommand("cmd", new StubCommandHandler());
    assertTrue(manager.getHandlers().containsKey("cmd"));
    assertEquals(1, manager.getHandlers().size());
    assertThrows(UnsupportedOperationException.class, () -> manager.getHandlers().clear());
  }

  /**
   * Tests getHandlersAsList returns list of registered handlers.
   */
  @Test
  @DisplayName("getHandlersAsList returns list of registered handlers")
  void testGetHandlersAsList() {
    manager.registerCommand("cmd", new StubCommandHandler());
    assertEquals(1, manager.getHandlersAsList().size());
  }

  /**
   * Tests getAnnotations returns stored annotations.
   */
  @Test
  @DisplayName("getAnnotations returns stored annotations")
  void testGetAnnotationsReturnsAnnotations() {
    manager.registerCommand("cmd", new StubCommandHandler());
    assertNotNull(manager.getAnnotations().get("cmd"));
    assertEquals("a test command", manager.getAnnotations().get("cmd").description());
  }

  /**
   * Tests getAnnotationsAsList returns list of annotations.
   */
  @Test
  @DisplayName("getAnnotationsAsList returns list of annotations")
  void testGetAnnotationsAsList() {
    manager.registerCommand("cmd", new StubCommandHandler());
    assertEquals(1, manager.getAnnotationsAsList().size());
  }

  /**
   * Tests invoke with blank input does nothing.
   */
  @Test
  @DisplayName("invoke with blank input does nothing")
  void testInvokeBlankInputDoesNothing() {
    assertDoesNotThrow(() -> manager.invoke(""));
    assertDoesNotThrow(() -> manager.invoke("   "));
  }

  /**
   * Tests invoke with unknown command label does nothing.
   */
  @Test
  @DisplayName("invoke with unknown command label does nothing")
  void testInvokeUnknownCommandDoesNothing() {
    assertDoesNotThrow(() -> manager.invoke("nonexistent arg1"));
  }

  /**
   * Tests invoke with known command calls execute synchronously.
   */
  @Test
  @DisplayName("invoke with known command calls execute synchronously")
  void testInvokeKnownCommandCallsExecute() {
    var handler = new StubCommandHandler();
    manager.registerCommand("cmd", handler);
    manager.invoke("cmd arg1");
    assertTrue(handler.executed);
  }

  /**
   * Tests invoke with background command runs execute in background thread.
   *
   * @throws InterruptedException if the fixture operation fails
   */
  @Test
  @DisplayName("invoke with background command runs execute in background thread")
  void testInvokeBackgroundCommandRunsInBackground() throws InterruptedException {
    var handler = new BgCommandHandler();
    manager.registerCommand("bgcmd", handler);
    manager.invoke("bgcmd somearg");
    assertTrue(handler.latch.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
    assertTrue(handler.executed);
  }

  /**
   * Tests clear removes all handlers and annotations.
   */
  @Test
  @DisplayName("clear removes all handlers and annotations")
  void testClearEmptiesManager() {
    manager.registerCommand("cmd", new StubCommandHandler());
    manager.clear();
    assertTrue(manager.getHandlers().isEmpty());
    assertTrue(manager.getAnnotations().isEmpty());
    assertNull(manager.getHandler("cmd"));
  }
}
