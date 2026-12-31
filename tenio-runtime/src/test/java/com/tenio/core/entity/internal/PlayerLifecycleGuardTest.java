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

package com.tenio.core.entity.internal;

import com.tenio.core.entity.implement.DefaultPlayer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies identity-scoped lifecycle locking is independent of object monitors.
 */
class PlayerLifecycleGuardTest {

    /** Creates the lifecycle guard regression fixture. */
    PlayerLifecycleGuardTest() {
    }

    /** Time allowed for a worker to become ready or complete. */
    private static final int WAIT_SECONDS = 5;

    /** A competing acquisition must not complete while the first scope is held. */
    private static final int BLOCKED_MILLIS = 100;

    /**
     * Same identity is serialized; a different identity can make progress independently.
     *
     * @throws Exception if a concurrent fixture fails or times out
     */
    @Test
    void equalIdentitiesSerializeWithoutBlockingUnrelatedPlayers() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var entered = new CountDownLatch(1);
            var held = PlayerLifecycleGuard.acquire("alice");
            try {
                var same = executor.submit(() -> {
                    entered.countDown();
                    try (var scope = PlayerLifecycleGuard.acquire(new String("alice"))) {
                        return true;
                    }
                });
                assertTrue(entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
                var other = executor.submit(() -> {
                    try (var scope = PlayerLifecycleGuard.acquire("bob")) {
                        return true;
                    }
                });
                assertTrue(other.get(WAIT_SECONDS, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> same.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS));
                held.close();
                assertTrue(same.get(WAIT_SECONDS, TimeUnit.SECONDS));
            } finally {
                held.close();
            }
        }
    }

    /**
     * Nested lifecycle mutations release only their own scope.
     *
     * @throws Exception if a concurrent fixture fails or times out
     */
    @Test
    void nestedScopeIsReentrantAndDoesNotReleaseOuterScope() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var outer = PlayerLifecycleGuard.acquire("nested");
            try {
                try (var inner = PlayerLifecycleGuard.acquire("nested")) {
                    // Simulate a nested lifecycle operation.
                }
                var wait = executor.submit(() -> {
                    try (var scope = PlayerLifecycleGuard.acquire("nested")) {
                        return true;
                    }
                });
                assertThrows(TimeoutException.class, () -> wait.get(BLOCKED_MILLIS, TimeUnit.MILLISECONDS));
                outer.close();
                assertTrue(wait.get(WAIT_SECONDS, TimeUnit.SECONDS));
            } finally {
                outer.close();
            }
        }
    }

    /**
     * External synchronization on a Player cannot block its internal connection update.
     *
     * @throws Exception if a concurrent fixture fails or times out
     */
    @Test
    void publicPlayerMonitorDoesNotOwnFrameworkLifecycle() throws Exception {
        var player = new DefaultPlayer("external-monitor");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // Intentionally simulate application code holding the old public monitor.
            synchronized (player) {
                var update = executor.submit(() -> {
                    player.setConnection(null);
                    return true;
                });
                assertTrue(update.get(WAIT_SECONDS, TimeUnit.SECONDS));
            }
        }
    }

}
