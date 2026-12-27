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

package com.tenio.core.network.define;

/**
 * Communication boundaries exposed to the application, independent of the installed provider.
 * A kind describes delivery semantics, not an implementation, listener name or wire protocol.
 * The current connection uses a reliable Stream or Message path and may have an authenticated
 * Datagram companion. A datagram packet does not imply a separately authenticated connection.
 *
 * @since 2.0.0
 */
public enum TransportKind {

    /**
     * No transport has been configured yet.
     */
    UNKNOWN,

    /**
     * Continuous, ordered reliable bytes. Read and write chunks do not constitute messages;
     * the application framing layer must reconstruct complete packets across arbitrary chunks.
     * Ordering applies within the stream, and a completed local write does not prove receipt
     * or application processing by the peer. TCP is one example.
     */
    STREAM,

    /**
     * Discrete reliable messages, with boundaries preserved by the provider. A fragmented
     * message is delivered to Core only when reassembled; separate messages must not merge.
     * A completed local write does not prove that the peer processed the message.
     * WebSocket binary messages are one example.
     */
    MESSAGE,

    /**
     * Discrete, unreliable packets that preserve each delivered packet's boundary but may be
     * lost, duplicated or reordered. Queue pressure may discard them; an authenticated sender
     * and current peer association are required. No local send implies remote receipt.
     * UDP and QUIC datagrams are examples.
     */
    DATAGRAM
}
