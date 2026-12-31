package com.jianzhang.journal.media.adapter.web;

import com.jianzhang.journal.media.port.PhotoUpload;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

/** Adapts multipart metadata and streams without reading or decoding the request body. */
public record MultipartPhotoUpload(MultipartFile file) implements PhotoUpload {
    /** Ignore empty form parts without opening any upload streams. */
    public static List<PhotoUpload> from(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        return files.stream().filter(file -> !file.isEmpty()).<PhotoUpload>map(MultipartPhotoUpload::new).toList();
    }

    @Override public long size() { return file.getSize(); }
    @Override public InputStream openStream() throws IOException { return file.getInputStream(); }
}
