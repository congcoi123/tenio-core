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

package com.tenio.core.benchmark.live.client;

import java.math.BigInteger;
import java.util.concurrent.TimeUnit;

/** Verifies the live driver's rational tick offsets independently of wall-clock timing. */
public final class LiveScheduleVerification {

  /** Largest configured request frequency. */
  private static final int MAX_RATE = 50;
  /** Largest configured client population. */
  private static final int MAX_CLIENTS = 10_000;
  /** Largest measured duration in seconds. */
  private static final int MAX_SECONDS = 3600;
  /** Minute boundary in seconds. */
  private static final int MINUTE_SECONDS = 60;
  /** Number of minute boundaries tested. */
  private static final int BOUNDARIES = 2;

  /** Prevents construction of the verification entry point. */
  private LiveScheduleVerification() {
  }

  /**
   * Checks all supported request rates against arbitrary-precision reference arithmetic.
   *
   * @param args unused command-line arguments
   */
  public static void main(String[] args) {
    for (int rate = 1; rate <= MAX_RATE; rate++) {
      for (int peers : new int[] {1, MAX_CLIENTS}) {
        for (int peer : new int[] {0, peers / 2, peers - 1}) {
          for (int minute = 1; minute <= BOUNDARIES; minute++) {
            long boundary = (long) rate * MINUTE_SECONDS * minute;
            check(boundary - 1, rate, peers, peer);
            check(boundary, rate, peers, peer);
            check(boundary + 1, rate, peers, peer);
            long due = LiveLoadDriver.dueOffsetNanos(boundary, rate, peers, peer);
            if (due / TimeUnit.SECONDS.toNanos(MINUTE_SECONDS) != minute) {
              throw new AssertionError("Tick assigned to the wrong minute cohort");
            }
          }
          check((long) rate * MAX_SECONDS - 1, rate, peers, peer);
        }
      }
    }
    System.out.println("LIVE_SCHEDULE_VERIFIED all supported rates and boundary offsets");
  }

  /**
   * Compares a scheduled offset with a precise independent reference.
   *
   * @param step per-peer tick index
   * @param rate ticks per second
   * @param peers client population
   * @param peer index of client in its tick cohort
   */
  private static void check(long step, int rate, int peers, int peer) {
    long expected = BigInteger.valueOf(step).multiply(BigInteger.valueOf(peers)).add(BigInteger.valueOf(peer))
        .multiply(BigInteger.valueOf(TimeUnit.SECONDS.toNanos(1)))
        .divide(BigInteger.valueOf((long) peers * rate)).longValueExact();
    if (expected != LiveLoadDriver.dueOffsetNanos(step, rate, peers, peer)) {
      throw new AssertionError("Unexpected rational due offset");
    }
  }
}
