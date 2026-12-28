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
     * Admission accepted; the application may continue login. This does not authenticate a Player.
     */
    SUCCESS,
    /**
     * Admission refused because the server has reached its configured Player capacity
     * (max-number-players). The physical connection is already registered and may be used
     * for a final response during the event; the runtime then closes it.
     */
    REACHED_MAX_CONNECTION,
    /**
     * Admission refused because the remote address is banned. No Connection is registered.
     */
    ADDRESS_BANNED,
    /**
     * Admission refused because the remote address has exhausted its concurrent connection limit.
     * No Connection is registered.
     */
    REACHED_MAX_CONNECTION_PER_IP,
    /**
     * Admission refused because live login, recovery and Datagram authentication tasks
     * reached the shared max-concurrent-admissions limit. The registered connection will
     * be closed; application authentication has not run.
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

    @Override
    public String toString() {
        return name();
    }
}
