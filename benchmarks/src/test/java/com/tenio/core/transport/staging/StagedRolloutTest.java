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
 * Exercises staged rollout behavior through {@code replacementHttpRequiresDistinctFixedEndpoint}, {@code
 * independentUdpAndTcpCarryConcurrentTraffic}, {@code replacementUdpRequiresAnIndependentBoundedLocalConfiguration}
 * and related scenarios.
 */
class StagedRolloutTest {
  @Test
  void replacementHttpRequiresDistinctFixedEndpoint() {
    StagedRolloutScenarios.replacementHttpRequiresDistinctFixedEndpoint();
  }

  @Test
  void independentUdpAndTcpCarryConcurrentTraffic() throws Exception {
    StagedRolloutScenarios.independentUdpAndTcpCarryConcurrentTraffic();
  }

  @Test
  void replacementUdpRequiresAnIndependentBoundedLocalConfiguration() {
    StagedRolloutScenarios.replacementUdpRequiresAnIndependentBoundedLocalConfiguration();
  }

  @Test
  void exclusiveLocalDatagramBindsAndReusesTheExactPort() throws Exception {
    StagedRolloutScenarios.exclusiveLocalDatagramBindsAndReusesTheExactPort();
  }

  @Test
  void exclusiveLocalDatagramRefusesExistingOwner() throws Exception {
    StagedRolloutScenarios.exclusiveLocalDatagramRefusesExistingOwner();
  }

  @Test
  void localDatagramDeliveryPreservesPacketAndBufferBoundaries() throws Exception {
    StagedRolloutScenarios.localDatagramDeliveryPreservesPacketAndBufferBoundaries();
  }

  @Test
  void localDatagramDeliveryRejectsUnsupportedPeersAndBuffers() throws Exception {
    StagedRolloutScenarios.localDatagramDeliveryRejectsUnsupportedPeersAndBuffers();
  }

  @Test
  void replacementSelectionOwnsOnlyTheConfiguredPort() {
    StagedRolloutScenarios.replacementSelectionOwnsOnlyTheConfiguredPort();
  }

  @Test
  void replacementRejectsNonLocalOrUnsupportedConfiguration() {
    StagedRolloutScenarios.replacementRejectsNonLocalOrUnsupportedConfiguration();
  }

  @Test
  void replacementRejectsInvalidModesAndBounds() {
    StagedRolloutScenarios.replacementRejectsInvalidModesAndBounds();
  }

  @Test
  void defaultNioOmitsLocalCompanion() {
    StagedRolloutScenarios.defaultNioOmitsLocalCompanion();
  }

  @Test
  void invalidTransportSelectionsCannotEnableAListener() {
    StagedRolloutScenarios.invalidTransportSelectionsCannotEnableAListener();
  }

  @Test
  void companionSelectionRejectsListenerConflicts() {
    StagedRolloutScenarios.companionSelectionRejectsListenerConflicts();
  }

  @Test
  void retirementWaitsForExecutorTermination() throws Exception {
    StagedRetirementScenarios.awaitExecutorEvenWhenCleanupCompletesOnItsOwnThread();
  }

  @Test
  void failedRetirementFencesReplacement() throws Exception {
    StagedRetirementScenarios.failedCleanupFencesReplacementButDrainsExecutor();
  }

  @Test
  void synchronousRetirementFailureDoesNotCancelApplication() throws Exception {
    StagedRetirementScenarios.synchronousStopFailureDoesNotCancelUnconfirmedLiveApplication();
  }

  @Test
  void stagedSettingsBoundAndExerciseLargerCapacity() throws Exception {
    StagedRolloutScenarios.stagedSettingsBoundAndExerciseLargerCapacity();
  }

  @Test
  void stagedTrafficStatisticsHaveBoundedPercentiles() {
    StagedRolloutScenarios.stagedTrafficStatisticsHaveBoundedPercentiles();
  }

  @Test
  void stagedCapacityWorkloadMeasuresTraffic() throws Exception {
    StagedRolloutScenarios.stagedCapacityWorkloadMeasuresTraffic();
  }

  @Test
  void rejectedWriteDuringCloseAwaitsPhysicalOutcome() throws Exception {
    StagedRolloutScenarios.rejectedWriteDuringCloseAwaitsPhysicalOutcome();
  }

  @Test
  void peerCloseRejectsLateWriteWithoutFailingTheRoute() throws Exception {
    StagedRolloutScenarios.peerCloseRejectsLateWriteWithoutFailingTheRoute();
  }

  @Test
  void boundedWriterAdmission() throws Exception {
    StagedRolloutScenarios.boundedWriterKeepsOrderAndRejectsWithoutPoisoningTail();
  }

  @Test
  void failedWriterTerminatesQueuedWork() throws Exception {
    StagedRolloutScenarios.failedWriterDrainsItsRepresentedWork();
  }

  @Test
  void boundedIdentityRetention() {
    StagedRolloutScenarios.boundedDirectoryRetainsOwnersAndEvictsLeastRecentlyDetached();
  }

  @Test
  void replacementAndForgetting() throws Exception {
    StagedRolloutScenarios.replacementAndExplicitForgetMaintainAccounting();
  }

  @Test
  void slowFactoryDoesNotBlockAccept() throws Exception {
    StagedRolloutScenarios.slowFactoryDoesNotBlockAnotherConnection();
  }

  @Test
  void stopAwaitsOpeningAndCleanup() throws Exception {
    StagedRolloutScenarios.stoppingWithAnOpeningBindingWaitsForItsCleanup();
  }

  @Test
  void freshEndpointCanRebindAfterStop() throws Exception {
    StagedRolloutScenarios.freshEndpointRebindsWithNoPriorOwnership();
  }

  @Test
  void rejectedExecutorDoesNotLeakCapacity() throws Exception {
    StagedRolloutScenarios.rejectedSetupReleasesConnectionCapacity();
  }
}
