package com.deadsec.simpledb.backend.storage.buffer;

import com.deadsec.simpledb.backend.storage.page.Page;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;

import static com.deadsec.simpledb.backend.storage.page.Page.PAGE_SIZE;

public class BufferManager {
    private RandomAccessFile file;

    public BufferManager(String fileName) throws FileNotFoundException {
        file = new RandomAccessFile(fileName, "rw");
    }

    private long fileSize() throws IOException {
        return file.length();
    }

    public int allocatePage() throws IOException {
        int fileSize = (int) fileSize();
        int nextPage = fileSize/PAGE_SIZE;
        writePage(nextPage, new Page());
        return nextPage;
    }

    public void writePage(int pageNumber, Page page) throws IOException {
        int offset = pageNumber * PAGE_SIZE;
        file.seek(offset);
        file.write(page.data());
    }

    public Page readPage(int pageNumber) throws IOException {
        int offset = pageNumber * PAGE_SIZE;
        byte[] data = new byte[PAGE_SIZE];
        file.seek(offset);
        file.readFully(data);
        Page page = new Page();
        page.write(0, data);
        return page;
    }

    public void close() throws IOException {
        file.close();
    }
}
