package com.jianzhang.journal.media.port;

import java.io.IOException;

/** Immutable private assets. Publishing never implies that the database transaction committed. */
public interface PhotoStorage {
    record Asset(String id,String contentType,long byteLength,String sha256,long thumbnailLength,String thumbnailSha256) {}
    Asset store(PhotoUpload file);
    byte[] read(Asset asset,boolean thumbnail);
    void restore(Asset asset,byte[] original,byte[] thumbnail);
    boolean isEmpty();
    record Inventory(long originalFiles,long thumbnailFiles,long unreferencedFiles,long stagingFiles) {}
    Inventory inventory(String[] knownIds) throws IOException;
    String description();
}
