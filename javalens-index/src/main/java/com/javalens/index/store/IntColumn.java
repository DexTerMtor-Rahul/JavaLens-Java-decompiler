package com.javalens.index.store;

/** A read-only column of ints: on the heap (while building) or bit-packed in a mapped file. */
public interface IntColumn {

    int get(int i);

    int size();

    /** Bytes this column holds on the Java heap (0 for memory-mapped columns). */
    long heapBytes();

    static IntColumn of(int[] values) {
        return new ArrayIntColumn(values);
    }

    static IntColumn of(byte[] values) {
        return new IntColumn() {
            @Override
            public int get(int i) {
                return values[i];
            }

            @Override
            public int size() {
                return values.length;
            }

            @Override
            public long heapBytes() {
                return 16L + values.length;
            }
        };
    }

    /** Copies the column into an array (for writing heap segments). */
    default int[] toArray() {
        int[] a = new int[size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = get(i);
        }
        return a;
    }

    /** Heap column over an int array. */
    final class ArrayIntColumn implements IntColumn {
        private final int[] values;

        ArrayIntColumn(int[] values) {
            this.values = values;
        }

        @Override
        public int get(int i) {
            return values[i];
        }

        @Override
        public int size() {
            return values.length;
        }

        @Override
        public long heapBytes() {
            return 16L + 4L * values.length;
        }

        @Override
        public int[] toArray() {
            return values.clone();
        }
    }
}
