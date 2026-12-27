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

package com.tenio.core.handler.event;

import com.tenio.core.cluster.ClusterPayload;
import com.tenio.core.cluster.ClusterRequest;

import java.util.concurrent.CompletionStage;

/**
 * Handles an application request from an authenticated cluster peer.
 *
 * @since 2.0.0
 */
@FunctionalInterface
public interface EventClusterRequest {

    /**
     * Dispatches an admitted request using the peer identity supplied by the cluster service.
     * Applications interpret the route and payload and may reject operations with an exceptional
     * completion. Implementations must handle concurrent invocations, return promptly and
     * complete the stage when the response is ready.
     *
     * @param peerId  configured identifier of the authenticated sender
     * @param request the route and encoded request
     * @return a non-null stage containing the response or an application rejection
     */
    CompletionStage<ClusterPayload> onClusterRequest(String peerId, ClusterRequest request);
}
