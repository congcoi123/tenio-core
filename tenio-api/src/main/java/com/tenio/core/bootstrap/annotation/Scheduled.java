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

package com.tenio.core.bootstrap.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Schedules a public, parameterless instance method on a managed bean.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Scheduled {

    /**
     * Startup profiles allowing this annotated element to participate. An empty array or blank
     * restriction is unrestricted. Values are trimmed, case-sensitive OR alternatives; each entry may
     * also contain comma-separated names. Java supports a single string shorthand or an array, but
     * annotation defaults cannot be null. Selection precedes construction, factory invocation,
     * registration and injection and does not replace bean qualifiers.
     *
     * @return accepted startup names, or an empty array for every profile
     */
    String[] profile() default {};

    /**
     * Delay in seconds measured from completion of the previous invocation.
     *
     * @return interval seconds
     */
    long intervalSeconds() default 0;

    /**
     * Delay before the first interval invocation.
     *
     * @return initial delay in seconds
     */
    long initialDelaySeconds() default 0;

    /**
     * Five-field numeric cron expression, starting with minutes.
     *
     * @return cron expression, or empty
     */
    String cron() default "";

    /**
     * Time zone for cron expressions.
     *
     * @return time-zone identifier
     */
    String zone() default "UTC";

    /**
     * Optional worker name visible during this invocation.
     *
     * @return worker name, or empty
     */
    String threadName() default "";
}
