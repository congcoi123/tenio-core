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

package com.tenio.core.transport.staging;

import org.junit.jupiter.api.Test;

/**
 * Exercises staged drain deadline behavior through {@code rejectsInvalidLimitsBeforeBinding}, {@code
 * repeatCloseCannotExtendTheDeadline}, {@code armedSocketAllowsAnAdmittedWriteToDrain} and related scenarios.
 */
class StagedDrainDeadlineTest {

  /**
   * Creates a test instance for JUnit.
   */
  StagedDrainDeadlineTest() {
  }

  /**
   * Tests rejects invalid limits before binding.
   */
  @Test
  void rejectsInvalidLimitsBeforeBinding() {
    StagedDrainScenarios.validatesDurationBeforeBinding();
  }

  /**
   * Tests repeat close cannot extend the deadline.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void repeatCloseCannotExtendTheDeadline() throws Exception {
    StagedDrainScenarios.rawSocketDeadlineIsNotExtended();
  }

  /**
   * Tests armed socket allows an admitted write to drain.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void armedSocketAllowsAnAdmittedWriteToDrain() throws Exception {
    StagedDrainScenarios.armedSocketCanDrainAnAdmittedWrite();
  }

  /**
   * Tests stuck factory cannot hold the socket open.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stuckFactoryCannotHoldTheSocketOpen() throws Exception {
    StagedDrainScenarios.blockedFactoryDoesNotKeepSocketOpen();
  }

  /**
   * Tests stop before binding skips the queued factory.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopBeforeBindingSkipsTheQueuedFactory() throws Exception {
    StagedDrainScenarios.stoppedQueuedFactoryIsNotInvoked();
  }
}
