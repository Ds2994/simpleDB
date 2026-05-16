package com.deadsec.simpledb.backend.storage.page;

import java.nio.ByteBuffer;

/**
 *
 * Offset  Size  Field          Meaning
 * ------  ----  -----------    ------------------------------------------
 * 0       4     tXmin          TransactionId that inserted this tuple
 * 4       4     tXmax          TransactionId that deleted/locked this tuple
 *                              (0 = no deleter yet; HEAP_XMAX_INVALID set)
 * 8       4     tCid           CommandId of inserting command (within xmin's tx)
 * 12      4     tCtidBlock     Block part of the self-pointer (ItemPointerData)
 * 16      2     tCtidOffset    Offset part of the self-pointer
 * 18      2     tInfomask2     Number of attributes (lower 11 bits) + flags
 * 20      2     tInfomask      Flag bitmask (HEAP_XMAX_INVALID etc.)
 * 22      1     tHoff          Size of full header in bytes (min 24, MAXALIGN'd)
 * 23      var   tBits          Null bitmap (1 bit per attribute, only if HASNULL)
 *
 */
public class HeapTupleHeader {

    public static final int HEAP_TUPLE_HEADER_MIN_SIZE  = 24;
    public static final short HEAP_HAS_NULL             = (short) 0x0001;
    public static final short HEAP_XMAX_INVALID         = (short) 0x0800;
    public static final short HEAP_XMIN_COMMITTED       = (short) 0x0100;
    public static final short HEAP_XMIN_INVALID         = (short) 0x0200;
    public static final short HEAP_XMAX_COMMITTED       = (short) 0x0400;

    private int tXmin;
    private int tXmax;
    private int tCid;
    private int tCtidBlock;
    private short tCtidOffset;
    private short tInfomask2;
    private short tInfomask;
    private short tHoff;

    // TODO: Add null bitmap support

    public HeapTupleHeader() {
        tXmax = 0;
        tInfomask = HEAP_XMAX_INVALID;
        tHoff = HEAP_TUPLE_HEADER_MIN_SIZE;
    }

    public byte[] serialize() {
        ByteBuffer buffer = ByteBuffer.allocate(tHoff);

        buffer.putInt(0, tXmin);
        buffer.putInt(4, tXmax);
        buffer.putInt(8, tCid);
        buffer.putInt(12, tCtidBlock);
        buffer.putShort(16, tCtidOffset);
        buffer.putShort(18, tInfomask2);
        buffer.putShort(20, tInfomask);
        buffer.put(22, (byte) tHoff);

        return buffer.array();
    }

    public static HeapTupleHeader deserialize(byte[] data) {
        ByteBuffer buffer = ByteBuffer.wrap(data);
        HeapTupleHeader tupleHeader = new HeapTupleHeader();

        tupleHeader.tXmin           = buffer.getInt(0);
        tupleHeader.tXmax           = buffer.getInt(4);
        tupleHeader.tCid            = buffer.getInt(8);
        tupleHeader.tCtidBlock      = buffer.getInt(12);
        tupleHeader.tCtidOffset     = buffer.getShort(16);
        tupleHeader.tInfomask2      = buffer.getShort(18);
        tupleHeader.tInfomask       = buffer.getShort(20);
        tupleHeader.tHoff           = (short) (buffer.get(22) & 0xFF);

        return tupleHeader;
    }

    public int tXmin() {
        return tXmin;
    }

    public int tXmax() {
        return tXmax;
    }

    public int tCid() {
        return tCid;
    }

    public int tCtidBlock() {
        return tCtidBlock;
    }

    public short tCtidOffset() {
        return tCtidOffset;
    }

    public short tInfomask2() {
        return tInfomask2;
    }

    public short tInfomask() {
        return tInfomask;
    }

    public short tHoff() {
        return tHoff;
    }
}
