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

package com.tenio.common.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tenio.common.data.msgpack.MsgPackUtility;
import com.tenio.common.data.zero.utility.ZeroUtility;
import java.io.IOException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Iterator;
import org.junit.jupiter.api.Test;

/** Regression fixtures for malformed wire data, bounded encoding and numeric width handling. */
class CodecBoundaryTest {

    /** Existing maximum message size, independently specified as a protocol fixture. */
    private static final int MESSAGE_BYTES = 16 * 1024 * 1024;

    @Test
    void rejectsDuplicateKeysAndInvalidUtf8() {
        var hex = HexFormat.of();
        assertThrows(IllegalArgumentException.class,
                () -> ZeroUtility.binariesToMap(hex.parseHex("1200020001610000016100")));
        assertThrows(IllegalArgumentException.class,
                () -> ZeroUtility.binariesToMap(hex.parseHex("1200010001ff00")));
        assertThrows(IllegalArgumentException.class,
                () -> ZeroUtility.binariesToMap(hex.parseHex("120001000161080001ff")));
        assertThrows(IllegalArgumentException.class,
                () -> MsgPackUtility.deserialize(hex.parseHex("82a16101a16102")));
        assertThrows(IllegalArgumentException.class,
                () -> MsgPackUtility.deserialize(hex.parseHex("81a16182a16201a16202")));
        assertThrows(IllegalArgumentException.class,
                () -> MsgPackUtility.deserialize(hex.parseHex("81a1ff00")));
        assertThrows(IllegalArgumentException.class,
                () -> MsgPackUtility.deserialize(hex.parseHex("81a161a1ff")));
    }

    @Test
    void rejectsMalformedTextOnEncodeAndRetainsNonAscii() {
        String invalid = String.valueOf((char) 0xD800);
        String valid = "日本語-" + new String(Character.toChars(0x1F600));
        assertThrows(IllegalArgumentException.class,
                () -> ZeroUtility.newZeroMap().putString("value", invalid).toBinaries());
        assertThrows(IllegalArgumentException.class,
                () -> MsgPackUtility.newMsgPackMap().putString("value", invalid).toBinaries());
        assertEquals(valid, ZeroUtility.binariesToMap(
                ZeroUtility.newZeroMap().putString("value", valid).toBinaries()).getString("value"));
        assertEquals(valid, MsgPackUtility.deserialize(
                MsgPackUtility.newMsgPackMap().putString("value", valid).toBinaries()).getString("value"));
    }

    @Test
    void encodeRejectsOversizedCollectionsAndBinaryMessages() {
        assertThrows(IllegalArgumentException.class, () -> MsgPackUtility.newMsgPackMap()
                .putByteArray("value", new byte[MESSAGE_BYTES]).toBinaries());
        var source = MsgPackUtility.newMsgPackMap();
        source.put("values", (Iterable<Integer>) () -> new Iterator<>() {
            @Override
            public boolean hasNext() {
                return true;
            }

            @Override
            public Integer next() {
                return 1;
            }
        });
        assertThrows(IllegalArgumentException.class, source::toBinaries);
        assertThrows(IllegalArgumentException.class, () -> ZeroUtility.newZeroMap()
                .putStringArray("values", Collections.nCopies(600, "x".repeat(32767))).toBinaries());
    }

