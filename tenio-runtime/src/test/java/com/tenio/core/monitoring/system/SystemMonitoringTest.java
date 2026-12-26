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

package com.tenio.core.monitoring.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Exercises system monitoring behavior through {@code testNewInstance}, {@code testGetCpuUsage}, {@code
 * testGetCpuUsageSecondCall} and related scenarios.
 */
class SystemMonitoringTest {

  /**
   * Creates a test instance for JUnit.
   */
  SystemMonitoringTest() {
  }

  /**
   * Verifies that the factory creates an instance.
   */
  @Test
  void testNewInstance() {
    SystemMonitoring.newInstance();
  }

  /**
   * Tests get cpu usage.
   */
  @Test
  void testGetCpuUsage() {
    assertEquals(0.0, SystemMonitoring.newInstance().getCpuUsage());
  }

  /**
   * Tests get cpu usage second call.
   */
  @Test
  void testGetCpuUsageSecondCall() {
    SystemMonitoring monitor = SystemMonitoring.newInstance();
    monitor.getCpuUsage(); // sets baseline
    monitor.getCpuUsage(); // reads delta
  }

  /**
   * Tests get free memory.
   */
  @Test
  void testGetFreeMemory() {
    SystemMonitoring.newInstance().getFreeMemory();
  }

  /**
   * Tests get used memory.
   */
  @Test
  void testGetUsedMemory() {
    SystemMonitoring.newInstance().getUsedMemory();
  }

  /**
   * Tests get total memory.
   */
  @Test
  void testGetTotalMemory() {
    long totalMemory = SystemMonitoring.newInstance().getTotalMemory();
    assertTrue(totalMemory > 0);
  }

  /**
   * Tests count running platform threads.
   */
  @Test
  void testCountRunningPlatformThreads() {
    long threadCount = SystemMonitoring.newInstance().countRunningPlatformThreads();
    assertTrue(threadCount >= 0);
  }

  /**
   * Tests to string contains keywords.
   */
  @Test
  void testToStringContainsKeywords() {
    String str = SystemMonitoring.newInstance().toString();
    assertTrue(str.contains("cpuUsage"));
    assertTrue(str.contains("totalMemory"));
  }
}
