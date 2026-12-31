package com.jianzhang.journal;

import com.jianzhang.journal.backup.DatabaseSnapshot;
import com.jianzhang.journal.media.adapter.storage.S3PhotoStorage;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import static org.assertj.core.api.Assertions.*;

/** Real S3-compatible isolated endpoint, only enabled with an explicitly supplied test server. */
@EnabledIfEnvironmentVariable(named="JOURNAL_TEST_S3_ENDPOINT",matches=".+")
class S3PhotoStorageTest {
    private S3Client s3;
    private String bucket;
    @BeforeEach void createIsolatedBucket(){
        URI endpoint=URI.create(System.getenv("JOURNAL_TEST_S3_ENDPOINT"));
        // This suite is deliberately blocked from non-loopback services.
        if(!"127.0.0.1".equals(endpoint.getHost()) && !"localhost".equals(endpoint.getHost()))
            throw new IllegalArgumentException("S3 integration tests require a dedicated local endpoint");
        s3=S3Client.builder().endpointOverride(endpoint).forcePathStyle(true).region(Region.US_EAST_1)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                System.getenv().getOrDefault("JOURNAL_TEST_S3_KEY","test-access"),
                System.getenv().getOrDefault("JOURNAL_TEST_S3_SECRET","test-secret")))).build();
        bucket="journal-test-"+UUID.randomUUID();
        s3.createBucket(b->b.bucket(bucket));
    }
    @AfterEach void close(){if(s3!=null)s3.close();}
    private S3PhotoStorage store(){return new S3PhotoStorage(s3,bucket,"journal-test",32*1024*1024);}
    private static byte[] png()throws IOException{
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(1200,600,BufferedImage.TYPE_INT_ARGB),"png",out);
        out.write("synthetic-private-metadata".getBytes());return out.toByteArray();
    }
    private static PhotoUpload upload(byte[] b){return new PhotoUpload(){
        public long size(){return b.length;}public InputStream openStream(){return new ByteArrayInputStream(b);}
    };}
    @Test void preservesOriginalThumbnailAndInventoryAcrossReopening()throws Exception{
        byte[] bytes=png();var first=store();assertThat(first.isEmpty()).isTrue();var asset=first.store(upload(bytes));
        var reopened=store();assertThat(reopened.read(asset,false)).isEqualTo(bytes);
        var image=ImageIO.read(new ByteArrayInputStream(reopened.read(asset,true)));
        assertThat(image.getWidth()).isEqualTo(480);assertThat(image.getHeight()).isEqualTo(240);
        var inventory=reopened.inventory(new String[]{asset.id()});
        assertThat(inventory.originalFiles()).isEqualTo(1);assertThat(inventory.thumbnailFiles()).isEqualTo(1);
        assertThat(inventory.unreferencedFiles()).isZero();assertThat(reopened.isEmpty()).isFalse();
    }
    @Test void rejectsOverwritingCorruptionAndInvalidIds()throws Exception{
        var first=store();byte[] bytes=png();var asset=first.store(upload(bytes));byte[] thumb=first.read(asset,true);
        assertThatThrownBy(()->first.restore(asset,bytes,thumb)).isInstanceOf(ArchiveProblem.class);
        assertThat(first.read(asset,false)).isEqualTo(bytes);
        s3.putObject(r->r.bucket(bucket).key("journal-test/originals/"+asset.id()),RequestBody.fromBytes(new byte[]{42}));
        assertThatThrownBy(()->first.read(asset,false)).isInstanceOf(ArchiveProblem.class);
        var bad=new PhotoStorage.Asset("../escape","image/png",1,"0".repeat(64),1,"0".repeat(64));
        assertThatThrownBy(()->first.read(bad,false)).isInstanceOf(ArchiveProblem.class);
    }
    @Test void finiteQuotaAndInvalidUploadLeaveTargetEmpty()throws Exception{
        var first=new S3PhotoStorage(s3,bucket,"journal-test",10);
        assertThatThrownBy(()->first.store(upload(png()))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("空间");
        assertThatThrownBy(()->first.store(upload(new byte[]{0,1,2}))).isInstanceOf(ArchiveProblem.class);
        assertThat(first.isEmpty()).isTrue();
    }
    @Test void restoreToEmptyPrefixVerifiesBothByteHashes()throws Exception{
        var first=store();byte[] bytes=png();var asset=first.store(upload(bytes));byte[] thumb=first.read(asset,true);
        var target=new S3PhotoStorage(s3,bucket,"restore-test",32*1024*1024);
        assertThatThrownBy(()->target.restore(asset,new byte[]{42},thumb)).isInstanceOf(ArchiveProblem.class);
        assertThat(target.isEmpty()).isTrue();target.restore(asset,bytes,thumb);
        assertThat(target.read(asset,false)).isEqualTo(bytes);assertThat(target.read(asset,true)).isEqualTo(thumb);
    }
    @Test void portableDiskSnapshotRestoresToRealS3WithSameAssets(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory)throws Exception{
        var fixture=new PhotoBackupTest();fixture.directory=directory;
        var source=fixture.database();var disk=fixture.storage("source");var asset=PhotoBackupTest.seedDisk(source,disk);
        var backup=directory.resolve("portable.zip");new DatabaseSnapshot(source,disk).write(backup);
        var target=fixture.database();var objects=store();new DatabaseSnapshot(target,objects).restore(backup,true);
        assertThat(objects.isEmpty()).isTrue();
        new DatabaseSnapshot(target,objects).restore(backup,false);
        assertThat(objects.read(asset,false)).isEqualTo(PhotoBackupTest.ORIGINAL);
        assertThat(objects.read(asset,true)).isEqualTo(PhotoBackupTest.THUMBNAIL);
        assertThat(disk.read(asset,false)).isEqualTo(PhotoBackupTest.ORIGINAL);
    }
    @Test void providerEnforcesConditionalPutInsteadOfOverwriting()throws Exception{
        String key="provider-check/conditional-write";
        byte[] first=new byte[]{1,2,3};
        s3.putObject(r->r.bucket(bucket).key(key).ifNoneMatch("*"),RequestBody.fromBytes(first));
        assertThatThrownBy(()->s3.putObject(r->r.bucket(bucket).key(key).ifNoneMatch("*"),RequestBody.fromBytes(new byte[]{9})))
            .isInstanceOf(software.amazon.awssdk.services.s3.model.S3Exception.class);
        assertThat(s3.getObjectAsBytes(r->r.bucket(bucket).key(key)).asByteArray()).isEqualTo(first);
    }
}
