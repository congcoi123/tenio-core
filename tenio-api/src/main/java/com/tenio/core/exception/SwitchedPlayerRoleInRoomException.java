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

package com.tenio.core.exception;

import com.tenio.core.entity.define.result.SwitchedPlayerRoleInRoomResult;

import java.io.Serial;

/**
 * Reports a failed request to change a room member between participant and spectator roles.
 */
public final class SwitchedPlayerRoleInRoomException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 8858056991799548907L;

    /**
     * The direction-independent reason the role switch failed.
     */
    private final SwitchedPlayerRoleInRoomResult result;

    /**
     * Creates a new exception.
     *
     * @param message a description of the failure
     * @param result  the role-switch failure reason
     */
    public SwitchedPlayerRoleInRoomException(String message, SwitchedPlayerRoleInRoomResult result) {
        super(message);
        this.result = result;
    }

    /**
     * Retrieves the role-switch failure reason.
     *
     * @return the failure result
     */
    public SwitchedPlayerRoleInRoomResult getResult() {
        return result;
    }
}
