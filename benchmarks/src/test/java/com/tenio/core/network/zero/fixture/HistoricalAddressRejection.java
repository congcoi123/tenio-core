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

package com.tenio.core.network.zero.fixture;

import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import java.io.Serial;

/**
 * Test-only signal preserving the historical Zero acceptor's exception-driven cleanup path.
 * Never included in the framework artifacts.
 */
public final class HistoricalAddressRejection extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;
    /** The typed address-filter outcome replayed by the historical acceptor. */
    private final ConnectionEstablishedResult result;

    /**
     * Creates a historical refusal signal from the address filter result.
     * @param result address policy refusal
     */
    public HistoricalAddressRejection(ConnectionEstablishedResult result) {
        super(result.toString());
        this.result = result;
    }

    /**
     * Returns the recorded refusal reason.
     * @return address policy result
     */
    public ConnectionEstablishedResult result() {
        return result;
    }
}
