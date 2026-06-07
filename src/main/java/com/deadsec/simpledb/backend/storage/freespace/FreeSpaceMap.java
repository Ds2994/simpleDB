package com.deadsec.simpledb.backend.storage.freespace;

import com.deadsec.simpledb.backend.storage.buffer.BufferPoolManager;
import com.deadsec.simpledb.backend.storage.smgr.StoreManager;

import java.io.IOException;

import static com.deadsec.simpledb.backend.storage.freespace.FsmPage.SLOTS_PER_FSM_PAGE;
import static com.deadsec.simpledb.backend.storage.page.Page.PAGE_SIZE;

/**
 * Models the Free Space Map (FSM) for a single heap relation — a three-level tree of
 * {@link FsmPage} instances that tracks approximate free space per heap page, allowing
 * O(log n) free-page lookup instead of a full O(n) sequential scan of the heap file.
 *
 * <p>The tree has three levels numbered 0 (closest to the heap) through 2 (the root).
 * Each level-0 FSM page covers 4095 heap pages. Each level-1 FSM page covers 4095
 * level-0 pages. The single level-2 root page covers 4095 level-1 pages — giving a
 * total addressable capacity of 4095^3 ≈ 68 billion heap pages.</p>
 *
 * <p>All FSM pages are stored in a separate FSM file and accessed exclusively through
 * the {@link BufferPoolManager}, exactly like heap pages.</p>
 *
 * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/freespace.c">
 *     src/backend/storage/freespace/freespace.c</a>
 */
public class FreeSpaceMap {

    private final StoreManager storeManager;
    private final BufferPoolManager bufferPoolManager;
    private final String fsmFileName;

    public FreeSpaceMap(StoreManager storeManager, BufferPoolManager bufferPoolManager, String fsmFileName) {
        this.storeManager = storeManager;
        this.bufferPoolManager = bufferPoolManager;
        this.fsmFileName = fsmFileName;
    }

    /**
     * Converts a logical FSM address (level + index within that level) to a physical
     * page number in the FSM file, which is what the BPM uses to pin the page.
     *
     * <p>Layout: level-2 root is always physical page 0; level-1 pages start at
     * physical page 1; level-0 pages start at physical page 4096.</p>
     */
    private int logicalToPhysical(int level, int logicalPageIndex) {
        return switch (level) {
            case 2 -> 0;
            case 1 -> 1 + logicalPageIndex;
            case 0 -> 4096 + logicalPageIndex;
            default -> throw new IllegalArgumentException("Unknown level: " + level);
        };
    }

    /**
     * Pins the FSM page at the given physical page number through the BPM, allocating
     * pages sequentially into the FSM file first if the file has not yet grown that far.
     * The caller is responsible for unpinning the returned frame when done.
     */
    private FsmPageBuffer getFsmPage(int physicalPageId) throws IOException {
        // How many FSM pages currently exist in the file?
        int currentPageCount = (int)(storeManager.fileSize() / PAGE_SIZE);

        // If the requested page doesn't exist yet, allocate pages until it does.
        // We must allocate sequentially because StoreManager always appends.
        while (physicalPageId >= currentPageCount) {
            storeManager.allocatePage(); // extends the file by one page
            currentPageCount++;
        }

        int frameIndex = bufferPoolManager.pinPage(fsmFileName, physicalPageId);
        FsmPage fsmPage = FsmPage.fromPage(bufferPoolManager.getPage(frameIndex));
        return new FsmPageBuffer(fsmPage, frameIndex);
    }

    /**
     * Records the updated free space for a single heap page by writing a new category
     * byte into the correct level-0 FSM page and propagating the updated maximum upward
     * through level-1 and level-2, keeping the max-heap invariant intact across all
     * three levels. Always touches exactly three FSM pages regardless of table size.
     *
     * @param heapPageId the heap file page whose free space has changed
     * @param freeBytes  the current number of free bytes on that heap page
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/freespace.c">
     *     RecordPageWithFreeSpace in src/backend/storage/freespace/freespace.c</a>
     */
    public void recordPageFreeSpace(int heapPageId, int freeBytes) throws IOException {
        // TODO: Implement FreeSpaceMapVacuumRange — needed when VACUUM is built
        // TODO: Guard against heapPageId >= heapPageCount (fsm_does_block_exist in freespace.c)

        // Step 1. Convert Bytes to Category
        int newCategory = FsmPage.freeSpaceToCat(freeBytes);

        // Step 2. Calculate Level-0 Indexes
        int lvl0PageIdx = heapPageId / SLOTS_PER_FSM_PAGE;
        int lvl0SlotIdx = heapPageId % SLOTS_PER_FSM_PAGE;

        // Step 3. Update Level-0 FSM Page & Get Max Available Category
        int lvl0MaxAvailCat = updateFsmPageAndFetchMaxAvail(0, lvl0PageIdx, lvl0SlotIdx, newCategory);

        // Step 4. Calculate Level-1 Indexes
        int lvl1PageIdx = lvl0PageIdx / SLOTS_PER_FSM_PAGE;
        int lvl1SlotIdx = lvl0PageIdx % SLOTS_PER_FSM_PAGE;

        // Step 5. Update Level-1 FSM Page & Get Max Available Category
        int lvl1MaxAvailCat = updateFsmPageAndFetchMaxAvail(1, lvl1PageIdx, lvl1SlotIdx, lvl0MaxAvailCat);

        // Step 6. Calculate Level-2 Indexes
        int lvl2PageIdx = 0;
        int lvl2SlotIdx = lvl1PageIdx % SLOTS_PER_FSM_PAGE;

        // Step 7. Update Level-2 FSM Page & Get Max Available Category
        updateFsmPageAndFetchMaxAvail(2, lvl2PageIdx, lvl2SlotIdx, lvl1MaxAvailCat);
    }

