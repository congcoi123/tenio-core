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

package com.tenio.core.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Checks deterministic machine-aware defaults with small and large effective JVM limits. */
class ResourceSizingTest {

    /** Verifies constrained deployment defaults are lower without removing any bound. */
    @Test
    void smallDeploymentRetainsFiniteProtection() {
        var sizing = ResourceSizing.derive(1, 128L * 1024 * 1024, 100, 50);
        assertEquals(128, sizing.commandLanes());
        assertEquals(256, sizing.pendingCommands());
        assertEquals(8 * 1024 * 1024, sizing.pendingCommandBytes());
        assertEquals(16, sizing.admissions());
        assertEquals(1, sizing.adminCommands());
        assertEquals(16L * 1024 * 1024, sizing.outboundBudgetBytes());
        assertEquals(16384, sizing.maximumCommands());
        assertEquals(8192, sizing.maximumLanes());
        assertEquals(4096, sizing.maximumAdmissions());
        assertEquals(32 * 1024 * 1024, sizing.maximumCommandBytes());
    }

    /** Verifies configured population and hardware limits do not cause eager allocations. */
    @Test
    void largeDeploymentRemainsBounded() {
        var sizing = ResourceSizing.derive(16, 2L * 1024 * 1024 * 1024, 10000, 1000);
        assertEquals(2048, sizing.commandLanes());
        assertEquals(4096, sizing.pendingCommands());
        assertEquals(64 * 1024 * 1024, sizing.pendingCommandBytes());
        assertEquals(256, sizing.admissions());
        assertEquals(4, sizing.adminCommands());
        assertEquals(256L * 1024 * 1024, sizing.outboundBudgetBytes());
    }

    /** Verifies large explicit capacities cannot overflow the automatic sizing arithmetic. */
    @Test
    void extremeInputsDoNotOverflow() {
        var sizing = ResourceSizing.derive(Integer.MAX_VALUE, Long.MAX_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(16384, sizing.commandLanes());
        assertEquals(32768, sizing.pendingCommands());
        assertTrue(sizing.pendingCommandBytes() > 0);
        assertThrows(IllegalArgumentException.class, () -> ResourceSizing.derive(0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> ResourceSizing.derive(1, 0, 1, 1));
    }

    /** Listener sizing leaves bounded admission headroom without exceeding the supported range. */
    @Test
    void automaticListenerLimitUsesPopulationAndAdmissionHeadroom() {
        assertEquals(116, ResourceSizing.listenerConnections(100, 16));
        assertEquals(10256, ResourceSizing.listenerConnections(10000, 256));
        assertEquals(65535, ResourceSizing.listenerConnections(Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> ResourceSizing.listenerConnections(0, 1));
    }
}
