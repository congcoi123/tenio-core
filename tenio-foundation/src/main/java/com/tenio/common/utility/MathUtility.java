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

package com.tenio.common.utility;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Random;

/**
 * A collection of utility methods for calculations.
 */
public final class MathUtility {

    /**
     * The maximum value of an integer number.
     */
    public static final int MAX_INT = Integer.MAX_VALUE;
    /**
     * The minimum value of an integer number.
     */
    public static final int MIN_INT = Integer.MIN_VALUE;
    /**
     * The maximum value of a float number.
     */
    public static final float MAX_FLOAT = Float.MAX_VALUE;
    /**
     * The lowest finite float value.
     */
    public static final float MIN_FLOAT = -Float.MAX_VALUE;
    /**
     * The <a href="https://en.wikipedia.org/wiki/Pi">Pi</a> number.
     */
    public static final float PI = (float) Math.PI;
    /**
     * The double value of <a href="https://en.wikipedia.org/wiki/Pi">Pi</a> number.
     */
    public static final float TWO_PI = PI * 2;
    /**
     * The half value of <a href="https://en.wikipedia.org/wiki/Pi">Pi</a> number.
     */
    public static final float HALF_PI = PI / 2;
    /**
     * The quarter value <a href="https://en.wikipedia.org/wiki/Pi">Pi</a> number.
     */
    public static final float QUARTER_PI = PI / 4;
    /**
     * The distance from 1.0f to the next representable float.
     */
    public static final float EPSILON_FLOAT = Math.ulp(1.0f);
    // ----------------------------------------------
    // some random number functions
    // ----------------------------------------------
    /** Shared deterministic random stream, controlled by setSeed. */
    private static final Random random = new Random();

    /** Absolute tolerance used by the existing float equality contract. */
    private static final float EQUALITY_TOLERANCE = 1E-12f;

    /** Degrees in one complete revolution. */
    private static final float DEGREES_PER_TURN = 360f;
    /** Threshold that splits a uniformly distributed sample into two equal intervals. */
    private static final float BOOLEAN_THRESHOLD = 0.5f;

    private MathUtility() {
        throw new UnsupportedOperationException("This class does not support to create a new instance");
    }

    /**
     * Determines if an object is <code>null</code>.
     *
     * @param <T> a generic type
     * @param val the instance
     * @return <code>true</code> if the instance is <code>null</code>,
     *     otherwise <code>false</code>
     */
    public static <T> boolean isNaN(T val) {
        return val == null;
    }

    /**
     * Converts a value from degree to radian unit.
     *
     * @param degree the value in degree unit
     * @return a converted value in radian unit
     */
    public static float degreeToRadian(float degree) {
        return TWO_PI * (degree / DEGREES_PER_TURN);
    }

    /**
     * Compares two real numbers.
     *
     * @param a a value
     * @param b b value
     * @return Returns <b>true</b> if they are equal
     */
    public static boolean isEqual(float a, float b) {
        return a == b || Math.abs(a - b) < EQUALITY_TOLERANCE;
    }

    /**
     * Retrieves the greater value of two numbers.
     *
     * @param <T> comparable template
     * @param a   a value
     * @param b   b value
     * @return the maximum of two values
     */
    public static <T extends Comparable<? super T>> T maxOf(T a, T b) {
        if (a.compareTo(b) > 0) {
            return a;
        }
        return b;
    }

    /**
     * Retrieves the lesser value of two number.
     *
     * @param <T> comparable template
     * @param a   a value
     * @param b   b value
     * @return the minimum of two values
     */
    public static <T extends Comparable<? super T>> T minOf(T a, T b) {
        if (a.compareTo(b) < 0) {
            return a;
        }
        return b;
    }

    /**
     * Initializes the seed.
     *
     * @param seed seed value
     */
    public static void setSeed(long seed) {
        random.setSeed(seed);
    }

    /**
     * Retrieves a random integer number.
     *
     * @param x from value
     * @param y to value
     * @return a random integer between x and y (included x and y)
     */
    public static int randInt(int x, int y) {
        if (x > y) {
            throw new IllegalArgumentException("Lower bound exceeds upper bound");
        }
        return (int) random.nextLong(x, (long) y + 1);
    }

    /**
     * Retrieves a random float number.
     *
     * @return a random float between <b>zero</b> and <b>1</b>
     */
    public static float randFloat() {
        return random.nextFloat();
    }

    /**
     * Retrieves a random float number in range.
     *
     * @param x x value
     * @param y y value
     * @return a random float between x and y
     */
    public static float randInRange(float x, float y) {
        return x + randFloat() * (y - x);
    }

    /**
     * Retrieves a random boolean value.
     *
     * @return a random boolean
     */
    public static boolean randBool() {
        return randFloat() > BOOLEAN_THRESHOLD;
    }

    /**
     * Retrieves a random clamped value.
     *
     * @return a random float in the range <b>[-1, 1]</b>
     */
    public static float randomClamped() {
        return randFloat() - randFloat();
    }

    /**
     * Retrieves a random gaussian value.
     * More details: <a href="http://www.taygeta.com/random/gaussian.html">here</a>
     *
     * @return a random number with a normal distribution.
     */
    public static float randGaussian() {
        return randGaussian(0, 1);
    }

    /**
     * Retrieves a random gaussian value.
     * More details: <a href="http://www.taygeta.com/random/gaussian.html">here</a>
     *
     * @param mean              mean value
     * @param standardDeviation deviation value
     * @return a random number with set distribution.
     */
    public static float randGaussian(float mean, float standardDeviation) {
        if (!Float.isFinite(mean) || !Float.isFinite(standardDeviation)
                || standardDeviation < 0) {
            throw new IllegalArgumentException("Mean must be finite and deviation non-negative");
        }
        return (float) (mean + random.nextGaussian() * standardDeviation);
    }

    /**
     * Clamps a number to the supplied inclusive bounds.
     *
     * @param arg    arg value
     * @param minVal minimum value
     * @param maxVal maximum value
     * @param <T>    class type
     * @return a number
     */
    public static <T extends Number> T clamp(T arg, T minVal, T maxVal) {
        if (compare(minVal, maxVal) > 0) {
            throw new IllegalArgumentException("Lower bound exceeds upper bound");
        }
        if (compare(arg, minVal) < 0) {
            return minVal;
        }
        if (compare(arg, maxVal) > 0) {
            return maxVal;
        }
        return arg;
    }

    private static int compare(Number left, Number right) {
        if (isIntegral(left) && isIntegral(right)) {
            return Long.compare(left.longValue(), right.longValue());
        }
        double a = left.doubleValue();
        double b = right.doubleValue();
        if ((left instanceof Float || left instanceof Double) && !Double.isFinite(a)
                || (right instanceof Float || right instanceof Double) && !Double.isFinite(b)) {
            return Double.compare(a, b);
        }
        if (isIntegral(left) || isIntegral(right) || left instanceof BigDecimal
                || right instanceof BigDecimal || left instanceof BigInteger || right instanceof BigInteger) {
            return decimal(left).compareTo(decimal(right));
        }
        return Double.compare(a, b);
    }

    private static BigDecimal decimal(Number number) {
        if (number instanceof BigDecimal decimal) {
            return decimal;
        }
        if (number instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (isIntegral(number)) {
            return BigDecimal.valueOf(number.longValue());
        }
        return BigDecimal.valueOf(number.doubleValue());
    }

    private static boolean isIntegral(Number value) {
        return value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long;
    }
}
