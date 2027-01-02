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

package com.tenio.common.data.zero.implement;

import com.tenio.common.data.zero.ZeroArray;
import com.tenio.common.data.zero.ZeroElement;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.common.data.zero.ZeroType;
import com.tenio.common.data.zero.utility.ZeroUtility;
import java.util.ArrayList;
import java.util.Collection;

/** Copies internal validated detached Zero values without repeating wire serialization. */
final class ZeroSnapshotCopy {

    private ZeroSnapshotCopy() {
        throw new UnsupportedOperationException("This class cannot be instantiated");
    }

    static ZeroMap map(ZeroMap source) {
        if (source == null) {
            return null;
        }
        var result = ZeroUtility.newZeroMap();
        var entries = source.iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            result.putZeroElement(entry.getKey(), element(entry.getValue()));
        }
        return result;
    }

    static ZeroArray array(ZeroArray source) {
        if (source == null) {
            return null;
        }
        var result = ZeroUtility.newZeroArray();
        var elements = source.iterator();
        while (elements.hasNext()) {
            result.addZeroElement(element(elements.next()));
        }
        return result;
    }

    private static ZeroElement element(ZeroElement source) {
        Object value = source.getData();
        ZeroType type = source.getType();
        Object detached = switch (type) {
            case BYTE_ARRAY -> ((byte[]) value).clone();
            case BOOLEAN_ARRAY, SHORT_ARRAY, INTEGER_ARRAY, LONG_ARRAY, FLOAT_ARRAY, DOUBLE_ARRAY,
                    STRING_ARRAY -> new ArrayList<>((Collection<?>) value);
            case ZERO_ARRAY -> array((ZeroArray) value);
            case ZERO_MAP -> map((ZeroMap) value);
            default -> value;
        };
        return ZeroUtility.newZeroElement(type, detached);
    }
}
