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

package com.tenio.core.entity.define.result;

/**
 * The results when a connection tried to associate with a player.
 */
public enum AccessDatagramChannelResult {

    /**
     * Success.
     */
    SUCCESS,
    /**
     * Accessing to a datagram channel is failed cause the player was not found.
     */
    PLAYER_NOT_FOUND,
    /**
     * Accessing to a datagram channel is failed cause the connection was not found.
     */
    CONNECTION_NOT_FOUND,
    /**
     * Accessing to a datagram channel is failed cause the connection protocol is invalid.
     */
    INVALID_TRANSPORT_KIND,
    /**
     * Access was rejected before validation because the shared max-concurrent-admissions
     * limit was reached. Reliable login, recovery and Datagram companion authentication share
     * this limit. No Player has been resolved, no Datagram association was created and no reply
     * route exists; the access request is dropped rather than delayed in a request queue.
     *
     * @since 2.0.0
     */
    REACHED_MAX_CONCURRENT_ADMISSIONS,
    /**
     * The runtime has issued all Datagram routing IDs. The reliable connection remains available.
     *
     * @since 2.0.0
     */
    ROUTING_ID_EXHAUSTED
}
