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

package com.tenio.core.transport.channel;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

/**
 * Reliable, ordered, message-oriented channel.
 *
 * @since 2.0.0
 */
public interface ReliableMessageChannel {
    /**
     * Installs the receiver for complete messages.
     *
     * @param listener receiver of stream or message callbacks
     */
    void setListener(MessageListener listener);
    /**
     * Reports whether this channel can accept another local write without exceeding its
     * provider-owned outbound capacity. It is advisory; the write can still fail.
     * @return whether a local write can be attempted
     */
    boolean isWritable();

    /**
     * Sends one complete message without mutating the caller's buffer.
     * The runtime serializes sends per physical connection and waits for each completion
     * before submitting the next. A provider must enforce its own physical write bounds;
     * report an unsuccessful write through the completion stage rather than silently dropping it.
     * Writability is advisory, not a second application queue admission policy.
     *
     * @param message message buffer supplied by the transport
     * @return local write-completion stage, not a remote acknowledgement
     */
    CompletionStage<Void> send(ByteBuffer message);
    /**
     * Closes the message channel.
     *
     * @return completion of the local channel close
     */
    CompletionStage<Void> closeAsync();
}
