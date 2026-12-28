package com.jianzhang.journal;

import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** In-memory S3 SDK boundary is a model, not provider interoperability proof. */
class S3PhotoStorageModelTest {
    @TempDir Path directory;
    private static PhotoUpload upload(byte[] b){return new PhotoUpload(){
        public long size(){return b.length;}
        public InputStream openStream(){return new ByteArrayInputStream(b);}
    };}
    static class Model{
        final Map<String,byte[]> objects=new TreeMap<>();
        final Map<String,String> contentTypes=new TreeMap<>();
        boolean failThumbnail;
        @SuppressWarnings("unchecked")
        final S3Client client=mock(S3Client.class, call->{
            Object[] a=call.getArguments();
            switch(call.getMethod().getName()){
                case "headObject"->{
                    HeadObjectRequest.Builder b=HeadObjectRequest.builder();((Consumer<HeadObjectRequest.Builder>)a[0]).accept(b);
                    if(!objects.containsKey(b.build().key()))throw S3Exception.builder().statusCode(404).build();
                    return HeadObjectResponse.builder().build();
                }
                case "putObject"->{
                    PutObjectRequest.Builder b=PutObjectRequest.builder();((Consumer<PutObjectRequest.Builder>)a[0]).accept(b);
                    PutObjectRequest request=b.build();
                    if(!"*".equals(request.ifNoneMatch()))throw new AssertionError("Every object write must be no-replace");
                    if(failThumbnail&&request.key().contains("/thumbnails/"))throw S3Exception.builder().statusCode(503).build();
                    try(InputStream in=((RequestBody)a[1]).contentStreamProvider().newStream()){
                        if(objects.putIfAbsent(request.key(),in.readAllBytes())!=null)throw S3Exception.builder().statusCode(412).build();
                        contentTypes.put(request.key(),request.contentType());
                    }
                    return PutObjectResponse.builder().build();
                }
                case "getObject"->{
                    GetObjectRequest.Builder b=GetObjectRequest.builder();((Consumer<GetObjectRequest.Builder>)a[0]).accept(b);
                    byte[] data=objects.get(b.build().key());
                    if(data==null)throw S3Exception.builder().statusCode(404).build();
                    return new ResponseInputStream<>(GetObjectResponse.builder().contentLength((long)data.length).build(),new ByteArrayInputStream(data));
                }
                case "listObjectsV2Paginator"->{return new ListObjectsV2Iterable((S3Client)call.getMock(),(ListObjectsV2Request)a[0]);}
                case "listObjectsV2"->{
                    ListObjectsV2Request r;
                    if(a[0] instanceof Consumer<?>){var b=ListObjectsV2Request.builder();((Consumer<ListObjectsV2Request.Builder>)a[0]).accept(b);r=b.build();}
                    else r=(ListObjectsV2Request)a[0];
                    var found=objects.entrySet().stream().filter(e->e.getKey().startsWith(r.prefix()))
                        .limit(r.maxKeys()==null?Long.MAX_VALUE:r.maxKeys())
                        .map(e->S3Object.builder().key(e.getKey()).size((long)e.getValue().length).build()).toList();
                    return ListObjectsV2Response.builder().contents(found).isTruncated(false).build();
                }
                default->{return RETURNS_DEFAULTS.answer(call);}
            }
        });
        S3PhotoStorage store(long quota){return new S3PhotoStorage(client,"fixture-bucket","journal",quota);}
    }
    @Test void partialWriteRetainedAndCountsAgainstQuotaInsteadOfPublishingSuccessfulAsset()throws Exception{
        Model model=new Model();byte[] bytes=PhotoBackupTest.png(12);
        var storage=model.store(bytes.length*3L);
        model.failThumbnail=true;
        assertThatThrownBy(()->storage.store(upload(bytes))).isInstanceOf(ArchiveProblem.class);
        assertThat(model.objects.keySet()).hasSize(1).allMatch(k->k.startsWith("journal/originals/"));
        assertThat(storage.inventory(new String[0]).unreferencedFiles()).isEqualTo(1);
        assertThatThrownBy(()->model.store(bytes.length).store(upload(bytes))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("空间");
        assertThat(model.objects).hasSize(1);
    }
    @Test void portableDiskBackupRestoresThroughS3PortAndDoesNotChangeSource()throws Exception{
        var fixture=new PhotoBackupTest();fixture.directory=directory;
        var source=fixture.database();var disk=fixture.storage("original-disk");
        var asset=PhotoBackupTest.seedDisk(source,disk);
        Path snapshot=directory.resolve("source.zip");new DatabaseSnapshot(source,disk).write(snapshot);
        Model model=new Model();var objectStore=model.store(32*1024*1024);
        var target=fixture.database();
        new DatabaseSnapshot(target,objectStore).restore(snapshot,true);
        assertThat(objectStore.isEmpty()).isTrue();
        new DatabaseSnapshot(target,objectStore).restore(snapshot,false);
        assertThat(objectStore.read(asset,false)).isEqualTo(PhotoBackupTest.ORIGINAL);
        assertThat(objectStore.read(asset,true)).isEqualTo(PhotoBackupTest.THUMBNAIL);
        assertThat(disk.read(asset,false)).isEqualTo(PhotoBackupTest.ORIGINAL);
        assertThat(objectStore.inventory(new String[]{asset.id()}).unreferencedFiles()).isZero();
        assertThatThrownBy(()->objectStore.restore(asset,PhotoBackupTest.ORIGINAL,PhotoBackupTest.THUMBNAIL)).isInstanceOf(ArchiveProblem.class);
    }
    @Test void s3ConfigurationRejectsCleartextPublicEndpointAndMissingCredentials(){
        var config=new S3PhotoConfiguration();
        assertThatThrownBy(()->config.photoS3Client("http://example.com","us-east-1","test","test")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
        assertThatThrownBy(()->config.photoS3Client("https://example.com","us-east-1","","")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("credentials");
    }
}
