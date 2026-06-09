package com.deadsec.simpledb.backend.access.heap;

import com.deadsec.simpledb.backend.storage.buffer.BufferPoolManager;
import com.deadsec.simpledb.backend.storage.freespace.FreeSpaceMap;
import com.deadsec.simpledb.backend.storage.page.HeapPage;
import com.deadsec.simpledb.backend.storage.page.HeapTuple;
import com.deadsec.simpledb.backend.storage.page.RID;
import com.deadsec.simpledb.backend.storage.smgr.StoreManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.deadsec.simpledb.backend.storage.page.LinePointer.LINE_POINTER_SIZE;
import static com.deadsec.simpledb.backend.storage.page.Page.PAGE_SIZE;

public class HeapRelation {

    private int pageCount;
    private final String fileName;
    private final StoreManager storeManager;
    private final BufferPoolManager bpm;
    private final FreeSpaceMap fsm;

    public HeapRelation(String fileName, StoreManager storeManager, BufferPoolManager bpm) throws IOException {
        String fsmFileName      = String.join("_", fileName, "fsm");
        StoreManager fsmManager = new StoreManager(fsmFileName);
        this.fsm                = new FreeSpaceMap(fsmManager, bpm, fsmFileName);
        this.bpm                = bpm;
        this.fileName           = fileName;
        this.storeManager       = storeManager;

        bpm.registerFile(fileName, storeManager);
        bpm.registerFile(fsmFileName, fsmManager);
        pageCount = Math.toIntExact(storeManager.fileSize() / PAGE_SIZE);
    }

    public HeapRelation(String fileName, StoreManager heapSmgr, StoreManager fsmSmgr,  BufferPoolManager bpm) throws IOException {
        String fsmFileName      = String.join("_", fileName, "fsm");

        bpm.registerFile(fileName, heapSmgr);
        bpm.registerFile(fsmFileName, fsmSmgr);

        StoreManager fsmManager = new StoreManager(fsmFileName);
        this.fsm                = new FreeSpaceMap(fsmSmgr, bpm, fsmFileName);
        this.bpm                = bpm;
        this.fileName           = fileName;
        this.storeManager       = heapSmgr;

        pageCount = Math.toIntExact(storeManager.fileSize() / PAGE_SIZE);
    }

    public RID insertTuple(HeapTuple tuple, int transactionId) throws IOException {
        tuple.stampXMin(transactionId);

        int alignedSize = (tuple.getLength() + 7) & ~7;
        int spaceNeeded = alignedSize + LINE_POINTER_SIZE;

        int pageId = fsm.getPageWithFreeSpace(spaceNeeded);

        while (pageId != -1) {
            int frameId = bpm.pinPage(fileName, pageId);
            HeapPage heapPage = HeapPage.forExistingPage(bpm.getPage(frameId), pageId);
            Optional<RID> optionalRID = heapPage.insertTuple(tuple);

            if (optionalRID.isEmpty()) {
                pageId = fsm.recordAndGetPageWithFreeSpace(pageId, heapPage.getFreeSpace(), spaceNeeded);
                bpm.unpinPage(frameId, false);
            } else {
                fsm.recordPageFreeSpace(pageId, heapPage.getFreeSpace());
                bpm.unpinPage(frameId, true);
                return optionalRID.get();
            }
        }

        // No Space Available to Write Allocate New Page
        int newPageId = storeManager.allocatePage();
        assert newPageId == this.pageCount : "Page numbering invariant violated";

        int newFrameId = bpm.pinPage(fileName, newPageId);
        HeapPage newHeapPage = HeapPage.forNewPage(bpm.getPage(newFrameId), newPageId);
        Optional<RID> optionalRID = newHeapPage.insertTuple(tuple);

        fsm.recordPageFreeSpace(newPageId, newHeapPage.getFreeSpace());
        bpm.unpinPage(newFrameId, true);
        pageCount++;

        return optionalRID.orElseThrow(
                () -> new IllegalStateException("Insert failed on a freshly allocated page.")
        );
    }

    public RID updateTuple(RID oldRid, HeapTuple newTuple, int transactionId) throws IOException {
        // TODO: This is closer to simple_heap_update than the real heap_update
        // TODO: Missing HOT Optimization
        // TODO: In real heap_update, a buffer content lock is held across the tXmax stamp, the new tuple insert,
        //      and the tCtid redirect as a single atomic operation — see heap_update() in heapam.c

        // Step 1 - Delete the Old Version of the Tuple
        deleteTuple(oldRid, transactionId);

        // TODO: Missing WAL Update after delete
        // Step 2 - Insert the New Tuple
        RID newRid = insertTuple(newTuple, transactionId);

        // Step 3 - Stamp the C_tid in on the Old Tuple
        int frameId = bpm.pinPage(fileName, oldRid.pageId());
        HeapPage heapPage = HeapPage.forExistingPage(bpm.getPage(frameId), oldRid.pageId());
        heapPage.stampCTid(oldRid.slotId(), newRid); // writes directly into page backing buffer
        bpm.unpinPage(frameId, true);
        return newRid;
    }

    public HeapTuple getTuple(RID rid) {
        int frameId = bpm.pinPage(fileName, rid.pageId());
        HeapPage heapPage = HeapPage.forExistingPage(bpm.getPage(frameId), rid.pageId());

        // Read the tuple BEFORE releasing the pin
        HeapTuple tuple = heapPage.getTuple(rid.slotId()).orElseThrow(
                () -> new IllegalStateException("No Live Tuple at RID " + rid)
        );

        bpm.unpinPage(frameId, false);
        return tuple;
    }

    public void deleteTuple(RID rid, int transactionId) throws IOException {
        int frameId = bpm.pinPage(fileName, rid.pageId());
        HeapPage heapPage = HeapPage.forExistingPage(bpm.getPage(frameId), rid.pageId());

        // TODO: acquire buffer content lock before modifying tuple — see LockBuffer() in bufmgr.c
        // TODO: write WAL record before marking buffer dirty — see XLogInsert() in xloginsert.c
        // Delete the tuple BEFORE releasing the pin
        heapPage.deleteTuple(rid.slotId(), transactionId);

        // TODO: The real free space materializes only after VACUUM
        fsm.recordPageFreeSpace(rid.pageId(), heapPage.getFreeSpace());

        bpm.unpinPage(frameId, true);
    }

    public List<RID> scan() {
        List<RID> result = new ArrayList<>();

        // TODO: Replace with iterator-based HeapScanDesc model matching heap_beginscan/heap_getnext/heap_endscan —
        //  returning List<RID> loads all addresses into memory and breaks on large tables.
        for (int pageId = 0; pageId < this.pageCount; pageId++) {
            int frameId = bpm.pinPage(fileName, pageId);
            HeapPage heapPage  = HeapPage.forExistingPage(bpm.getPage(frameId), pageId);

            for (int slotId = 0; slotId < heapPage.getMaxSlotCount(); slotId++) {
                heapPage.getTuple(slotId)
                        .ifPresent(tuple -> result.add(tuple.getSelf()));
            }

            // TODO - Replace unpinning with try-finally
            bpm.unpinPage(frameId, false);
        }

        return result;
    }
}
