package com.deadsec.simpledb.backend.storage.page;

import java.nio.ByteBuffer;
import java.util.Optional;

import static com.deadsec.simpledb.backend.storage.page.LinePointer.*;
import static com.deadsec.simpledb.backend.storage.page.PageHeader.PAGE_HEADER_SIZE;

public class HeapPage {

    private final Page page;
    private final int pageId;

    private HeapPage(Page page, int pageId) {
        this.page = page;
        this.pageId = pageId;
    }

    public static HeapPage forNewPage(Page page, int pageId) {
        PageHeader pageHeader = new PageHeader();
        pageHeader.writeToPage(page);
        return new HeapPage(page, pageId);
    }

    public static HeapPage forExistingPage(Page page, int pageId) {
        return new HeapPage(page, pageId);
    }

    public Optional<RID> insertTuple(HeapTuple tuple) {
        PageHeader pageHeader = new PageHeader();
        pageHeader.readFromPage(page);

        // MAXALIGN: space consumed on the page is rounded to 8-byte boundary,
        // matching PageAddItemExtended. The LinePointer records the true (unpadded) length.
        int alignedSize = (tuple.getLength() + 7) & ~7;
        int freeSpace = pageFreeSpace(pageHeader);

        if (freeSpace < (alignedSize + LINE_POINTER_SIZE)) {
            return Optional.empty();
        }

        // Write Tuple Data (Row)
        // tupleOffset is guaranteed 8-byte aligned: pdUpper starts at 8192 (a multiple of 8)
        // and only retreats by alignedSize (also a multiple of 8), so their difference is
        // always aligned. No separate rounding of the offset is needed.
        int tupleOffset = pageHeader.getPdUpper() - alignedSize;
        page.write(tupleOffset, tuple.getData());

        // Write Line Pointer
        short offset = (short) tupleOffset;
        short length = (short) tuple.getLength();

        LinePointer linePointer = new LinePointer(offset, NORMAL, length);
        int pointerData = linePointer.toInt();

        ByteBuffer.wrap(page.data()).putInt(pageHeader.getPdLower(), pointerData);

        // Update the Page Header in the Page
        pageHeader.setPdLower((short) (pageHeader.getPdLower() + LINE_POINTER_SIZE));
        pageHeader.setPdUpper((short) (pageHeader.getPdUpper() - alignedSize));
        pageHeader.writeToPage(page);

        // Return the RID
        int slotId = ((pageHeader.getPdLower() - PAGE_HEADER_SIZE ) / LINE_POINTER_SIZE) - 1;
        RID rid = new RID(this.pageId, slotId);
        tuple.setSelf(rid);
        return Optional.of(tuple.getSelf());
    }

    public Optional<HeapTuple> getTuple(int slotId) {
        // Guard against invalid slotId
        if (slotId < 0 || slotId >= getMaxSlotCount()) {
            throw new IllegalArgumentException("Slot id out of range");
        }

        int linePointerOffset = PAGE_HEADER_SIZE + (slotId * LINE_POINTER_SIZE);

        int linePointerData = ByteBuffer.wrap(page.data()).getInt(linePointerOffset);
        LinePointer linePointer = LinePointer.fromInt(linePointerData);

        if (NORMAL == linePointer.flags()) {
            byte[] rawBytes = page.read(linePointer.offset(), linePointer.length());
            HeapTuple tuple = HeapTuple.fromPageBytes(rawBytes);

            // TODO: This is to bypass Deleted Tuples, it is an approximation for using HeapTupleSatisfiesVisibility.
            if (tuple.getHeader().tXmax() != 0) {
                return Optional.empty();
            }

            RID rid = new RID(this.pageId, slotId);
            tuple.setSelf(rid);

            return Optional.of(tuple);
        }
        // TODO: In real PostgreSQL, visibility is checked here against a Snapshot using HeapTupleSatisfiesVisibility.
        //  We return Optional.empty() for non-NORMAL slots as a placeholder.
        else if (DEAD == linePointer.flags() || UNUSED == linePointer.flags()) {
            return Optional.empty();
        }
        else {
            throw new UnsupportedOperationException("HOT redirect not yet implemented");
        }
    }

    // TODO: Real heap_delete also acquires a buffer lock, writes a WAL record,
    // and updates infomask bits (HEAP_XMAX_COMMITTED) after the transaction commits.
    // We are only stamping t_xmax for now.
    public void deleteTuple(int slotId, int transactionId) {
        // Guard against invalid slotId
        if (slotId < 0 || slotId >= getMaxSlotCount()) {
            throw new IllegalArgumentException("Slot id out of range");
        }

        int linePointerOffset = PAGE_HEADER_SIZE + (slotId * LINE_POINTER_SIZE);
        int linePointerData = ByteBuffer.wrap(page.data()).getInt(linePointerOffset);
        LinePointer linePointer = LinePointer.fromInt(linePointerData);

        if (NORMAL != linePointer.flags()) {
            throw new IllegalArgumentException("Cannot Delete Dead/Unused/Redirected Tuple !");
        }

        // Deletion is recorded by stamping tXMax, NOT by modifying the line pointer flag.
        // The tuple remains NORMAL and visible on the page. VACUUM will mark it DEAD
        // once no active snapshot can see this version. This is the foundation of MVCC.
        page.writeInt(linePointer.offset() + 4, transactionId);
    }

    public int getMaxSlotCount() {
        PageHeader pageHeader = new PageHeader();
        pageHeader.readFromPage(page);

        if (pageHeader.getPdLower() <= PAGE_HEADER_SIZE) {
            return 0;
        } else {
            return (pageHeader.getPdLower() - PAGE_HEADER_SIZE) / LINE_POINTER_SIZE;
        }
    }

    public void stampCTid(int slotId, RID rid) {
        ByteBuffer pageBuffer = ByteBuffer.wrap(page.data());
        int linePointerOffset = PAGE_HEADER_SIZE + (slotId * LINE_POINTER_SIZE);
        LinePointer linePointer = LinePointer.fromInt(pageBuffer.getInt(linePointerOffset));

        // Writing tCtidBlock at 12th Offset
        pageBuffer.putInt(linePointer.offset() + 12, rid.pageId());

        // Writing tCtidOffset as 16th Offset
        pageBuffer.putShort(linePointer.offset() + 16, (short) rid.slotId());
    }

    private int pageFreeSpace(PageHeader pageHeader) {
        return pageHeader.getPdUpper() - pageHeader.getPdLower();
    }

    public int getFreeSpace() {
        PageHeader pageHeader = new PageHeader();
        pageHeader.readFromPage(page);

        return pageHeader.getPdUpper() - pageHeader.getPdLower();
    }
}
