package com.deadsec.simpledb.backend.storage.page;

import java.nio.ByteBuffer;

public class Page {
    public static final int PAGE_SIZE = 8192;
    private final byte[] data = new byte[PAGE_SIZE];

    public byte[] data() {
        return data;
    }

    public void write(int offset, byte[] bytes) {
        int length = bytes.length;

        if (offset < 0 || offset > (PAGE_SIZE - length)) {
            throw new IndexOutOfBoundsException();
        }

        System.arraycopy(bytes, 0, data, offset, bytes.length);
    }

    public byte[] read(int offset, int length) {

        if (offset < 0 || offset > (PAGE_SIZE - length)) {
            throw new IndexOutOfBoundsException();
        }

        byte[] bytes = new byte[length];
        System.arraycopy(data, offset, bytes, 0, length);

        return bytes;
    }

    /**
     * Direct typed write into the page buffer.
     * Used by higher layers for efficient in-place field updates.
     *
     * @param offset    Offset at which the data is to be written
     * @param value     Integer Value which must be written
     */
    public void writeInt(int offset, int value) {
        ByteBuffer.wrap(data).putInt(offset, value);
    }

    /**
     * Direct typed write into the page data array.
     * Used by higher layers for efficient in-place field updates.
     *
     * @param offset    Offset at which the data is to be written
     * @param value     Byte Value which must be written
     */
    public void writeByte(int offset, byte value) {
        data[offset] = value;
    }
}
