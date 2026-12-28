package com.jianzhang.journal;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import static org.assertj.core.api.Assertions.*;

/** Real iPhone fixture is pinned and verified by Java CI; no user photos enter this suite. */
class HeifPhotoTest {
    @TempDir Path directory;
    static byte[] iPhone()throws IOException{return Files.readAllBytes(Path.of(System.getenv("JOURNAL_HEIF_TEST_FILE")));}
    static MultipartPhotoUpload upload(byte[] bytes,String type){return new MultipartPhotoUpload(new MockMultipartFile("files","phone.heic",type,bytes));}

    @Test void malformedContentNeverBecomesAnImageByRenaming() {
        var file=upload("%PDF-1.7 not an image".getBytes(java.nio.charset.StandardCharsets.US_ASCII),"image/heic");
        assertThatThrownBy(()->new PhotoSanitizer().clean(file)).isInstanceOf(ArchiveProblem.class);
        assertThat(HeifPreview.candidate(new byte[32])).isFalse();
        byte[] avif=ByteBuffer.allocate(24).putInt(24).put("ftypavif".getBytes()).putInt(0).put("mif1avif".getBytes()).array();
        assertThat(HeifPreview.candidate(avif)).isFalse();
        byte[] sequence=ByteBuffer.allocate(24).putInt(24).put("ftypmsf1".getBytes()).putInt(0).put("mif1hevc".getBytes()).array();
        assertThat(HeifPreview.candidate(sequence)).isFalse();
    }

    @Test void pngStillWorksWithoutNativeDependency()throws Exception {
        String previous=System.getProperty("journal.heif.decoder");
        try{
            System.setProperty("journal.heif.decoder",directory.resolve("missing-decoder").toString());
            var stored=new DiskPhotoStorage(directory.resolve("png"),64L*1024*1024,0).store(upload(PhotoBackupTest.png(12),"image/png"));
            assertThat(stored.contentType()).isEqualTo("image/png");
        }finally{if(previous==null)System.clearProperty("journal.heif.decoder");else System.setProperty("journal.heif.decoder",previous);}
    }

    @Test @EnabledIfEnvironmentVariable(named="JOURNAL_HEIF_TEST_FILE",matches=".+")
    void preservesIPhoneOriginalAndDerivesJpegForBothStoragePorts()throws Exception {
        byte[] bytes=iPhone();assertThat(HeifPreview.candidate(bytes)).isTrue();
        var disk=new DiskPhotoStorage(directory.resolve("originals"),64L*1024*1024,0);
        var asset=disk.store(upload(bytes,"application/octet-stream"));
        assertThat(asset.contentType()).isEqualTo("image/heic");
        assertThat(disk.read(asset,false)).containsExactly(bytes);
        byte[] jpeg=disk.read(asset,true);
        assertPreview(jpeg);
        var model=new S3PhotoStorageModelTest.Model();var objectStore=model.store(64L*1024*1024);
        var cloud=objectStore.store(upload(bytes,null));
        assertThat(cloud.contentType()).isEqualTo("image/heic");
        assertThat(objectStore.read(cloud,false)).containsExactly(bytes);
        assertPreview(objectStore.read(cloud,true));
        assertThat(model.contentTypes.get("journal/originals/"+cloud.id())).isEqualTo("image/heic");
        assertThat(model.contentTypes.get("journal/thumbnails/"+cloud.id())).isEqualTo("image/jpeg");
        // Same valid HEVC image with generic still-HEIF brands and no HEIC brand.
        byte[] generic=bytes.clone();int size=ByteBuffer.wrap(generic,0,4).getInt();
        for(int offset=8;offset<size;offset+=4)if(offset!=12&&Set.of("heic","heix","heim","heis").contains(new String(generic,offset,4,java.nio.charset.StandardCharsets.US_ASCII)))
            System.arraycopy("mif1".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,generic,offset,4);
        var genericAsset=disk.store(upload(generic,"image/heif"));
        assertThat(genericAsset.contentType()).isEqualTo("image/heif");
        assertThat(disk.read(genericAsset,false)).containsExactly(generic);
        assertPreview(disk.read(genericAsset,true));
    }

