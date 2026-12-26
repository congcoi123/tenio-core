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

/** Verifies staging against a provider implemented solely with SPI contracts. */
class StagingProviderBoundaryTest {

    /**
     * Creates a test instance for JUnit.
     */
    StagingProviderBoundaryTest() {
    }

    /**
     * Tests rejects provider without bidirectional streams.
     */
    @Test
    void rejectsProviderWithoutBidirectionalStreams() {
        StagingProviderBoundaryScenarios.rejectsProviderWithoutBidirectionalStreams();
    }

    /**
     * Tests rejects unexpected bound address.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void rejectsUnexpectedBoundAddress() throws Exception {
        StagingProviderBoundaryScenarios.rejectsUnexpectedBoundAddress();
    }

    /**
     * Tests rejects connection without drain.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void rejectsConnectionWithoutDrain() throws Exception {
        StagingProviderBoundaryScenarios.rejectsConnectionWithoutDrain();
    }

    /**
     * Tests rejects non loopback peer.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void rejectsNonLoopbackPeer() throws Exception {
        StagingProviderBoundaryScenarios.rejectsNonLoopbackPeer();
    }

    /**
     * Tests dispatches and drains through only spi.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void dispatchesAndDrainsThroughOnlySpi() throws Exception {
        StagingProviderBoundaryScenarios.dispatchesAndDrainsThroughOnlySpi();
    }
    /**
     * Tests failed drain still waits for cleanup.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void failedDrainStillWaitsForCleanup() throws Exception {
        StagingProviderBoundaryScenarios.failedDrainStillWaitsForCleanup();
    }
}
