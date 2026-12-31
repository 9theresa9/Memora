package com.jianzhang.journal;

import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class PhotoValidationTest {
    private static PhotoUpload upload(String name,String filename,String contentType,byte[] bytes){return new MultipartPhotoUpload(new MockMultipartFile(name,filename,contentType,bytes));}

    private final PhotoSanitizer sanitizer=new PhotoSanitizer();
    byte[] png()throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(10,10,BufferedImage.TYPE_INT_ARGB),"png",out);return out.toByteArray();}
    @Test void oversizedInputRejected(){assertThatThrownBy(()->sanitizer.clean(upload("files","large.png","image/png",new byte[8*1024*1024+1]))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("8 MiB");}
    @Test void excessiveDimensionsRejectedBeforeDecode()throws Exception{
        byte[] bytes=png();ByteBuffer.wrap(bytes,16,4).putInt(20000);CRC32 crc=new CRC32();crc.update(bytes,12,17);ByteBuffer.wrap(bytes,29,4).putInt((int)crc.getValue());
        assertThatThrownBy(()->sanitizer.clean(upload("files","huge.png","image/png",bytes))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("尺寸");
    }
    @Test void metadataAndTrailingBytesAreDiscarded()throws Exception{
        byte[] bytes=png();ByteArrayOutputStream source=new ByteArrayOutputStream();source.write(bytes);source.write("private-location-and-exif-test".getBytes());
        var clean=sanitizer.clean(upload("files","renamed.html","text/html",source.toByteArray()));
        assertThat(new String(clean.bytes(),java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("private-location-and-exif-test");assertThat(clean.contentType()).isEqualTo("image/png");assertThat(ImageIO.read(new ByteArrayInputStream(clean.bytes()))).isNotNull();
    }
}
