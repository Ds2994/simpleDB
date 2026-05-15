package com.deadsec.simpledb.backend.storage.buffer;

import java.util.Objects;

/**
 * Represents a key for Page Table Hash Map
 * @param fileName  Name of the file where the table is located
 * @param pageId    Page ID representing the exact page number
 */
public record BufferTag(String fileName, int pageId) {

}