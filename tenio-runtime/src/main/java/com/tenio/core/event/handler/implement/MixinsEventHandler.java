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

package com.tenio.core.event.handler.implement;

import com.tenio.core.bootstrap.annotation.AutowiredAcceptNull;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.handler.event.EventFetchedBandwidthInfo;
import com.tenio.core.handler.event.EventFetchedCcuInfo;
import com.tenio.core.handler.event.EventServerInitialization;
import com.tenio.core.handler.event.EventServerTeardown;
import com.tenio.core.handler.event.EventSystemMonitoring;
import java.util.Optional;

/**
 * Dispatching all events related to mixins.
 */
@Component
public final class MixinsEventHandler {

    /**
     * Ingress drop count parameter.
     */
    private static final int READ_DROPS_PARAMETER = 2;

    /**
     * Egress byte count parameter.
     */
    private static final int WRITTEN_BYTES_PARAMETER = 3;

    /**
     * Egress packet count parameter.
     */
    private static final int WRITTEN_PACKETS_PARAMETER = 4;

    /**
     * Policy rejection count parameter.
     */
    private static final int POLICY_DROPS_PARAMETER = 5;

    /**
     * Queue saturation drop count parameter.
     */
    private static final int QUEUE_DROPS_PARAMETER = 6;

    /**
     * Used memory sample parameter.
     */
    private static final int USED_MEMORY_PARAMETER = 2;

    /**
     * Free memory sample parameter.
     */
    private static final int FREE_MEMORY_PARAMETER = 3;

    /**
     * Platform thread count parameter.
     */
    private static final int THREAD_COUNT_PARAMETER = 4;

  /**
   * Creates the handler that registers mixin events.
   */
  public MixinsEventHandler() {
  }

  @AutowiredAcceptNull
  private EventServerInitialization eventServerInitialization;

  @AutowiredAcceptNull
  private EventServerTeardown eventServerTeardown;

  @AutowiredAcceptNull
  private EventFetchedBandwidthInfo eventFetchedBandwidthInfo;

  @AutowiredAcceptNull
  private EventFetchedCcuInfo eventFetchedCcuInfo;

  @AutowiredAcceptNull
  private EventSystemMonitoring eventSystemMonitoring;

  /**
   * Initialization.
   *
   * @param eventManager the event manager
   */
  public void initialize(EventManager eventManager) {

    final var eventServerInitializationOp =
        Optional.ofNullable(eventServerInitialization);
    final var eventServerTeardownOp =
        Optional.ofNullable(eventServerTeardown);

    final var eventFetchedBandwidthInfoOp =
        Optional.ofNullable(eventFetchedBandwidthInfo);
    final var eventFetchedCcuInfoOp =
        Optional.ofNullable(eventFetchedCcuInfo);
    final var eventSystemMonitoringOp =
        Optional.ofNullable(eventSystemMonitoring);

    eventServerInitializationOp.ifPresent(
        event -> eventManager.on(ServerEvent.SERVER_INITIALIZATION, params -> {
          var serverName = (String) params[0];

          event.onServerInitialization(serverName);

          return null;
        }));

    eventServerTeardownOp.ifPresent(event -> eventManager.on(ServerEvent.SERVER_TEARDOWN,
        params -> {
          var serverName = (String) params[0];

          event.onServerTeardown(serverName);

          return null;
        }));

    eventFetchedBandwidthInfoOp.ifPresent(
        event -> eventManager.on(ServerEvent.FETCHED_BANDWIDTH_INFO, params -> {
          long readBytes = (long) params[0];
          long readPackets = (long) params[1];
          long readDroppedPackets = (long) params[READ_DROPS_PARAMETER];
          long writtenBytes = (long) params[WRITTEN_BYTES_PARAMETER];
          long writtenPackets = (long) params[WRITTEN_PACKETS_PARAMETER];
          long writtenDroppedPacketsByPolicy = (long) params[POLICY_DROPS_PARAMETER];
          long writtenDroppedPacketsByFull = (long) params[QUEUE_DROPS_PARAMETER];

          event.onFetchedBandwidthInfo(readBytes, readPackets, readDroppedPackets, writtenBytes, writtenPackets,
              writtenDroppedPacketsByPolicy, writtenDroppedPacketsByFull);

          return null;
        }));

    eventFetchedCcuInfoOp.ifPresent(event -> eventManager.on(ServerEvent.FETCHED_CCU_INFO,
        params -> {
          int numberPlayers = (int) params[0];

          event.onFetchedCcuInfo(numberPlayers);

          return null;
        }));

    eventSystemMonitoringOp.ifPresent(event -> eventManager.on(ServerEvent.SYSTEM_MONITORING,
        params -> {
          double cpuUsage = (double) params[0];
          long totalMemory = (long) params[1];
          long usedMemory = (long) params[USED_MEMORY_PARAMETER];
          long freeMemory = (long) params[FREE_MEMORY_PARAMETER];
          long platformThreads = (long) params[THREAD_COUNT_PARAMETER];

          event.onSystemMonitoring(cpuUsage, totalMemory, usedMemory, freeMemory, platformThreads);

          return null;
        }));
  }
}
