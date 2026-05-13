package com.deadsec.simpledb.backend.storage.page;

public record RID(int pageId, int slotId) {

    public String toString(){
        return "[pageId=" + pageId + ", slotId=" + slotId + "]";
    }
}
