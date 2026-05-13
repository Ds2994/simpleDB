package com.deadsec.simpledb.backend.storage.page;

import java.nio.ByteBuffer;
import java.util.Optional;

import static com.deadsec.simpledb.backend.storage.page.LinePointer.*;
import static com.deadsec.simpledb.backend.storage.page.PageHeader.PAGE_HEADER_SIZE;

public class TablePage {

    private final Page page;
    private final int pageId;

    private TablePage(Page page, int pageId) {
        this.page = page;
        this.pageId = pageId;
    }

    public static TablePage forNewPage(Page page, int pageId) {
        PageHeader pageHeader = new PageHeader();
        pageHeader.writeToPage(page);
        return new TablePage(page, pageId);
    }

    public static TablePage forExistingPage(Page page, int pageId) {
        return new TablePage(page, pageId);
    }

    public Optional<RID> insertTuple(byte[] tupleData) {
        PageHeader pageHeader = new PageHeader();
        pageHeader.readFromPage(page);

        int freeSpace = pageFreeSpace(pageHeader);

        if (freeSpace < (tupleData.length + LINE_POINTER_SIZE)) {
            return Optional.empty();
        }

        // Write Tuple Data (Row)
        int currentTupleOffset = pageHeader.getPdUpper() - tupleData.length;
        page.write(currentTupleOffset, tupleData);

        // Write Line Pointer
        short offset = (short) currentTupleOffset;
        short length = (short) tupleData.length;

        LinePointer linePointer = new LinePointer(offset, NORMAL, length);
        int pointerData = linePointer.toInt();

        ByteBuffer
                .wrap(page.data())
                .putInt(pageHeader.getPdLower(), pointerData);

        // Update the Page Header in the Page
        pageHeader.setPdLower((short) (pageHeader.getPdLower() + LINE_POINTER_SIZE));
        pageHeader.setPdUpper((short) (pageHeader.getPdUpper() - tupleData.length));
        pageHeader.writeToPage(page);

        // Return the RID
        int slotId = ((pageHeader.getPdLower() - PAGE_HEADER_SIZE ) / LINE_POINTER_SIZE) - 1;
        RID rid = new RID(this.pageId, slotId);
        return Optional.of(rid);
    }

    public byte[] getTuple(int slotId) {
        int linePointerOffset = PAGE_HEADER_SIZE + (slotId * LINE_POINTER_SIZE);

        int linePointerData = ByteBuffer.wrap(page.data()).getInt(linePointerOffset);
        LinePointer linePointer = LinePointer.fromInt(linePointerData);

        if (NORMAL == linePointer.flags()) {
            int tupleLength = linePointer.length();
            int tupleOffset = linePointer.offset();

            return page.read(tupleOffset, tupleLength);
        }
        else if (DEAD == linePointer.flags() || UNUSED == linePointer.flags()) {
            throw new IllegalArgumentException("Tuple Not Found !");
        }
        else {
            // What to do when the flag is REDIRECT ??
            throw new IllegalArgumentException("Redirect Not Implemented !");
        }
    }

    public void deleteTuple(int slotId) {
        int linePointerOffset = PAGE_HEADER_SIZE + (slotId * LINE_POINTER_SIZE);

        int linePointerData = ByteBuffer.wrap(page.data()).getInt(linePointerOffset);
        LinePointer linePointer = LinePointer.fromInt(linePointerData);

        // Create a new Line Pointer with updated values
        LinePointer updatedLinePointer = new LinePointer(linePointer.offset(), DEAD, linePointer.length());

        // Write it back into the Page
        ByteBuffer.wrap(page.data()).putInt(linePointerOffset, updatedLinePointer.toInt());
    }

    private int pageFreeSpace(PageHeader pageHeader) {
        return pageHeader.getPdUpper() - pageHeader.getPdLower();
    }
}
