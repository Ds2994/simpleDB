package com.deadsec.simpledb.backend.storage.buffer;

/**
 * Buffer Descriptors hold the metadata related to each Page in the Buffer Pool
 */
public class BufferDescriptor {

    private BufferTag bufferTag;
    private boolean dirty;
    private int pinCount;
    private int usageCount;

    public BufferDescriptor() {
        this.bufferTag      = null;
        this.dirty          = false;
        this.pinCount       = 0;
        this.usageCount     = 0;
    }

    // TODO: Replace the Setters with custom methods that enforces DB constrains

    public BufferTag getBufferTag() {
        return bufferTag;
    }

    public void setBufferTag(BufferTag bufferTag) {
        this.bufferTag = bufferTag;
    }

    public boolean isDirty() {
        return dirty;
    }

    public int getPinCount() {
        return pinCount;
    }

    public int getUsageCount() {
        return usageCount;
    }

    // Setters

    public void markDirty() {
        this.dirty = true;
    }

    public void resetDirty() {
        this.dirty = false;
    }

    public void incrementPinCount() {
        this.pinCount++;
    }

    public void decrementPinCount() {
        this.pinCount--;
    }

    public void resetPinCount() {
        this.pinCount = 1;
    }

    public void incrementUsageCount() {
        if (this.usageCount < 5) {
            this.usageCount++;
        }
    }

    public void decrementUsageCount() {
        if (this.usageCount > 0) {
            this.usageCount--;
        }
    }

    public void resetUsageCount() {
        this.usageCount = 1;
    }
}
