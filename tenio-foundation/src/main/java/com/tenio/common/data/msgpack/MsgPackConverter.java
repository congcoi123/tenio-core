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

package com.tenio.common.data.msgpack;

import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.exception.MsgPackOperationException;
import com.tenio.common.exception.UnsupportedMsgPackDataTypeException;
import java.io.IOException;
import java.lang.reflect.Array;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import org.msgpack.core.MessageBufferPacker;
import org.msgpack.core.MessageIntegerOverflowException;
import org.msgpack.core.MessagePack;
import org.msgpack.core.MessageUnpacker;

/** Converts a bounded MessagePack tree without constructing a separate library value tree. */
final class MsgPackConverter {

    /** A map entry occupies at least one key byte and one value byte. */
    private static final int VALUES_PER_MAP_ENTRY = 2;
    /** Largest supported encoded message in bytes, in either direction. */
    private static final int MAX_MESSAGE_BYTES = 16 * 1024 * 1024;
    /** Largest number of entries in one map or array. */
    private static final int MAX_COLLECTION_SIZE = 1_000_000;
    /** Maximum nesting depth; the root map has depth zero. */
    private static final int MAX_NESTING_DEPTH = 64;

    private MsgPackConverter() {
        throw new UnsupportedOperationException("This class cannot be instantiated");
    }

    static byte[] pack(MessageBufferPacker packer, Map<String, Object> map) {
        if (map == null) {
            throw new IllegalArgumentException("MessagePack map must not be null");
        }
        try (packer) {
            packMap(packer, map, 0);
            checkOutputSpace(packer, 0);
            return packer.toByteArray();
        } catch (IOException exception) {
            throw new MsgPackOperationException(exception);
        }
    }

    static MsgPackMap unpack(byte[] binaries) {
        if (binaries == null || binaries.length == 0 || binaries.length > MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("MessagePack payload size is invalid");
        }
        try (MessageUnpacker unpacker = MessagePack.newDefaultUnpacker(binaries)) {
            var result = decodeMap(unpacker, 0, binaries.length);
            if (unpacker.hasNext()) {
                throw new IllegalArgumentException("Trailing MessagePack values are not allowed");
            }
            return result;
        } catch (MessageIntegerOverflowException exception) {
            throw new IllegalArgumentException("MessagePack integer is outside the signed long range",
                    exception);
        } catch (IOException exception) {
            throw new MsgPackOperationException(exception);
        }
    }

    private static String decodeString(MessageUnpacker input, int inputBytes) throws IOException {
        int length = input.unpackRawStringHeader();
        checkPayloadSize(length, inputBytes - input.getTotalReadBytes());
        try {
            byte[] bytes = input.readPayload(length);
            boolean ascii = true;
            for (byte value : bytes) {
                if (value < 0) {
                    ascii = false;
                    break;
                }
            }
            return ascii ? new String(bytes, StandardCharsets.US_ASCII)
                    : StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException("Malformed MessagePack UTF-8", exception);
        }
    }

    private static Object decodeValue(MessageUnpacker input, int depth, int inputBytes)
            throws IOException {
        checkDepth(depth);
        return switch (input.getNextFormat().getValueType()) {
            case NIL -> {
                input.unpackNil();
                yield null;
            }
            case BOOLEAN -> input.unpackBoolean();
            case INTEGER -> decodeInteger(input);
            case FLOAT -> input.unpackDouble();
            case STRING -> decodeString(input, inputBytes);
            case BINARY -> {
                int length = input.unpackBinaryHeader();
                checkPayloadSize(length, inputBytes - input.getTotalReadBytes());
                yield input.readPayload(length);
            }
            case ARRAY -> decodeArray(input, depth, inputBytes);
            case MAP -> decodeMap(input, depth, inputBytes);
            case EXTENSION -> throw new UnsupportedMsgPackDataTypeException();
        };
    }

