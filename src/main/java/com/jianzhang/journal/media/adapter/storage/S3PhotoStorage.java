package com.jianzhang.journal.media.adapter.storage;

import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.application.PhotoTypes;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.Sha256;

import java.io.*;
import java.util.*;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;

/** Private immutable objects, for a single writer and a dedicated bucket/prefix.
 * Failed or uncertain writes are retained and counted, just as with the disk store.
 */
public final class S3PhotoStorage implements PhotoStorage {
    private static final int MAX_BYTES=8*1024*1024;
    private final S3Client client;
    private final String bucket,prefix;
    private final long quota;
    private final PhotoSanitizer sanitizer=new PhotoSanitizer();
    public S3PhotoStorage(S3Client client,String bucket,String prefix,long quota){
        if(bucket==null||!bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")||
            prefix==null||!prefix.matches("[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*")||quota<=0)
            throw new IllegalArgumentException("S3 requires a valid dedicated bucket, nonempty safe prefix and positive quota");
        this.client=Objects.requireNonNull(client);this.bucket=bucket;this.prefix=prefix+"/";this.quota=quota;
    }
    @Override public String description(){return "s3://"+bucket+"/"+prefix;}
    @Override public synchronized Asset store(PhotoUpload upload){
        if(upload.size()>MAX_BYTES)throw new ArchiveProblem(400,"单张照片不能超过 8 MiB。");
        try(InputStream input=upload.openStream()){
            byte[] original=input.readNBytes(MAX_BYTES+1);
            if(original.length>MAX_BYTES)throw new ArchiveProblem(400,"单张照片不能超过 8 MiB。");
            var prepared=sanitizer.prepareThumbnail(original);var thumbnail=prepared.preview();
            Asset asset=new Asset(UUID.randomUUID().toString(),prepared.originalContentType(),original.length,Sha256.hex(original),thumbnail.bytes().length,Sha256.hex(thumbnail.bytes()));
            publish(asset,original,thumbnail.bytes());
            return asset;
        }catch(IOException|SdkException e){throw unavailable();}
    }
    @Override public synchronized byte[] read(Asset asset,boolean thumbnail){
        validate(asset);
        long length=thumbnail?asset.thumbnailLength():asset.byteLength();
        try(var stream=client.getObject(r->r.bucket(bucket).key(key(thumbnail?"thumbnails":"originals",asset.id())))){
            if(!Objects.equals(stream.response().contentLength(),length)){stream.abort();throw unavailable();}
            byte[] bytes=stream.readNBytes(MAX_BYTES+1);
            if(bytes.length>MAX_BYTES){stream.abort();throw unavailable();}
            verify(bytes,length,thumbnail?asset.thumbnailSha256():asset.sha256());return bytes;
        }catch(IOException|SdkException e){throw unavailable();}
    }
    @Override public synchronized void restore(Asset asset,byte[] original,byte[] thumbnail){
        validate(asset);verify(original,asset.byteLength(),asset.sha256());verify(thumbnail,asset.thumbnailLength(),asset.thumbnailSha256());
        try{publish(asset,original,thumbnail);}catch(SdkException e){throw unavailable();}
    }
    private void publish(Asset asset,byte[] original,byte[] thumbnail){
        validate(asset);
        String first=key("originals",asset.id()),second=key("thumbnails",asset.id());
        // Check both before any write. Conditional PUT rejects a same-key collision
        // at the storage provider; do not use a provider which ignores If-None-Match.
        if(exists(first)||exists(second))throw unavailable();
        capacity((long)original.length+thumbnail.length);
        put(first,original,asset.contentType());put(second,thumbnail,PhotoTypes.thumbnail(asset.contentType()));
    }
    private boolean exists(String key){
        try{client.headObject(r->r.bucket(bucket).key(key));return true;}
        catch(S3Exception e){if(e.statusCode()==404)return false;throw e;}
    }
    private void put(String key,byte[] bytes,String type){
        client.putObject(r->r.bucket(bucket).key(key).contentType(type).ifNoneMatch("*"),RequestBody.fromBytes(bytes));
    }
    private ListObjectsV2Request list(){return ListObjectsV2Request.builder().bucket(bucket).prefix(prefix).build();}
    private void capacity(long extra){
        long used=0;
        for(var object:client.listObjectsV2Paginator(list()).contents()){
            long size=object.size();if(size<0||size>quota-used)throw full();used+=size;
        }
        if(extra>quota-used)throw full();
    }
    @Override public synchronized boolean isEmpty(){
        try{return client.listObjectsV2(r->r.bucket(bucket).prefix(prefix).maxKeys(1)).contents().isEmpty();}
        catch(SdkException e){throw unavailable();}
    }
    @Override public synchronized Inventory inventory(String[] knownIds)throws IOException{
        Set<String> known=new HashSet<>(Arrays.asList(knownIds));
        long originals=0,thumbnails=0,unknown=0,staging=0;
        try{
            for(var object:client.listObjectsV2Paginator(list()).contents()){
                String[] parts=object.key().substring(prefix.length()).split("/",-1);
                if(parts.length!=2){unknown++;continue;}
                switch(parts[0]){
                    case "originals"->originals++;
                    case "thumbnails"->thumbnails++;
                    case "staging"->{staging++;continue;}
                    default->{unknown++;continue;}
                }
                if(!known.contains(parts[1]))unknown++;
            }
            return new Inventory(originals,thumbnails,unknown,staging);
        }catch(SdkException e){throw new IOException("Could not inventory private photo storage",e);}
    }
    private String key(String kind,String id){
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw unavailable();
        return prefix+kind+"/"+id;
    }
    private void validate(Asset a){
        if(a==null||a.contentType()==null||!PhotoTypes.supported(a.contentType())||
            a.byteLength()<1||a.byteLength()>MAX_BYTES||a.thumbnailLength()<1||a.thumbnailLength()>MAX_BYTES||
            a.sha256()==null||!a.sha256().matches("[0-9a-f]{64}")||
            a.thumbnailSha256()==null||!a.thumbnailSha256().matches("[0-9a-f]{64}"))throw unavailable();
        key("originals",a.id());
    }
    private static void verify(byte[] b,long n,String h){if(b==null||b.length!=n||!Sha256.hex(b).equals(h))throw unavailable();}
    private static ArchiveProblem full(){return new ArchiveProblem(503,"照片存储空间不足或已达到容量上限，请联系管理员后重试。");}
    private static ArchiveProblem unavailable(){return new ArchiveProblem(503,"照片文件无法安全读取或保存，请联系管理员核验。原记录仍会保留。");}
}
