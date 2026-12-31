package com.jianzhang.journal;

import com.jianzhang.journal.media.adapter.storage.DiskPhotoStorage;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class DiskPhotoStorageTest {
    private static PhotoUpload upload(String name,String filename,String contentType,byte[] bytes){return new MultipartPhotoUpload(new MockMultipartFile(name,filename,contentType,bytes));}

    @TempDir Path directory;
    byte[] png() throws Exception {
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(1200,600,BufferedImage.TYPE_INT_ARGB),"png",out);
        out.write("original-private-metadata".getBytes());return out.toByteArray();
    }
    DiskPhotoStorage storage(){return new DiskPhotoStorage(directory.resolve("photos"),32*1024*1024,0);}
    @Test void originalBytesAndHashSurviveReopeningWhileThumbnailIsSmall()throws Exception {
        byte[] original=png();var store=storage();var asset=store.store(upload("files","wrong.html","text/html",original));
        assertThat(asset.contentType()).isEqualTo("image/png");assertThat(asset.byteLength()).isEqualTo(original.length);
        assertThat(asset.sha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original)));
        assertThat(storage().read(asset,false)).isEqualTo(original);
        var thumb=ImageIO.read(new ByteArrayInputStream(store.read(asset,true)));
        assertThat(thumb.getWidth()).isEqualTo(480);assertThat(thumb.getHeight()).isEqualTo(240);
        assertThat(new String(store.read(asset,true),java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("original-private-metadata");
    }
    @Test void rejectsUnsupportedFormatsAndOversizedUploadsWithoutPublishing()throws Exception {
        var store=storage();assertThatThrownBy(()->store.store(upload("files","raw.heic","image/heic",new byte[]{0,1,2}))).isInstanceOf(ArchiveProblem.class);
        assertThatThrownBy(()->store.store(upload("files","large.png","image/png",new byte[8*1024*1024+1]))).isInstanceOf(ArchiveProblem.class);
        assertThat(store.isEmpty()).isTrue();
    }
    @Test void finiteQuotaAndFreeSpaceReserveFailBeforePublication()throws Exception {
        var quota=new DiskPhotoStorage(directory.resolve("quota"),10,0);
        assertThatThrownBy(()->quota.store(upload("files","x.png","image/png",png()))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("空间");
        assertThat(quota.isEmpty()).isTrue();
        var reserve=new DiskPhotoStorage(directory.resolve("reserve"),32*1024*1024,Long.MAX_VALUE);
        assertThatThrownBy(()->reserve.store(upload("files","x.png","image/png",png()))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("空间");
        assertThat(reserve.isEmpty()).isTrue();
    }
    @Test void rejectsSymlinkRootDirectoriesAndAssetFiles()throws Exception {
        Path real=Files.createDirectory(directory.resolve("real"));Files.createSymbolicLink(directory.resolve("link"),real);
        assertThatThrownBy(()->new DiskPhotoStorage(directory.resolve("link/photos"),32*1024*1024,0).store(upload("files","x.png","image/png",png()))).isInstanceOf(ArchiveProblem.class);
        var store=storage();var asset=store.store(upload("files","x.png","image/png",png()));
        Path original=store.root().resolve("originals").resolve(asset.id());Files.delete(original);Files.createSymbolicLink(original,real.resolve("secret"));
        assertThatThrownBy(()->store.read(asset,false)).isInstanceOf(ArchiveProblem.class);
        var traversal=new PhotoStorage.Asset("../secret","image/png",1,"0".repeat(64),1,"0".repeat(64));
        assertThatThrownBy(()->store.read(traversal,false)).isInstanceOf(ArchiveProblem.class);
    }
    @Test void detectsCorruptionAndNeverOverwritesPublishedAssets()throws Exception {
        var store=storage();byte[] original=png();var asset=store.store(upload("files","x.png","image/png",original));byte[] thumb=store.read(asset,true);
        assertThatThrownBy(()->store.restore(asset,original,thumb)).isInstanceOf(ArchiveProblem.class);
        Files.write(store.root().resolve("originals").resolve(asset.id()),new byte[]{42});
        assertThatThrownBy(()->store.read(asset,false)).isInstanceOf(ArchiveProblem.class);
    }
    @Test void emptyTargetCheckRejectsRegularFileRoot()throws Exception {
        Path file=directory.resolve("not-a-directory");Files.writeString(file,"fixture");
        assertThatThrownBy(()->new DiskPhotoStorage(file,32*1024*1024,0).isEmpty()).isInstanceOf(ArchiveProblem.class);
    }
    @Test void restoreVerifiesBytesBeforeWriting()throws Exception {
        var source=storage();byte[] original=png();var asset=source.store(upload("files","x.png","image/png",original));
        var target=new DiskPhotoStorage(directory.resolve("restored"),32*1024*1024,0);
        assertThatThrownBy(()->target.restore(asset,new byte[]{1},source.read(asset,true))).isInstanceOf(ArchiveProblem.class);
        assertThat(target.isEmpty()).isTrue();target.restore(asset,original,source.read(asset,true));assertThat(target.read(asset,false)).isEqualTo(original);
    }
    @Test void inventoryUsesStoragePortAndCountsUnreferencedAndStagingBytes() throws Exception {
        var disk=storage(); PhotoStorage port=disk;
        var asset=port.store(upload("files","x.png","image/png",png()));
        Files.writeString(disk.root().resolve("originals").resolve("unreferenced"),"retained");
        Files.writeString(disk.root().resolve("staging").resolve("upload-test.tmp"),"retained");
        var result=port.inventory(new String[]{asset.id()});
        assertThat(result.originalFiles()).isEqualTo(2);
        assertThat(result.thumbnailFiles()).isEqualTo(1);
        assertThat(result.unreferencedFiles()).isEqualTo(1);
        assertThat(result.stagingFiles()).isEqualTo(1);
        assertThat(port.description()).contains("photos");
        assertThat(Files.exists(disk.root().resolve("originals").resolve("unreferenced"))).isTrue();
    }

    @Test void publishedPhotoRemainsReadableWhileAnotherUploadWaits() throws Exception {
        var disk=storage();
        byte[] bytes=png();
        var asset=disk.store(upload("files","x.png","image/png",bytes));
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var jobs=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var pending=jobs.submit(()->disk.store(new PhotoUpload(){
                public long size(){return bytes.length;}
                public InputStream openStream() throws IOException {
                    entered.countDown();
                    try { if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IOException("test upload timed out"); }
                    catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
                    return new ByteArrayInputStream(bytes);
                }
            }));
            assertThat(entered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var reading=jobs.submit(()->disk.read(asset,false));
            try {assertThat(reading.get(2,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(bytes);}
            finally {release.countDown();}
            assertThat(pending.get(10,java.util.concurrent.TimeUnit.SECONDS)).isNotNull();
        } finally {release.countDown();jobs.shutdownNow();}
    }
}
