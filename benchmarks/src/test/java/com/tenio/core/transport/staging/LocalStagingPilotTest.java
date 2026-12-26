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
 * Exercises local staging pilot behavior through {@code disabledPilotDoesNotBind}, {@code
 * policyRejectsOversizedFootprints}, {@code concurrentClientChecksThenCleanRebind} and related scenarios.
 */
class LocalStagingPilotTest {

  /**
   * Creates a test instance for JUnit.
   */
  LocalStagingPilotTest() {
  }

  /**
   * Tests disabled pilot does not bind.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void disabledPilotDoesNotBind() throws Exception {
    LocalStagingPilotScenarios.disabledDoesNotOpenOrCallApplication();
  }

  /**
   * Tests policy rejects oversized footprints.
   */
  @Test
  void policyRejectsOversizedFootprints() {
    LocalStagingPilotScenarios.planRejectsOversizedEnvelope();
  }

  /**
   * Tests concurrent client checks then clean rebind.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void concurrentClientChecksThenCleanRebind() throws Exception {
    LocalStagingPilotScenarios.healthyConcurrentClientsAndRebind();
  }

  /**
   * Tests bind conflict is terminal without fallback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void bindConflictIsTerminalWithoutFallback() throws Exception {
    LocalStagingPilotScenarios.bindConflictDoesNotBecomeReady();
  }

  /**
   * Tests never started pilot cannot start after stop.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void neverStartedPilotCannotStartAfterStop() throws Exception {
    LocalStagingPilotScenarios.stopBeforeStartDoesNotBind();
  }

  /**
   * Tests start stop race does not leave A listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void startStopRaceDoesNotLeaveAListener() throws Exception {
    LocalStagingPilotScenarios.concurrentStartAndStopAlwaysTerminates();
  }

  /**
   * Tests stop observer cannot permit early restart.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopObserverCannotPermitEarlyRestart() throws Exception {
    LocalStagingPilotScenarios.observedTimeoutDoesNotPermitRestart();
  }
}
