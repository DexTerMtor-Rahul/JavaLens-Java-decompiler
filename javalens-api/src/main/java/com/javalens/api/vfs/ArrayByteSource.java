package com.javalens.api.vfs;

import java.util.Arrays;
import java.util.Objects;

/** {@link ByteSource} over an in-memory array range. */
public final class ArrayByteSource implements ByteSource {
    private final byte[] data;
    private final int offset;
    private final int length;

    public ArrayByteSource(byte[] data, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, data.length);
        this.data = data;
        this.offset = offset;
        this.length = length;
    }

    @Override
    public long size() {
        return length;
    }

    @Override
    public int read(long position, byte[] dst, int off, int len) {
        if (position >= length) {
            return -1;
        }
        int n = (int) Math.min(len, length - position);
        System.arraycopy(data, offset + (int) position, dst, off, n);
        return n;
    }

    @Override
    public byte[] readAll() {
        return Arrays.copyOfRange(data, offset, offset + length);
    }

    @Override
    public ByteSource slice(long off, long len) {
        Objects.checkFromIndexSize(off, len, length);
        return new ArrayByteSource(data, offset + (int) off, (int) len);
    }
}
