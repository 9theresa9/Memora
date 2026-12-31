package com.jianzhang.journal;

import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class PhotoUploadBoundaryTest {
    @Test void actualStreamLengthIsBoundedEvenWhenDeclaredSizeIsWrong() {
        AtomicInteger consumed = new AtomicInteger();
        PhotoUpload upload = new PhotoUpload() {
            public long size() { return 1; }
            public InputStream openStream() {
                return new InputStream() {
                    public int read() { consumed.incrementAndGet(); return 0; }
                };
            }
        };
        assertThatThrownBy(() -> new PhotoSanitizer().clean(upload))
            .isInstanceOfSatisfying(ArchiveProblem.class, error -> {
                assertThat(error.status()).isEqualTo(400);
                assertThat(error).hasMessageContaining("8 MiB");
            });
        assertThat(consumed).hasValue(8 * 1024 * 1024 + 1);
    }

    @Test void streamOpenFailureKeepsTheExistingInvalidPhotoResponse() {
        PhotoUpload upload = new PhotoUpload() {
            public long size() { return 1; }
            public InputStream openStream() throws IOException { throw new IOException("private-path"); }
        };
        assertThatThrownBy(() -> new PhotoSanitizer().clean(upload))
            .isInstanceOfSatisfying(ArchiveProblem.class, error -> {
                assertThat(error.status()).isEqualTo(400);
                assertThat(error).hasMessageContaining("JPEG").hasMessageContaining("PNG")
                    .hasMessageNotContaining("private-path");
            });
    }

    @Test void multipartAdapterOpensTheRealStreamWithoutEagerBuffering() throws Exception {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB), "png", encoded);
        AtomicInteger opens = new AtomicInteger();
        var multipart = new MockMultipartFile("files", "renamed.html", "text/html", encoded.toByteArray()) {
            @Override public byte[] getBytes() { throw new AssertionError("Do not eagerly buffer multipart data"); }
            @Override public InputStream getInputStream() throws IOException {
                opens.incrementAndGet(); return super.getInputStream();
            }
        };
        var empty = new MockMultipartFile("files", new byte[0]);
        assertThat(MultipartPhotoUpload.from(null)).isEmpty();
        var uploads = MultipartPhotoUpload.from(List.of(empty, multipart, empty));
        assertThat(uploads).hasSize(1);
        var upload = uploads.getFirst();
        assertThat(upload.size()).isEqualTo(encoded.size());
        assertThat(opens).hasValue(0);
        var result = new PhotoSanitizer().clean(upload);
        assertThat(opens).hasValue(1);
        assertThat(result.contentType()).isEqualTo("image/png");
        assertThat(ImageIO.read(new ByteArrayInputStream(result.bytes()))).isNotNull();
    }
}
