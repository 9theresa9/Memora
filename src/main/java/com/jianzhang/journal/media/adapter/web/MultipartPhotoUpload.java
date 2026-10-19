package com.jianzhang.journal.media.adapter.web;

import com.jianzhang.journal.media.port.PhotoUpload;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.web.multipart.MultipartFile;

/** Adapts multipart metadata and streams without reading or decoding the request body. */
public record MultipartPhotoUpload(MultipartFile file) implements PhotoUpload {
    @Override public long size() { return file.getSize(); }
    @Override public InputStream openStream() throws IOException { return file.getInputStream(); }
}
