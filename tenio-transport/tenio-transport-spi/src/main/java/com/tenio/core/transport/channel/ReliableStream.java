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
 * Reliable, ordered byte stream. Stream framing belongs to the protocol layer.
 *
 * @since 2.0.0
 */
public interface ReliableStream {

    /**
     * Reports identifier scoped to the owning connection.
     *
     * @return identifier scoped to the owning connection
     */
    StreamId id();

    /**
     * Installs the stream listener before incoming data is delivered.
     *
     * @param listener receiver for stream bytes and close events
     */
    void setListener(StreamListener listener);

    /**
     * Writes the remaining bytes in {@code data}. The implementation must not
     * change the caller's buffer position or limit and must not access the buffer
     * after the returned stage completes. Completion means the transport has
     * completed its local write operation; it is not peer acknowledgement.
     *
     * @param data bytes to write
     * @return stage completed when the local transport write completes
     */
    CompletionStage<Void> write(ByteBuffer data);

    /**
     * Reports stage completed when the local stream close completes.
     *
     * @return stage completed when the local stream close completes
     */
    CompletionStage<Void> closeAsync();
}
