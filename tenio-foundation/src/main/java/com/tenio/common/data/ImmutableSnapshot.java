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

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Creates detached, recursively unmodifiable snapshots for generic data containers.
 * Only immutable scalar leaves, string-keyed maps, collections and arrays are supported.
 */
public final class ImmutableSnapshot {

    /** Maximum number of nested containers, counting the root at depth zero. */
    private static final int MAX_NESTING_DEPTH = 64;
    /** Maximum number of entries copied, excluding repeated identities already snapshotted. */
    private static final int MAX_SNAPSHOT_VALUES = 1_000_000;

    private ImmutableSnapshot() {
        throw new UnsupportedOperationException("This class does not support creating an instance");
    }

    /**
     * Creates a recursively detached map that permits null keys and values.
     * Arrays are represented as unmodifiable lists. Mutable unknown leaves are rejected.
     *
     * @param source source map
     * @return immutable snapshot
     * @throws IllegalArgumentException if the graph is cyclic, unbounded or contains mutable leaves
     */
    public static Map<String, Object> ofMap(Map<String, Object> source) {
        return new Copier().copyMap(source, 0);
    }

    /**
     * Creates a recursively detached list that permits null values.
     * Arrays are represented as unmodifiable lists. Mutable unknown leaves are rejected.
     *
     * @param source source collection
     * @return immutable snapshot
     * @throws IllegalArgumentException if the graph is cyclic, unbounded or contains mutable leaves
     */
    public static List<Object> ofCollection(Collection<?> source) {
        return new Copier().copyCollection(source, 0);
    }

    /** Per-copy graph tracking; completed immutable children can be reused safely. */
    private static final class Copier {
        private final Map<Object, Boolean> visiting;
        private final Map<Object, Object> completed;
        private int values;

        /** Initializes the Copier instance state. */
        private Copier() {
            this.visiting = new IdentityHashMap<>();
            this.completed = new IdentityHashMap<>();
        }

        private void check(int depth, int size) {
            if (depth > MAX_NESTING_DEPTH || size < 0 || size > MAX_SNAPSHOT_VALUES - values) {
                throw new IllegalArgumentException("Snapshot size or nesting exceeds its limit");
            }
            values += size;
        }

        private void enter(Object value) {
            if (visiting.put(value, Boolean.TRUE) != null) {
                throw new IllegalArgumentException("Cyclic data cannot be represented as a snapshot");
            }
        }

        private <T> T finish(Object original, T result) {
            visiting.remove(original);
            completed.put(original, result);
            return result;
        }

        private Map<String, Object> copyMap(Map<?, ?> source, int depth) {
            check(depth, source.size());
            enter(source);
            var result = new LinkedHashMap<String, Object>();
            for (var entry : source.entrySet()) {
                if (entry.getKey() != null && !(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException("Snapshot map keys must be strings or null");
                }
                result.put((String) entry.getKey(), copy(entry.getValue(), depth + 1));
            }
            return finish(source, Collections.unmodifiableMap(result));
        }

        private List<Object> copyCollection(Collection<?> source, int depth) {
            check(depth, source.size());
            enter(source);
            var result = new ArrayList<>(source.size());
            for (var value : source) {
                result.add(copy(value, depth + 1));
            }
            return finish(source, Collections.unmodifiableList(result));
        }

        private Object copy(Object value, int depth) {
            if (completed.containsKey(value)) {
                return completed.get(value);
            }
            if (value instanceof Map<?, ?> map) {
                return copyMap(map, depth);
            }
            if (value instanceof Collection<?> collection) {
                return copyCollection(collection, depth);
            }
            if (value != null && value.getClass().isArray()) {
                int length = Array.getLength(value);
                check(depth, length);
                enter(value);
                var result = new ArrayList<>(length);
                for (int i = 0; i < length; i++) {
                    result.add(copy(Array.get(value, i), depth + 1));
                }
                return finish(value, Collections.unmodifiableList(result));
            }
            if (value == null || value instanceof String || value instanceof Boolean
                    || value instanceof Character || value instanceof Byte || value instanceof Short
                    || value instanceof Integer || value instanceof Long || value instanceof Float
                    || value instanceof Double || value instanceof UUID
                    || value.getClass() == BigInteger.class || value.getClass() == BigDecimal.class) {
                return value;
            }
            throw new IllegalArgumentException("Unsupported mutable snapshot leaf: " + value.getClass());
        }
    }
}
