package com.deadsec.simpledb.backend.storage.page;

import java.nio.ByteBuffer;
import java.util.Arrays;

import static com.deadsec.simpledb.backend.storage.page.HeapTupleHeader.HEAP_TUPLE_HEADER_MIN_SIZE;

public class HeapTuple {

    private int length;
    private RID self;
    // TODO: populate from Relation when catalog is introduced
    private int tTableOid;
    private byte[] data;

    public static HeapTuple create(byte[] userData) {
        HeapTuple tuple = new HeapTuple();
        HeapTupleHeader tupleHeader = new HeapTupleHeader();
        byte[] headerData = tupleHeader.serialize();

        tuple.data = new byte[headerData.length + userData.length];

        System.arraycopy(headerData, 0, tuple.data, 0, HEAP_TUPLE_HEADER_MIN_SIZE);
        System.arraycopy(userData, 0, tuple.data, HEAP_TUPLE_HEADER_MIN_SIZE, userData.length);

        // TODO: tLen is the true length; MAXALIGN padding is applied by HeapPage.insertTuple(), not here.
        tuple.length = tuple.data.length;
        return tuple;
    }

    public static HeapTuple fromPageBytes(byte[] rawBytes) {
        HeapTuple tuple = new HeapTuple();
        tuple.data = rawBytes;
        tuple.length = tuple.data.length;

        return tuple;
    }

    public HeapTupleHeader getHeader() {
        return HeapTupleHeader.deserialize(data);
    }

    public byte[] getUserData() {
        short tHoff = (short) (data[22] & 0xFF);
        return Arrays.copyOfRange(data, tHoff, length);
    }

    public RID getSelf() {
        return self;
    }

    public void setSelf(RID rid) {
        this.self = rid;
    }

    public void stampXMin(int transactionId) {
        // Writes directly into tData — the source of truth.
        ByteBuffer.wrap(data).putInt(0, transactionId);
    }

    public void stampXMax(int transactionId) {
        // Called by heap_delete to mark this tuple as deleted.
        // NOTE: This is how PostgreSQL actually records deletion — by stamping t_xmax
        // with the deleting transaction's ID, NOT by setting the line pointer to DEAD.
        // The line pointer becomes DEAD only after VACUUM confirms the deleting
        // transaction committed and no snapshot can still see this version.
        // This distinction is the foundation of MVCC.
        ByteBuffer.wrap(data).putInt(4, transactionId);
    }

    public int getLength() {
        return length;
    }

    public byte[] getData() {
        return data;
    }
}
