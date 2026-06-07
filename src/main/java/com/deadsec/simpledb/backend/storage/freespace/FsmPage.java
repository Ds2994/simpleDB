package com.deadsec.simpledb.backend.storage.freespace;

import com.deadsec.simpledb.backend.storage.page.Page;

/**
 * Models a single FSM (Free Space Map) page as an in-memory binary max-heap of bytes.
 *
 * <p>Each FSM page is a regular 8191-byte flat array (chosen to form a perfect binary tree
 * with no missing children) where every byte is a free-space category value in the range
 * [0, 255]. The tree is a max-heap: every internal node holds the maximum of all its
 * descendants. The {@code NON_LEAF_NODES} boundary separates internal nodes (indices 0
 * through {@code NON_LEAF_NODES - 1}) from leaf nodes (indices {@code NON_LEAF_NODES}
 * through {@code SLOTS_PER_FSM_PAGE - 1}). Each leaf slot corresponds to one heap page.
 *
 * <p>Corresponds to {@code src/backend/storage/freespace/fsmpage.c} in PostgreSQL,
 * with the category-encoding helpers drawn from
 * {@code src/backend/storage/freespace/freespace.c}.
 */
public class FsmPage {

    /** Total number of slots in the flat array. Chosen as 2^13 - 1 = 8191 so the
     *  binary tree is perfectly full and every internal node has exactly two children.
     *  Mirrors PostgreSQL's {@code SlotsPerFSMPage} in {@code fsm_internals.h}. */
    public static final int SLOTS_PER_FSM_PAGE = 8191;

    /** Number of internal (non-leaf) nodes. Leaves begin at index {@code NON_LEAF_NODES}.
     *  In a perfect binary tree of size N, the number of internal nodes is (N - 1) / 2. */
    public static final int NON_LEAF_NODES = (SLOTS_PER_FSM_PAGE - 1) / 2;

    /** Bytes of real free space represented by one category step.
     *  With BLCKSZ = 8192 and 256 categories: 8192 / 256 = 32. */
    public static final int FSM_CAT_STEP = 32;

    /** Total number of free-space categories (one byte per slot allows 0–255). */
    public static final int FSM_CATEGORIES = 256;

    private final Page page;

    private FsmPage(Page page) {
        this.page = page;
    }

    /**
     * Wraps an existing {@link Page} as an {@code FsmPage}.
     * The page's backing array is used directly — no copy is made.
     */
    public static FsmPage fromPage(Page page) {
        return new FsmPage(page);
    }

    /**
     * Writes a new free-space category for one heap page and propagates the change
     * upward through the max-heap so every ancestor reflects the new maximum.
     *
     * <p>The upward walk stops early if a parent's value is already equal to
     * {@code max(leftChild, rightChild)} — no ancestor above it can have changed.
     *
     * @param leafSlot leaf-relative slot index (0 = first leaf)
     * @param value    free-space category to store, in the range [0, 255]
     *
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/fsmpage.c">
     *      fsmpage.c — {@code fsm_set_avail}</a>
     */
    public void setAvail(int leafSlot, int value) {
        // Convert the leaf-relative index to an absolute position in the flat array.
        int nodeIdx = NON_LEAF_NODES + leafSlot;
        page.data()[nodeIdx] = (byte) value;

        // Walk upward, recomputing each parent as max(leftChild, rightChild).
        while (nodeIdx > 0) {
            int parentIdx           = (nodeIdx - 1) / 2;
            int leftChildIdx        = (2 * parentIdx) + 1;
            int rightChildIdx       = (2 * parentIdx) + 2;

            // Read as unsigned bytes — Java's byte is signed, so & 0xFF is mandatory.
            int parentValue         = page.data()[parentIdx] & 0xFF;
            int leftChildValue      = page.data()[leftChildIdx] & 0xFF;
            int rightChildValue     = page.data()[rightChildIdx] & 0xFF;

            // Early exit: if the parent already holds the correct maximum, no ancestor
            // above it can have changed — the tree above is still consistent.
            if (parentValue == Math.max(leftChildValue, rightChildValue)) {
                break;
            }

            page.data()[parentIdx] = (byte) Math.max(leftChildValue, rightChildValue);

            nodeIdx = parentIdx;
        }
    }

