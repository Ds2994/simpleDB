package com.deadsec.simpledb.backend.storage.buffer;

import com.deadsec.simpledb.backend.storage.smgr.StoreManager;
import org.junit.jupiter.api.*;

import java.io.IOException;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatCode;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class BufferPoolManagerTest {

    private static StoreManager storeManager;
    private static BufferPoolManager bufferPoolManager;

    @BeforeAll
    public static void setUp() throws IOException {
        storeManager = new StoreManager("test_file");
        bufferPoolManager = new BufferPoolManager(2);
        bufferPoolManager.registerFile("test_file", storeManager);

        storeManager.allocatePage();
        storeManager.allocatePage();
        storeManager.allocatePage();
    }

    @Test
    @Order(1)
    public void testMissPath() throws Exception {
        int frameIndex = bufferPoolManager.pinPage("test_file", 0);

        assertThat(bufferPoolManager.getPage(frameIndex))
                .isNotNull();

        assertThatCode(() -> bufferPoolManager.unpinPage(frameIndex, false))
                .doesNotThrowAnyException();
    }

    @Test
    @Order(2)
    public void testHitPath() throws Exception {
        int firstCallFrameIndex = bufferPoolManager.pinPage("test_file", 0);
        int secondCallFrameIndex =bufferPoolManager.pinPage("test_file", 0);

        assertThat(bufferPoolManager.getPage(secondCallFrameIndex))
                .isNotNull();

        assertThat(bufferPoolManager.getBufferDescriptor(secondCallFrameIndex).getPinCount())
                .isEqualTo(2);

        assertThatCode(() -> bufferPoolManager.unpinPage(firstCallFrameIndex, false))
                .doesNotThrowAnyException();
        assertThatCode(() -> bufferPoolManager.unpinPage(secondCallFrameIndex, false))
                .doesNotThrowAnyException();
    }

    @Test
    @Order(3)
    public void testEviction() throws Exception {
        int firstFrameIndex = bufferPoolManager.pinPage("test_file", 0);
        int secondFrameIndex = bufferPoolManager.pinPage("test_file", 1);

        bufferPoolManager.unpinPage(secondFrameIndex, true);

        assertThat(bufferPoolManager.getBufferDescriptor(secondFrameIndex).isDirty())
                .isTrue();

        int thirdFrameIndex = bufferPoolManager.pinPage("test_file", 2);

        assertThat(bufferPoolManager.getPage(thirdFrameIndex))
                .isNotNull();
        assertThat(bufferPoolManager.getBufferDescriptor(thirdFrameIndex).getBufferTag())
                .isEqualTo(new BufferTag("test_file", 2));
    }

    @AfterAll
    public static void tearDown() throws IOException {
        storeManager.close();
    }
}
