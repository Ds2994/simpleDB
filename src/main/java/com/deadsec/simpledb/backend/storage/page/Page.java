package com.deadsec.simpledb.backend.storage.page;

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
}