    /**
     * Descends the three-level FSM tree from the root to find the leftmost heap page
     * whose free-space category meets or exceeds the minimum required for {@code spaceNeeded}
     * bytes, returning its heap page ID. Returns -1 if no suitable page exists anywhere
     * in the tree.
     *
     * @param spaceNeeded the minimum number of free bytes required
     * @return the heap page ID of a suitable page, or -1 if none found
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/freespace.c">
     *     GetPageWithFreeSpace in src/backend/storage/freespace/freespace.c</a>
     */
    public int getPageWithFreeSpace(int spaceNeeded) throws IOException {
        // TODO: Call fsm_set_avail to decrement found slot by 1 (optimistic concurrency update)
        // TODO: Guard against returning blockId >= heapPageCount (fsm_does_block_exist in freespace.c)

        // Step 1. Convert Bytes to Category
        int minCategory = FsmPage.freeSpaceToCat(spaceNeeded);

        // Step 2. Find Level-1 Page with Min Available Category
        int lvl1PageIdx = getNextSlotWithMinCapacity(2, 0, minCategory);

        if (lvl1PageIdx == -1) {
            return -1;
        }

        // Step 3. Find Level-0 Page with Min Available Category
        int lvl0PageIdx = getNextSlotWithMinCapacity(1, lvl1PageIdx, minCategory);

        if (lvl0PageIdx == -1) {
            return -1;
        }

        // Step 4. Find Leaf Slot with Min available Category
        int leafSlot = getNextSlotWithMinCapacity(0, lvl0PageIdx, minCategory);

        if (leafSlot == -1) {
            return -1;
        }

        // Step 5. Convert to a Heap Page Identifier
        return (lvl0PageIdx * SLOTS_PER_FSM_PAGE) + leafSlot;
    }

    /**
     * Corrects the FSM entry for a page that was just found to have insufficient space,
     * then immediately searches for a page that does — combining both operations so the
     * search never returns stale data for the page that just failed.
     *
     * <p>This is what {@code HeapRelation.insertTuple} calls when a page suggested by
     * the FSM turns out not to have enough room (possible due to the lossy category
     * encoding).</p>
     *
     * @param oldHeapPageId the page that was tried and found to be too full
     * @param oldFreeBytes  the actual free bytes remaining on that page
     * @param spaceNeeded   the minimum free bytes required for the new tuple
     * @return the heap page ID of a suitable page, or -1 if none found
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/freespace.c">
     *     RecordAndGetPageWithFreeSpace in src/backend/storage/freespace/freespace.c</a>
     */
    public int recordAndGetPageWithFreeSpace(int oldHeapPageId, int oldFreeBytes, int spaceNeeded) throws IOException {
        // NOTE: FSM updates are not WAL-logged — matches PostgreSQL's approach for the FSM fork

        // Step 1. Record Page with Free Space
        recordPageFreeSpace(oldHeapPageId, oldFreeBytes);

        // Step 2. Get Page with Free Space
        return getPageWithFreeSpace(spaceNeeded);
    }

    /**
     * Pins one FSM page, writes a new category at the given slot (propagating upward
     * within the page via {@link FsmPage#setAvail}), reads the updated root byte as the
     * new maximum for this entire FSM page, unpins dirty, and returns that maximum so
     * the caller can propagate it to the next level up.
     */
    private int updateFsmPageAndFetchMaxAvail(int level, int pageIdx, int slotIdx, int newCategory) throws IOException {
        int physicalPageId = logicalToPhysical(level, pageIdx);

        FsmPageBuffer fsmPageBuffer = getFsmPage(physicalPageId);
        FsmPage fsmPage = fsmPageBuffer.fsmPage();
        fsmPage.setAvail(slotIdx, newCategory);
        int maxAvailableCategory = fsmPage.getMaxAvail();

        bufferPoolManager.unpinPage(fsmPageBuffer.frameIndex(), true);

        return maxAvailableCategory;
    }

    /**
     * Pins one FSM page, calls {@link FsmPage#searchAvail} to find the leftmost slot
     * meeting the minimum category, unpins read-only, and returns the raw slot index.
     * What that slot index means — a page index at levels 1 and 2, or a leaf slot
     * mapping to a heap page at level 0 — is the caller's responsibility to interpret.
     */
    private int getNextSlotWithMinCapacity(int level, int pageIdx, int minCategory) throws IOException {
        int physicalPageId = logicalToPhysical(level, pageIdx);

        FsmPageBuffer fsmPageBuffer = getFsmPage(physicalPageId);
        FsmPage fsmPage = fsmPageBuffer.fsmPage();
        int foundSlot = fsmPage.searchAvail(minCategory);

        bufferPoolManager.unpinPage(fsmPageBuffer.frameIndex(), false);

        return foundSlot;
    }

    /** Pairs an {@link FsmPage} with the BPM frame index needed to unpin it. */
    private record FsmPageBuffer(FsmPage fsmPage, int frameIndex) {}
}