    /**
     * Descends the max-heap from the root to find the leftmost leaf whose
     * free-space category is at least {@code minValue}, returning its leaf-relative
     * slot index, or -1 if no such leaf exists.
     *
     * <p>The root pre-check makes the full-tree-miss case O(1). The descent itself
     * is O(log {@code SLOTS_PER_FSM_PAGE}) — at most 13 steps for 8191 slots.
     * Left is always preferred over right to encourage sequential heap page access.
     *
     * @param minValue minimum acceptable free-space category (0–255)
     * @return leaf-relative slot index of a satisfying leaf, or -1 if none found
     *
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/fsmpage.c">
     *      fsmpage.c — {@code fsm_search_avail}</a>
     */
    public int searchAvail(int minValue) {
        // The root holds the maximum over the entire tree. If it can't satisfy the
        // request, nothing can — short-circuit without any further descent.
        if (minValue > (page.data()[0] & 0xFF)) {
            return -1;
        }

        int nodeIdx = 0;

        // Descend until we reach a leaf (nodeIdx >= NON_LEAF_NODES).
        while (nodeIdx < NON_LEAF_NODES) {
            int parentIdx           = nodeIdx;
            int leftChildIdx        = (2 * parentIdx) + 1;
            int rightChildIdx       = (2 * parentIdx) + 2;

            int leftChildValue      = page.data()[leftChildIdx] & 0xFF;
            int rightChildValue     = page.data()[rightChildIdx] & 0xFF;

            // Prefer left for sequential locality; only go right if left falls short.
            if (leftChildValue >= minValue) {
                nodeIdx = leftChildIdx;
            }
            else if (rightChildValue >= minValue) {
                nodeIdx = rightChildIdx;
            }
            else {
                // Neither child satisfies the requirement despite the parent claiming
                // a sufficient maximum — the tree is inconsistent. Bail out safely.
                return -1;
            }
        }

        // Convert the absolute leaf index back to a leaf-relative slot number.
        return nodeIdx - NON_LEAF_NODES;
    }

    /**
     * Returns the maximum free-space category available anywhere on this FSM page
     * by reading the root of the max-heap — a single array access.
     *
     * <p>Used by {@code FreeSpaceMap} to decide whether descending into this FSM
     * page is worth the cost of pinning it through the buffer pool.
     *
     * @return the root byte value, interpreted as an unsigned category in [0, 255]
     *
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/include/storage/fsm_internals.h">
     *      fsm_internals.h — {@code FsmPageGetMaxAvail} macro</a>
     */
    public int getMaxAvail() {
        return page.data()[0] & 0xFF;
    }

    /**
     * Converts a raw free-space byte count to its FSM category (0–255).
     * Categories are lossy: the result rounds down to the nearest step boundary,
     * introducing at most {@code FSM_CAT_STEP - 1} bytes of error.
     *
     * @param freeBytes actual number of free bytes on a heap page
     * @return FSM category in [0, 255]
     *
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/freespace.c">
     *      freespace.c — {@code fsm_space_avail_to_cat}</a>
     */
    public static int freeSpaceToCat(int freeBytes) {
        return Math.min(freeBytes / FSM_CAT_STEP, FSM_CATEGORIES - 1);
    }

    /**
     * Converts an FSM category back to the minimum number of free bytes it
     * guarantees. This is a lower bound — actual free space may be up to
     * {@code FSM_CAT_STEP - 1} bytes higher than the returned value.
     *
     * @param cat FSM category in [0, 255]
     * @return minimum free bytes guaranteed by this category
     *
     * @see <a href="https://github.com/postgres/postgres/blob/master/src/backend/storage/freespace/freespace.c">
     *      freespace.c — {@code fsm_space_cat_to_avail}</a>
     */
    public static int catToFreeSpace(int cat) {
        return cat * FSM_CAT_STEP;
    }

    /** Returns the underlying {@link Page} whose backing array holds the max-heap. */
    public Page getPage() {
        return page;
    }
}
