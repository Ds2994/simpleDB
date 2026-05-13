package com.deadsec.simpledb.backend.storage.page;

import java.nio.ByteBuffer;

import static com.deadsec.simpledb.backend.storage.page.Page.PAGE_SIZE;

public class PageHeader {
    // TODO: compute CRC32 Checksum
    public static final int PAGE_HEADER_SIZE = 24;

    private long pdLsn;                 // 8 bytes
    private short pdChecksum;           // 2 bytes
    private short pdFlags;              // 2 bytes
    private short pdLower;              // 2 bytes
    private short pdUpper;              // 2 bytes
    private short pdSpecial;            // 2 bytes
    private short pdPageSizeVersion;    // 2 bytes
    private int pdPruneXid;             // 4 bytes

    public PageHeader() {
        pdLower = PAGE_HEADER_SIZE;
        pdUpper = PAGE_SIZE;
        pdSpecial = PAGE_SIZE;
    }

    public void writeToPage(Page page) {
        ByteBuffer pageBuffer = ByteBuffer.wrap(page.data());

        pageBuffer.putLong(0,  pdLsn);
        pageBuffer.putShort(8, pdChecksum);
        pageBuffer.putShort(10, pdFlags);
        pageBuffer.putShort(12, pdLower);
        pageBuffer.putShort(14, pdUpper);
        pageBuffer.putShort(16, pdSpecial);
        pageBuffer.putShort(18, pdPageSizeVersion);
        pageBuffer.putInt(20, pdPruneXid);
    }

    public void readFromPage(Page page) {
        ByteBuffer pageBuffer = ByteBuffer.wrap(page.data());

        pdLsn               = pageBuffer.getLong(0);
        pdChecksum          = pageBuffer.getShort(8);
        pdFlags             = pageBuffer.getShort(10);
        pdLower             = pageBuffer.getShort(12);
        pdUpper             = pageBuffer.getShort(14);
        pdSpecial           = pageBuffer.getShort(16);
        pdPageSizeVersion   = pageBuffer.getShort(18);
        pdPruneXid          = pageBuffer.getInt(20);
    }

    public long getPdLsn() {
        return pdLsn;
    }

    public void setPdLsn(long pdLsn) {
        this.pdLsn = pdLsn;
    }

    public short getPdFlags() {
        return pdFlags;
    }

    public void setPdFlags(short pdFlags) {
        this.pdFlags = pdFlags;
    }

    public short getPdLower() {
        return pdLower;
    }

    public void setPdLower(short pdLower) {
        this.pdLower = pdLower;
    }

    public short getPdUpper() {
        return pdUpper;
    }

    public void setPdUpper(short pdUpper) {
        this.pdUpper = pdUpper;
    }

    public short getPdSpecial() {
        return pdSpecial;
    }

    public void setPdSpecial(short pdSpecial) {
        this.pdSpecial = pdSpecial;
    }
}