    @Test @EnabledIfEnvironmentVariable(named="JOURNAL_HEIF_TEST_FILE",matches=".+")
    void authenticatesHeifOriginalAndJpegDerivativeInBackupAndExport()throws Exception {
        var fixture=new PhotoBackupTest();fixture.directory=directory;
        var source=fixture.database();MemoryBackupTest.seed(source);
        var disk=fixture.storage("source");
        byte[] bytes=iPhone();var asset=disk.store(upload(bytes,null));byte[] preview=disk.read(asset,true);
        String photo=MemoryBackupTest.id("heif-photo");
        source.update("INSERT INTO photo_assets(id,content_type,byte_length,sha256,thumbnail_length,thumbnail_sha256) VALUES(?,?,?,?,?,?)",
            asset.id(),asset.contentType(),asset.byteLength(),asset.sha256(),asset.thumbnailLength(),asset.thumbnailSha256());
        source.update("INSERT INTO photos(id,entry_id,content_type,asset_id) VALUES(?,?,?,?)",photo,MemoryBackupTest.ENTRY,asset.contentType(),asset.id());
        var encrypted=directory.resolve("heif-archive.jzb");char[] pass="synthetic private backup passphrase".toCharArray();
        new EncryptedSnapshot(source,disk).write(encrypted,pass);
        var target=fixture.database();var restored=fixture.storage("target");
        new EncryptedSnapshot(target,restored).restore(encrypted,pass,true);
        assertThat(restored.isEmpty()).isTrue();
        new EncryptedSnapshot(target,restored).restore(encrypted,pass,false);
        assertThat(restored.read(asset,false)).containsExactly(bytes);
        assertThat(restored.read(asset,true)).containsExactly(preview);
        assertThat(disk.read(asset,false)).containsExactly(bytes);
        var out=new ByteArrayOutputStream();new ExportService(target,restored).write(MemoryBackupTest.OWNER,out);
        assertThat(MemoryBackupTest.unzip(out.toByteArray()).get("photos/"+MemoryBackupTest.ENTRY+"/"+photo+".heic")).containsExactly(bytes);
    }

    @Test @EnabledIfEnvironmentVariable(named="JOURNAL_HEIF_TEST_FILE",matches=".+")
    void refusesMalformedAndExcessiveDimensionsWithoutPublishingAssets()throws Exception {
        byte[] bytes=iPhone();
        var disk=new DiskPhotoStorage(directory.resolve("empty"),64L*1024*1024,0);
        byte[] truncated=Arrays.copyOf(bytes,64);
        assertThatThrownBy(()->disk.store(upload(truncated,"image/heic"))).isInstanceOf(ArchiveProblem.class);
        byte[] large=bytes.clone();int patched=0;
        for(int n=4;n+16<large.length;n++)if(large[n]=='i'&&large[n+1]=='s'&&large[n+2]=='p'&&large[n+3]=='e'
                &&ByteBuffer.wrap(large,n-4,4).getInt()==20){
            ByteBuffer.wrap(large,n+8,4).putInt(20001);patched++;
        }
        assertThat(patched).isPositive();
        assertThatThrownBy(()->disk.store(upload(large,"image/heic"))).isInstanceOf(ArchiveProblem.class);
        assertThat(disk.isEmpty()).isTrue();
    }

    static void assertPreview(byte[] jpeg)throws Exception {
        assertThat(jpeg[0]).isEqualTo((byte)0xff);assertThat(jpeg[1]).isEqualTo((byte)0xd8);
        var image=ImageIO.read(new ByteArrayInputStream(jpeg));assertThat(image).isNotNull();
        // Camera sample is a portrait image; libheif applies container transforms.
        assertThat(image.getWidth()).isEqualTo(1200);assertThat(image.getHeight()).isEqualTo(1600);
        var metadata=com.drew.imaging.ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg));
        assertThat(metadata.getFirstDirectoryOfType(com.drew.metadata.exif.ExifIFD0Directory.class)).isNull();
    }
}