    @Test
    void scalarIntegerWidthAndCheckedNumericGetters() {
        var map = MsgPackUtility.deserialize(MsgPackUtility.newMsgPackMap()
                .putInteger("small", 17).putLong("big", Long.MAX_VALUE)
                .putLong("negative", Long.MIN_VALUE).putDouble("integral", 3.0)
                .putDouble("fractional", 3.1).putDouble("nonfinite", Double.NaN)
                .putIntegerArray("bytes", new int[]{1, -128, 127})
                .putIntegerArray("invalidBytes", new int[]{257})
                .putLongArray("invalidInts", new long[]{(long) Integer.MAX_VALUE + 1})
                .toBinaries());
        assertInstanceOf(Integer.class, map.get("small"));
        assertInstanceOf(Long.class, map.get("big"));
        assertEquals(Long.MAX_VALUE, map.getLong("big"));
        assertEquals(Long.MIN_VALUE, map.getLong("negative"));
        assertEquals(3, map.getInteger("integral"));
        assertThrows(IllegalArgumentException.class, () -> map.getInteger("fractional"));
        assertThrows(IllegalArgumentException.class, () -> map.getLong("nonfinite"));
        assertThrows(IllegalArgumentException.class, () -> map.getInteger("big"));
        assertArrayEquals(new byte[]{1, -128, 127}, map.getByteArray("bytes"));
        assertThrows(IllegalArgumentException.class, () -> map.getByteArray("invalidBytes"));
        assertThrows(IllegalArgumentException.class, () -> map.getIntegerArray("invalidInts"));
        assertThrows(IllegalArgumentException.class,
                () -> MsgPackUtility.deserialize(HexFormat.of().parseHex("81a161cf8000000000000000")));
    }

    @Test
    void verifiesUnchangedRepresentativeGoldenWireBytes() {
        byte[] zero = HexFormat.of().parseHex("120001000161040000002a");
        byte[] msgpack = HexFormat.of().parseHex("81a1612a");
        assertArrayEquals(zero, ZeroUtility.newZeroMap().putInteger("a", 42).toBinaries());
        assertEquals(42, ZeroUtility.binariesToMap(zero).getInteger("a"));
        assertArrayEquals(msgpack, MsgPackUtility.newMsgPackMap().putInteger("a", 42).toBinaries());
        assertEquals(42, MsgPackUtility.deserialize(msgpack).getInteger("a"));
    }

    @Test
    void mixedGoldenFixturesMatchOriginalCommonAndSdk() throws IOException {
        String text = "Shrine " + (char) 0x96ea + " " + (char) 0x72d0;
        long wide = 4294967296L;
        byte[] binary = {0, 1, -1, 127, -128};
        var zero = ZeroUtility.newZeroMap().putString("text", text).putBoolean("flag", true)
                .putInteger("min", Integer.MIN_VALUE).putInteger("max", Integer.MAX_VALUE)
                .putLong("wide", wide).putDouble("real", 1.25).putByteArray("bytes", binary)
                .putZeroMap("nested", ZeroUtility.newZeroMap().putInteger("value", 17));
        var msgpack = MsgPackUtility.newMsgPackMap().putString("text", text).putBoolean("flag", true)
                .putInteger("min", Integer.MIN_VALUE).putInteger("max", Integer.MAX_VALUE)
                .putLong("wide", wide).putDouble("real", 1.25).putByteArray("bytes", binary)
                .putMsgPackMap("nested", MsgPackUtility.newMsgPackMap().putInteger("value", 17));
        try (var zeroFixture = getClass().getResourceAsStream("/wire-parity/zero.bin");
                var messageFixture = getClass().getResourceAsStream("/wire-parity/msgpack.bin")) {
            byte[] zeroBytes = zeroFixture.readAllBytes();
            byte[] messageBytes = messageFixture.readAllBytes();
            assertArrayEquals(zeroBytes, zero.toBinaries());
            assertArrayEquals(messageBytes, msgpack.toBinaries());
            var decodedZero = ZeroUtility.binariesToMap(zeroBytes);
            var decodedMessage = MsgPackUtility.deserialize(messageBytes);
            assertEquals(text, decodedZero.getString("text"));
            assertEquals(text, decodedMessage.getString("text"));
            assertEquals(wide, decodedZero.getLong("wide"));
            assertEquals(wide, decodedMessage.getLong("wide"));
            assertArrayEquals(binary, decodedZero.getByteArray("bytes"));
            assertArrayEquals(binary, decodedMessage.getByteArray("bytes"));
            assertEquals(17, decodedZero.getZeroMap("nested").getInteger("value"));
            assertEquals(17, decodedMessage.getMsgPackMap("nested").getInteger("value"));
        }
    }
}
