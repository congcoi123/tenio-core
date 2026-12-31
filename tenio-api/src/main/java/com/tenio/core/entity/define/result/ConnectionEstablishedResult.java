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
 * Admission outcomes for a physical client before Player authentication.
 * Only {@link #SUCCESS} permits the application to continue login. All other outcomes
 * are refusals, regardless of whether a Connection has already been registered.
 */
public enum ConnectionEstablishedResult {

    /**
     * Admission accepted; the application may continue login. This does not authenticate a Player
     * or reserve a Player registry slot. Actual Player registration checks its own capacity.
     */
    SUCCESS,
    /**
     * Admission refused because the server has reached its configured Player capacity
     * (max-number-players, including retained Players and connectionless bots), not a physical
     * listener connection limit or a live admission-task limit.
     * The connection is registered but not authenticated as a new Player. The event handler may
     * submit a final reliable response via ConnectionResponse.writeThenClose(); otherwise the
     * runtime closes it immediately after the callback. Final delivery is best-effort.
     *
     * @since 2.0.0
     */
    REACHED_MAX_PLAYERS,
    /**
     * Admission refused because the remote address is banned. No Connection is registered.
     * Only peer metadata is exposed to the server event; no application response is available.
     */
    ADDRESS_BANNED,
    /**
     * Admission refused because the remote address has exhausted max-connections-per-ip.
     * Counts simultaneous admitted physical connections, not Players or requests.
     * No Connection is registered and only peer metadata is exposed; no application response is available.
     */
    REACHED_MAX_CONNECTION_PER_IP,
    /**
     * Admission refused because live login, recovery and Datagram authentication tasks
     * reached the shared max-concurrent-admissions limit. Every live task holds a slot until it
     * completes, even while blocked in an application callback. The registered connection will
     * be closed; application authentication has not run. The event may submit a final reliable
     * response via ConnectionResponse.writeThenClose(); otherwise the runtime closes it immediately.
     *
     * @since 2.0.0
     */
    REACHED_MAX_CONCURRENT_ADMISSIONS;

    /**
     * Indicates whether the server refused admission, including post-registration capacity refusal.
     *
     * @return true for every outcome except SUCCESS
     * @since 2.0.0
     */
    public boolean isRefused() {
        return this != SUCCESS;
    }
}
