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

package com.tenio.core.utility;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Runs independently owned teardown steps and preserves their failures for the caller.
 */
public final class Cleanup {

    private Throwable first;

    /** Starts collecting cleanup failures without an earlier cause. */
    public Cleanup() {
        this(null);
    }

    /**
     * Starts collecting cleanup failures with the original operation's failure first.
     *
     * @param first earlier failure, if any
     */
    public Cleanup(Throwable first) {
        this.first = first;
    }

    /**
     * Attempts one step and retains any failure for the caller.
     *
     * @param step one synchronous teardown action
     */
    public void attempt(Step step) {
        try {
            step.run();
        } catch (IOException | RuntimeException | Error failure) {
            if (first == null) {
                first = failure;
            } else if (first != failure) {
                first.addSuppressed(failure);
            }
        }
    }

    /**
     * Propagates failure after the caller has attempted the remaining steps.
     *
     * @throws IOException if the first failure was an I/O failure
     */
    public void finish() throws IOException {
        if (first instanceof IOException failure) {
            throw failure;
        }
        if (first instanceof RuntimeException failure) {
            throw failure;
        }
        if (first instanceof Error failure) {
            throw failure;
        }
    }

    /** Propagates failure in a lifecycle with no checked exceptions in its contract. */
    public void finishUnchecked() {
        try {
            finish();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** A synchronous step that can report an I/O failure. */
    @FunctionalInterface
    public interface Step {

        /**
         * Performs the owned action.
         *
         * @throws IOException if the action encounters an I/O failure
         */
        void run() throws IOException;
    }
}
