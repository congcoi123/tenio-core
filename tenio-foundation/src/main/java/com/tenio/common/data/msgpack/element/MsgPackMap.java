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

package com.tenio.common.data.msgpack.element;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.common.data.ImmutableSnapshot;
import com.tenio.common.data.msgpack.MsgPackUtility;
import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

/**
 * This is an element object class holds data in a map. All message comes from other services
 * will be converted to this object. That helps normalize the way to communicate and be easy to use.
 *
 * <p>MessagePack does not retain an element type for an empty array. Typed array getters
 * convert a decoded empty array to the requested empty Java array type. Decoded scalar
 * integers are Integer or Long according to their signed range; integral getters reject
 * fractional, non-finite or out-of-range values instead of silently narrowing them.
 * Mutable instances are not thread-safe; take a detached snapshot before sharing.
 */
public final class MsgPackMap extends HashMap<String, Object> implements DataCollection, Serializable {

    @Serial
    private static final long serialVersionUID = 6697372748701824069L;

    /**
     * Creates a new fresh instance.
     */
    public MsgPackMap() {
    }

    /**
     * Retrieves new instance of the class.
     *
     * @return an instance
     */
    public static MsgPackMap newInstance() {
        return new MsgPackMap();
    }

    /**
     * Determines whether the data can be fetched by its key in the map.
     *
     * @param key the {@link String} key needs to be checked
     * @return <code>true</code> if a value is available, otherwise <code>false</code>
     */
    public boolean contains(String key) {
        return containsKey(key);
    }

