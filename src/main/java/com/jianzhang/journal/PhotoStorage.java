package com.jianzhang.journal;

import java.nio.file.Path;
import org.springframework.web.multipart.MultipartFile;

/** Immutable private assets. Publishing never implies that the database transaction committed. */
public interface PhotoStorage {
    record Asset(String id,String contentType,long byteLength,String sha256,long thumbnailLength,String thumbnailSha256) {}
    Asset store(MultipartFile file);
    byte[] read(Asset asset,boolean thumbnail);
    void restore(Asset asset,byte[] original,byte[] thumbnail);
    boolean isEmpty();
    Path root();
}