    private static Number decodeInteger(MessageUnpacker input) throws IOException {
        long value = input.unpackLong();
        if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
            return Integer.valueOf((int) value);
        }
        return Long.valueOf(value);
    }

    private static MsgPackMap decodeMap(MessageUnpacker input, int depth, int inputBytes)
            throws IOException {
        checkDepth(depth);
        int size = input.unpackMapHeader();
        checkCollectionSize(size);
        checkPayloadSize((long) size * VALUES_PER_MAP_ENTRY, inputBytes - input.getTotalReadBytes());
        var result = new MsgPackMap();
        for (int i = 0; i < size; i++) {
            String key = decodeString(input, inputBytes);
            if (result.containsKey(key)) {
                throw new IllegalArgumentException("Duplicate MessagePack map key");
            }
            result.put(key, decodeValue(input, depth + 1, inputBytes));
        }
        return result;
    }

    private static Object decodeArray(MessageUnpacker input, int depth, int inputBytes)
            throws IOException {
        checkDepth(depth);
        int size = input.unpackArrayHeader();
        checkCollectionSize(size);
        checkPayloadSize(size, inputBytes - input.getTotalReadBytes());
        var values = new Object[size];
        boolean booleans = size > 0;
        boolean strings = size > 0;
        boolean integers = size > 0;
        boolean fitsInt = size > 0;
        boolean floating = size > 0;
        for (int i = 0; i < size; i++) {
            Object value = decodeValue(input, depth + 1, inputBytes);
            values[i] = value;
            booleans &= value instanceof Boolean;
            strings &= value instanceof String;
            integers &= value instanceof Integer || value instanceof Long;
            fitsInt &= value instanceof Integer;
            floating &= value instanceof Double;
        }
        if (booleans) {
            var result = new boolean[size];
            for (int i = 0; i < size; i++) {
                result[i] = (boolean) values[i];
            }
            return result;
        }
        if (strings) {
            var result = new String[size];
            System.arraycopy(values, 0, result, 0, size);
            return result;
        }
        if (integers && fitsInt) {
            var result = new int[size];
            for (int i = 0; i < size; i++) {
                result[i] = (int) values[i];
            }
            return result;
        }
        if (integers) {
            var result = new long[size];
            for (int i = 0; i < size; i++) {
                result[i] = ((Number) values[i]).longValue();
            }
            return result;
        }
        if (floating) {
            var result = new double[size];
            for (int i = 0; i < size; i++) {
                result[i] = (double) values[i];
            }
            return result;
        }
        return values;
    }

    private static void packMap(MessageBufferPacker packer, Map<?, ?> map, int depth)
            throws IOException {
        checkDepth(depth);
        checkCollectionSize(map.size());
        packer.packMapHeader(map.size());
        checkOutputSpace(packer, 0);
        for (var entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new UnsupportedMsgPackDataTypeException();
            }
            packString(packer, key);
            packValue(packer, entry.getValue(), depth + 1);
        }
    }

    private static void packString(MessageBufferPacker packer, String text) throws IOException {
        // At least one UTF-8 byte per UTF-16 code unit; reject impossible size before allocation.
        checkOutputSpace(packer, text.length());
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (Character.isSurrogate(character)) {
                if (i + 1 >= text.length()
                        || !Character.isSurrogatePair(character, text.charAt(i + 1))) {
                    throw new IllegalArgumentException("Malformed MessagePack string");
                }
                i++;
            }
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        packer.packRawStringHeader(bytes.length);
        checkOutputSpace(packer, bytes.length);
        packer.writePayload(bytes);
    }

    private static void packValue(MessageBufferPacker packer, Object value, int depth)
            throws IOException {
        checkDepth(depth);
        if (value == null) {
            packer.packNil();
        } else if (value instanceof Boolean booleanValue) {
            packer.packBoolean(booleanValue);
        } else if (value instanceof Byte byteValue) {
            packer.packByte(byteValue);
        } else if (value instanceof Short shortValue) {
            packer.packShort(shortValue);
        } else if (value instanceof Integer integerValue) {
            packer.packInt(integerValue);
        } else if (value instanceof Long longValue) {
            packer.packLong(longValue);
        } else if (value instanceof Float floatValue) {
            packer.packFloat(floatValue);
        } else if (value instanceof Double doubleValue) {
            packer.packDouble(doubleValue);
        } else if (value instanceof String stringValue) {
            packString(packer, stringValue);
        } else if (value instanceof byte[] bytes) {
            packer.packBinaryHeader(bytes.length);
            checkOutputSpace(packer, bytes.length);
            packer.writePayload(bytes);
        } else if (value instanceof Map<?, ?> map) {
            packMap(packer, map, depth);
        } else if (value instanceof Collection<?> collection) {
            checkCollectionSize(collection.size());
            packer.packArrayHeader(collection.size());
            for (var item : collection) {
                packValue(packer, item, depth + 1);
            }
        } else if (value instanceof Iterable<?> iterable) {
            var values = new ArrayList<>();
            for (var item : iterable) {
                checkCollectionSize(values.size() + 1);
                values.add(item);
            }
            packer.packArrayHeader(values.size());
            for (var item : values) {
                packValue(packer, item, depth + 1);
            }
        } else if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            checkCollectionSize(length);
            packer.packArrayHeader(length);
            for (int i = 0; i < length; i++) {
                packValue(packer, Array.get(value, i), depth + 1);
            }
        } else {
            throw new UnsupportedMsgPackDataTypeException();
        }
        checkOutputSpace(packer, 0);
    }

    private static void checkPayloadSize(long size, long remaining) {
        if (size < 0 || size > remaining) {
            throw new IllegalArgumentException("Truncated MessagePack payload");
        }
    }

    private static void checkOutputSpace(MessageBufferPacker packer, long size) {
        if (size < 0 || size > MAX_MESSAGE_BYTES - packer.getTotalWrittenBytes()) {
            throw new IllegalArgumentException("Encoded MessagePack payload exceeds maximum size");
        }
    }

    private static void checkDepth(int depth) {
        if (depth > MAX_NESTING_DEPTH) {
            throw new IllegalArgumentException("MessagePack nesting is too deep");
        }
    }

    private static void checkCollectionSize(int size) {
        if (size < 0 || size > MAX_COLLECTION_SIZE) {
            throw new IllegalArgumentException("MessagePack collection is too large: " + size);
        }
    }
}