    /**
     * Determines if the value is null.
     *
     * @param key the {@link String} key needs to be checked
     * @return {@code true} if the value is {@code null}, otherwise {@code false}
     */
    public boolean isNull(String key) {
        return get(key) == null;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>boolean</code> type fetched by its key in the map
     */
    public boolean getBoolean(String key) {
        return (boolean) get(key);
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>byte</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public byte getByte(String key) {
        return (byte) checkedInteger(get(key), Byte.MIN_VALUE, Byte.MAX_VALUE);
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>short</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public short getShort(String key) {
        return (short) checkedInteger(get(key), Short.MIN_VALUE, Short.MAX_VALUE);
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>integer</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public int getInteger(String key) {
        return (int) checkedInteger(get(key), Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>float</code> type fetched by its key in the map
     */
    public float getFloat(String key) {
        return ((Number) get(key)).floatValue();
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>long</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public long getLong(String key) {
        return checkedInteger(get(key), Long.MIN_VALUE, Long.MAX_VALUE);
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>double</code> type fetched by its key in the map
     */
    public double getDouble(String key) {
        return ((Number) get(key)).doubleValue();
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in {@link String} type fetched by its key in the map
     */
    public String getString(String key) {
        return (String) get(key);
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>boolean[]</code> type fetched by its key in the map
     */
    public boolean[] getBooleanArray(String key) {
        Object value = get(key);
        if (isEmptyArray(value)) {
            return new boolean[0];
        }
        return (boolean[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>byte[]</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public byte[] getByteArray(String key) {
        var value = get(key);
        if (isEmptyArray(value)) {
            return new byte[0];
        }
        if (value instanceof byte[] bytes) {
            return bytes;
        }
        if (value instanceof int[] integers) {
            var result = new byte[integers.length];
            for (int i = 0; i < integers.length; i++) {
                result[i] = (byte) checkedInteger(integers[i], Byte.MIN_VALUE, Byte.MAX_VALUE);
            }
            return result;
        }
        if (value instanceof long[] longs) {
            var result = new byte[longs.length];
            for (int i = 0; i < longs.length; i++) {
                result[i] = (byte) checkedInteger(longs[i], Byte.MIN_VALUE, Byte.MAX_VALUE);
            }
            return result;
        }
        return (byte[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>short[]</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public short[] getShortArray(String key) {
        var value = get(key);
        if (isEmptyArray(value)) {
            return new short[0];
        }
        if (value instanceof int[] integers) {
            var result = new short[integers.length];
            for (int i = 0; i < integers.length; i++) {
                result[i] = (short) checkedInteger(integers[i], Short.MIN_VALUE, Short.MAX_VALUE);
            }
            return result;
        }
        if (value instanceof long[] longs) {
            var result = new short[longs.length];
            for (int i = 0; i < longs.length; i++) {
                result[i] = (short) checkedInteger(longs[i], Short.MIN_VALUE, Short.MAX_VALUE);
            }
            return result;
        }
        return (short[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>integer[]</code> type fetched by its key in the map
     * @throws IllegalArgumentException if numeric conversion is invalid or out of range
     */
    public int[] getIntegerArray(String key) {
        Object value = get(key);
        if (isEmptyArray(value)) {
            return new int[0];
        }
        if (value instanceof long[] longs) {
            var result = new int[longs.length];
            for (int i = 0; i < longs.length; i++) {
                result[i] = (int) checkedInteger(longs[i], Integer.MIN_VALUE, Integer.MAX_VALUE);
            }
            return result;
        }
        return (int[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>float[]</code> type fetched by its key in the map
     */
    public float[] getFloatArray(String key) {
        var value = get(key);
        if (isEmptyArray(value)) {
            return new float[0];
        }
        if (value instanceof double[] doubles) {
            var result = new float[doubles.length];
            for (int i = 0; i < doubles.length; i++) {
                result[i] = (float) doubles[i];
            }
            return result;
        }
        return (float[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>long[]</code> type fetched by its key in the map
     */
    public long[] getLongArray(String key) {
        var value = get(key);
        if (isEmptyArray(value)) {
            return new long[0];
        }
        if (value instanceof int[] integers) {
            var result = new long[integers.length];
            for (int i = 0; i < integers.length; i++) {
                result[i] = integers[i];
            }
            return result;
        }
        return (long[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in <code>double[]</code> type fetched by its key in the map
     */
    public double[] getDoubleArray(String key) {
        var value = get(key);
        if (isEmptyArray(value)) {
            return new double[0];
        }
        if (value instanceof float[] floats) {
            var result = new double[floats.length];
            for (int i = 0; i < floats.length; i++) {
                result[i] = floats[i];
            }
            return result;
        }
        return (double[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in {@code String[]} type fetched by its key in the map
     */
    public String[] getStringArray(String key) {
        Object value = get(key);
        if (isEmptyArray(value)) {
            return new String[0];
        }
        return (String[]) value;
    }

    /**
     * Retrieves value in the map by its key.
     *
     * @param key the {@link String} key in the map
     * @return the value converted in {@link MsgPackMap} type fetched by its key in the map
     */
    public MsgPackMap getMsgPackMap(String key) {
        return (MsgPackMap) get(key);
    }

    /**
     * Adds a null data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @return the pointer of this instance
     */
    public MsgPackMap putNull(String key) {
        put(key, null);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code boolean} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putBoolean(String key, boolean value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code byte} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putByte(String key, byte value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code short} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putShort(String key, short value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code integer} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putInteger(String key, int value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code float} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putFloat(String key, float value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code long} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putLong(String key, long value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code double} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putDouble(String key, double value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@link String} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putString(String key, String value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code boolean[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putBooleanArray(String key, boolean[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code byte[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putByteArray(String key, byte[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code short[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putShortArray(String key, short[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code integer[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putIntegerArray(String key, int[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code float[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putFloatArray(String key, float[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code long[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putLongArray(String key, long[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code double[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putDoubleArray(String key, double[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@code String[]} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putStringArray(String key, String[] value) {
        put(key, value);
        return this;
    }

    /**
     * Adds new data into the map with its key.
     *
     * @param key   the {@link String} key of data
     * @param value the {@link MsgPackMap} value needs to be inserted
     * @return the pointer of this instance
     */
    public MsgPackMap putMsgPackMap(String key, MsgPackMap value) {
        put(key, value);
        return this;
    }

    /**
     * Retrieves a new copy of the interior map.
     *
     * @return a new copy of the map in unmodified mode.
     */
    public Map<String, Object> getReadonlyMap() {
        return ImmutableSnapshot.ofMap(this);
    }

    @Override
    public byte[] toBinaries() {
        return MsgPackUtility.serialize(this);
    }

    @Override
    public DataType getType() {
        return DataType.MSG_PACK;
    }

    private static long checkedInteger(Object value, long minimum, long maximum) {
        long integer;
        if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long) {
            integer = ((Number) value).longValue();
        } else if (value instanceof BigInteger bigInteger) {
            integer = bigInteger.longValueExact();
        } else if (value instanceof BigDecimal bigDecimal) {
            integer = bigDecimal.longValueExact();
        } else if (value instanceof Float || value instanceof Double) {
            double decimal = ((Number) value).doubleValue();
            if (!Double.isFinite(decimal) || decimal != Math.rint(decimal)
                    || decimal < Long.MIN_VALUE || decimal >= -(double) Long.MIN_VALUE) {
                throw new IllegalArgumentException("Expected a finite signed integral value");
            }
            integer = (long) decimal;
        } else {
            throw new IllegalArgumentException("Expected a numeric value");
        }
        if (integer < minimum || integer > maximum) {
            throw new IllegalArgumentException("Integer is outside the requested type's range");
        }
        return integer;
    }

    private static boolean isEmptyArray(Object value) {
        return value != null && value.getClass() == Object[].class && ((Object[]) value).length == 0;
    }
}
