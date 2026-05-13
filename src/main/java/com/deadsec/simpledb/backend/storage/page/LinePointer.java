package com.deadsec.simpledb.backend.storage.page;

/**
 * [ offset (15 bits) | flags (2 bits) | length (15 bits) ]
 */
public record LinePointer(short offset, byte flags, short length) {

    public static final int LINE_POINTER_SIZE = 4;

    public static final byte UNUSED = 0;
    public static final byte NORMAL = 1;
    public static final byte REDIRECTED = 2;
    public static final byte DEAD = 3;

    public static LinePointer fromInt(int pointer) {

        short length = (short) (pointer & 0x7FFF);
        byte flags = (byte) ((pointer >>> 15) & 0x3);
        short offset = (short) ((pointer >>> 17) & 0x7FFF);

        return new LinePointer(offset, flags, length);
    }

    public int toInt() {
        int pointer = 0;

        pointer = ((offset & 0x7FFF) << 17) | ((flags & 0x3) << 15) | (length & 0x7FFF);

        return pointer;
    }
}
