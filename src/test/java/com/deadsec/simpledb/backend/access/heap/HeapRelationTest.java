package com.deadsec.simpledb.backend.access.heap;

import com.deadsec.simpledb.backend.storage.buffer.BufferPoolManager;
import com.deadsec.simpledb.backend.storage.page.HeapTuple;
import com.deadsec.simpledb.backend.storage.page.HeapTupleHeader;
import com.deadsec.simpledb.backend.storage.page.RID;
import com.deadsec.simpledb.backend.storage.smgr.StoreManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThatList;

public class HeapRelationTest {

    public static final String TUPLE_PREFIX = "tuple-";
    private HeapRelation heapRelation;
    private StoreManager heapSmgr;
    private StoreManager fsmSmgr;
    private File testFsmFile;
    private File testFile;

    @BeforeEach
    public void setUpTest() throws IOException {
        testFile = File.createTempFile("test_file", "");
        testFsmFile = File.createTempFile("test_file_fsm", "");
        heapSmgr = new StoreManager(testFile.getAbsolutePath());
        fsmSmgr = new StoreManager(testFsmFile.getAbsolutePath());
        BufferPoolManager bpm = new BufferPoolManager(8);
        heapRelation = new HeapRelation("test_file", heapSmgr, fsmSmgr, bpm);
    }

    @Test
    void testSingleInsertAndImmediateReadBack() throws Exception{
        HeapTuple tuple = HeapTuple.create("Hello World!".getBytes());

        RID rid = heapRelation.insertTuple(tuple, 1);

        assertThat(rid)
                .isNotNull()
                .isEqualTo(new RID(0, 0));

        HeapTuple fetchedTuple = heapRelation.getTuple(rid);

        assertThat(fetchedTuple)
                .isNotNull()
                .extracting(HeapTuple::getUserData)
                .isEqualTo("Hello World!".getBytes());

        assertThat(fetchedTuple)
                .extracting(HeapTuple::getHeader)
                .extracting(HeapTupleHeader::tXmin)
                .isEqualTo(1);
    }

    @Test
    void testFillingPageToForceAllocation() throws Exception {
        RID rid = null;

        for (int i = 0; i < 62; i++) {
            String userData = TUPLE_PREFIX + i;
            byte[] data = new byte[100];
            System.arraycopy(userData.getBytes(), 0, data, 0, userData.getBytes().length);
            HeapTuple tuple = HeapTuple.create(data);
            rid = heapRelation.insertTuple(tuple, i);
        }

        assertThat(rid)
                .isNotNull()
                .isEqualTo(new RID(1, 0));

        HeapTuple firstTuple = heapRelation.getTuple(new RID(0, 0));

        String tuple0 = TUPLE_PREFIX + 0;
        byte[] data = new byte[100];
        System.arraycopy(tuple0.getBytes(), 0, data, 0, tuple0.getBytes().length);

        assertThat(firstTuple)
                .isNotNull()
                .extracting(HeapTuple::getUserData)
                .isEqualTo(data);
    }

    @Test
    void testFullScan() throws Exception {
        initializePageWithGivenTuples(62);

        List<RID> scanResults = heapRelation.scan();

        assertThatList(scanResults)
                .isNotNull()
                .hasSize(62);
    }

    @Test
    void testDeleteAndInvisibility() throws Exception {
        initializePageWithGivenTuples(62);

        RID rid = new RID(0, 4);

        heapRelation.deleteTuple(rid, 2);

        List<RID> scanResults = heapRelation.scan();

        assertThatList(scanResults)
                .isNotNull()
                .hasSize(61);

        assertThatThrownBy(() -> heapRelation.getTuple(rid))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("No Live Tuple at RID [pageId=0, slotId=4]");
    }

    @Test
    void testUpdateAndFollowChain() throws Exception {
        initializePageWithGivenTuples(62);

        RID oldRid = new RID(0, 9);

        String newTuple = "updated-9";
        byte[] updatedData = new byte[100];
        System.arraycopy(newTuple.getBytes(), 0, updatedData, 0, newTuple.getBytes().length);
        HeapTuple updatedTuple = HeapTuple.create(updatedData);

        RID updatedRid = heapRelation.updateTuple(oldRid, updatedTuple, 3);

        assertThat(updatedRid)
                .isNotNull()
                .isEqualTo(new RID(1, 1));

        HeapTuple updatedFetchedTuple = heapRelation.getTuple(updatedRid);

        assertThat(updatedFetchedTuple)
                .isNotNull()
                .extracting(HeapTuple::getUserData)
                .isEqualTo(updatedData);

        assertThatThrownBy(() -> heapRelation.getTuple(oldRid))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("No Live Tuple at RID [pageId=0, slotId=9]");
    }

    @Test
    void testAfterPageFillSingleDeleteAndInsertLandsOnSamePage() throws Exception {
        initializePageWithGivenTuples(62);

        RID rid = new RID(0, 3);

        heapRelation.deleteTuple(rid, 2);

        HeapTuple tuple = HeapTuple.create((TUPLE_PREFIX + 63).getBytes());
        RID newInsert = heapRelation.insertTuple(tuple, 3);

        assertThat(newInsert)
                .isNotNull()
                .extracting(RID::pageId)
                .isEqualTo(0);
    }

    private void initializePageWithGivenTuples(int count) throws IOException {
        for (int i = 0; i < count; i++) {
            String userData = TUPLE_PREFIX + i;
            byte[] data = new byte[100];
            System.arraycopy(userData.getBytes(), 0, data, 0, userData.getBytes().length);
            HeapTuple tuple = HeapTuple.create(data);
            heapRelation.insertTuple(tuple, i);
        }
    }

    @AfterEach
    public void tearDownTest() throws IOException {
        heapSmgr.close();
        testFile.deleteOnExit();
        testFsmFile.deleteOnExit();
    }
}
