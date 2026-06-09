package com.deadsec.simpledb.backend.storage.buffer;

import com.deadsec.simpledb.backend.storage.page.Page;
import com.deadsec.simpledb.backend.storage.smgr.StoreManager;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class BufferPoolManager {

    private final Page[] bufferPool;
    private final BufferDescriptor[] bufferDescriptors;
    private final HashMap<BufferTag, Integer> bufferTable;

    private final Map<String, StoreManager> storeManagers;
    private final int poolSize;
    private int clockHand;

    public BufferPoolManager(int poolSize) {
        this.poolSize = poolSize;
        this.bufferPool = new Page[poolSize];
        this.bufferDescriptors = new BufferDescriptor[poolSize];
        this.clockHand = 0;
        this.bufferTable = new HashMap<>();
        this.storeManagers = new HashMap<>();

        for (int i = 0; i < poolSize; i++) {
            bufferPool[i] = new Page();
            bufferDescriptors[i] = new BufferDescriptor();
        }
    }

    public void registerFile(String fileName, StoreManager storeManager) {
        storeManagers.put(fileName, storeManager);
    }

    public Page getPage(int frameIndex) {
        return bufferPool[frameIndex];
    }

    public int pinPage(String fileName, int pageId) {
        BufferTag bufferTag = new BufferTag(fileName, pageId);

        if (bufferTable.containsKey(bufferTag)) {
            return pinPageHitPath(bufferTag);
        } else {
            return pinPageMissPath(bufferTag);
        }
    }

    public void unpinPage(int frameIndex, boolean isDirty) {
        BufferDescriptor bufferDescriptor = bufferDescriptors[frameIndex];
        bufferDescriptor.decrementPinCount();
        if (isDirty) {
            bufferDescriptor.markDirty();
        }
    }

    private int pinPageHitPath(BufferTag bufferTag) {
        int frameIndex = bufferTable.get(bufferTag);

        BufferDescriptor descriptor = bufferDescriptors[frameIndex];
        descriptor.incrementPinCount();
        descriptor.incrementUsageCount();

        return frameIndex;
    }

    private int pinPageMissPath(BufferTag bufferTag) {
        int victimBufferIndex = clockSweep();
        BufferDescriptor victimDescriptor = bufferDescriptors[victimBufferIndex];

        if (victimDescriptor.isDirty()) {
            try {
                // Write the dirty page
                Page victimPage = bufferPool[victimBufferIndex];
                BufferTag victimTag = victimDescriptor.getBufferTag();
                storeManagers.get(bufferTag.fileName())
                        .writePage(victimTag.pageId(), victimPage);
            } catch (IOException e) {
                throw new IllegalStateException("Exception While Writing to Disk !");
            }
        }

        // Remove Buffer Table Entry for Evicted Page
        if (victimDescriptor.getBufferTag() != null) {
            bufferTable.remove(victimDescriptor.getBufferTag());
        }

        try {
            Page currentPage = bufferPool[victimBufferIndex];
            storeManagers.get(bufferTag.fileName())
                    .readPageInto(bufferTag.pageId(), currentPage);

            bufferTable.put(bufferTag, victimBufferIndex);

            BufferDescriptor descriptor = bufferDescriptors[victimBufferIndex];
            descriptor.setBufferTag(bufferTag);
            descriptor.resetDirty();
            descriptor.resetPinCount();
            descriptor.resetUsageCount();

        } catch (IOException e) {
            throw new IllegalStateException("Exception While Reading Page from Disk!", e);
        }

        return victimBufferIndex;
    }

    // TODO: Make Clock Sweep more realistic to PostgreSQL Implementation
    // Page Replacement Algorithm [Clock Sweep]
    private int clockSweep() {

        for ( int i =0; i < 2 * poolSize; i++ ) {
            BufferDescriptor candidateDescriptor = bufferDescriptors[clockHand];
            if (candidateDescriptor.getPinCount() == 0) {
                // Current Candidate was recently used
                if (candidateDescriptor.getUsageCount() > 0) {
                    candidateDescriptor.decrementUsageCount();
                }
                // Current Candidate is up for eviction
                else if (candidateDescriptor.getUsageCount() == 0) {
                    int victimIndex = clockHand;
                    clockHand = (clockHand + 1) % poolSize;
                    return victimIndex;
                }
            }
            clockHand++;
            clockHand %= poolSize;
        }

        throw new IllegalStateException("Out of Shared Buffers !");
    }

    public BufferDescriptor getBufferDescriptor(int frameIndex) {
        return bufferDescriptors[frameIndex];
    }
}
