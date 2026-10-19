package com.jianzhang.journal.media.port;

import java.io.IOException;
import java.io.InputStream;

/** A declared length and a bounded consumer-owned stream, independent of HTTP multipart types. */
public interface PhotoUpload {
    long size();
    InputStream openStream() throws IOException;
}
