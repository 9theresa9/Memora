package com.jianzhang.journal.media.adapter.storage;

import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.application.PhotoTypes;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.Sha256;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Single-instance private store. Published bytes are never removed on database rollback or uncertain commit. */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="journal.photos.backend",havingValue="disk",matchIfMissing=true)
public final class DiskPhotoStorage implements PhotoStorage {
    public static final long DEFAULT_QUOTA=10L*1024*1024*1024, DEFAULT_RESERVE=256L*1024*1024;
    private static final int MAX_BYTES=8*1024*1024;
    private final Path root;private final long quota,reserve;private final PhotoSanitizer sanitizer=new PhotoSanitizer();
    @Autowired public DiskPhotoStorage(@Value("${journal.photos.directory:./data/photos}") String root,
            @Value("${journal.photos.quota-bytes:10737418240}") long quota,@Value("${journal.photos.reserve-bytes:268435456}") long reserve){this(Path.of(root),quota,reserve);}
    public DiskPhotoStorage(Path root,long quota,long reserve){
        if(quota<=0||reserve<0)throw new IllegalArgumentException("Photo quota must be finite and positive; reserve must be nonnegative");
        this.root=root.toAbsolutePath().normalize();this.quota=quota;this.reserve=reserve;
    }
    public static DiskPhotoStorage defaults(){return new DiskPhotoStorage(Path.of(System.getenv().getOrDefault("JOURNAL_PHOTO_DIR","./data/photos")),DEFAULT_QUOTA,DEFAULT_RESERVE);}
    public Path root(){return root;}
    @Override public String description(){return root.toString();}
    @Override public synchronized Asset store(PhotoUpload file){
        if(file.size()>MAX_BYTES)throw new ArchiveProblem(400,"单张照片不能超过 8 MiB。");
        Path staged=null,thumbnail=null;
        try{
            initialize();capacity(Math.min(MAX_BYTES,Math.max(0,file.size()))+512*1024L);
            staged=temporary();MessageDigest digest=Sha256.newDigest();long count=0;
            try(InputStream input=file.openStream();OutputStream output=Files.newOutputStream(staged,LinkOption.NOFOLLOW_LINKS)){
                byte[] buffer=new byte[65536];int n;while((n=input.read(buffer))!=-1){count+=n;if(count>MAX_BYTES)throw new ArchiveProblem(400,"单张照片不能超过 8 MiB。");digest.update(buffer,0,n);output.write(buffer,0,n);}
            }
            var prepared=sanitizer.prepareThumbnail(staged);var preview=prepared.preview();thumbnail=temporary();Files.write(thumbnail,preview.bytes(),LinkOption.NOFOLLOW_LINKS);
            // Staging already counts toward the finite quota; reserve must still remain after publication.
            capacity(0);String id=UUID.randomUUID().toString();
            Asset asset=new Asset(id,prepared.originalContentType(),count,HexFormat.of().formatHex(digest.digest()),preview.bytes().length,Sha256.hex(preview.bytes()));
            publish(staged,path("originals",id));publish(thumbnail,path("thumbnails",id));return asset;
        }catch(ArchiveProblem e){throw e;}catch(IOException e){throw unavailable();}finally{removeTemporary(staged);removeTemporary(thumbnail);}
    }
    // Published assets are immutable; a concurrent upload does not need to block verified reads.
    @Override public byte[] read(Asset asset,boolean thumbnail){
        validate(asset);try{
            checkAncestors(root);Path file=path(thumbnail?"thumbnails":"originals",asset.id());
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw unavailable();
            long length=thumbnail?asset.thumbnailLength():asset.byteLength();if(Files.size(file)!=length)throw unavailable();
            byte[] bytes;try(InputStream input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){bytes=input.readNBytes(MAX_BYTES+1);}
            verify(bytes,length,thumbnail?asset.thumbnailSha256():asset.sha256());return bytes;
        }catch(IOException e){throw unavailable();}
    }
    @Override public synchronized void restore(Asset asset,byte[] original,byte[] thumbnail){
        validate(asset);verify(original,asset.byteLength(),asset.sha256());verify(thumbnail,asset.thumbnailLength(),asset.thumbnailSha256());
        Path first=null,second=null;try{
            initialize();Path originalPath=path("originals",asset.id()),thumbnailPath=path("thumbnails",asset.id());
            if(Files.exists(originalPath,LinkOption.NOFOLLOW_LINKS)||Files.exists(thumbnailPath,LinkOption.NOFOLLOW_LINKS))throw unavailable();
            capacity((long)original.length+thumbnail.length);first=temporary();second=temporary();
            Files.write(first,original,LinkOption.NOFOLLOW_LINKS);Files.write(second,thumbnail,LinkOption.NOFOLLOW_LINKS);
            publish(first,originalPath);publish(second,thumbnailPath);
        }catch(IOException e){throw unavailable();}finally{removeTemporary(first);removeTemporary(second);}
    }
    @Override public synchronized boolean isEmpty(){
        try{checkAncestors(root);if(!Files.exists(root,LinkOption.NOFOLLOW_LINKS))return true;if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw unavailable();
            try(var paths=Files.walk(root)){return paths.noneMatch(p->!p.equals(root)&&!Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS));}
        }catch(IOException e){throw unavailable();}
    }
    @Override public synchronized Inventory inventory(String[] knownIds)throws IOException{
        Set<String> known=new HashSet<>(Arrays.asList(knownIds));
        long originals=0,thumbnails=0,unknown=0,staging=0;
        checkAncestors(root);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)){
            if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Photo root is not a directory");
            try(var paths=Files.walk(root)){
                var iterator=paths.iterator();
                while(iterator.hasNext()){
                    Path file=iterator.next();
                    if(Files.isSymbolicLink(file))throw new IOException("Photo inventory refuses symlinks");
                    if(Files.isDirectory(file,LinkOption.NOFOLLOW_LINKS))continue;
                    Path relative=root.relativize(file);if(relative.getNameCount()!=2){unknown++;continue;}
                    String kind=relative.getName(0).toString(),id=relative.getName(1).toString();
                    if(kind.equals("originals"))originals++;
                    else if(kind.equals("thumbnails"))thumbnails++;
                    else if(kind.equals("staging")){staging++;continue;}
                    else {unknown++;continue;}
                    if(!known.contains(id))unknown++;
                }
            }
        }
        return new Inventory(originals,thumbnails,unknown,staging);
    }
    private void initialize()throws IOException{
        privateDirectory(root);for(String name:List.of("originals","thumbnails","staging"))privateDirectory(root.resolve(name));
    }
    private void privateDirectory(Path directory)throws IOException{
        checkAncestors(directory);if(!Files.exists(directory,LinkOption.NOFOLLOW_LINKS)){
            Path parent=directory.getParent();if(parent!=null&&!Files.exists(parent,LinkOption.NOFOLLOW_LINKS))privateDirectory(parent);
            Files.createDirectory(directory,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            // Persist the parent->new-directory link before a database row may reference bytes below it.
            forceDirectory(parent);
        }
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)||!Files.getFileStore(directory).supportsFileAttributeView("posix"))throw unavailable();
        if(!Files.getPosixFilePermissions(directory).equals(PosixFilePermissions.fromString("rwx------")))throw new ArchiveProblem(503,"照片目录需要专用的 0700 权限，请联系管理员。");
    }
    private static void checkAncestors(Path path)throws IOException{
        for(Path current=path;current!=null;current=current.getParent())if(Files.isSymbolicLink(current))throw unavailable();
    }
    private Path path(String category,String id)throws IOException{
        if(!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw unavailable();
        Path path=root.resolve(category).resolve(id);checkAncestors(path);return path;
    }
    private Path temporary()throws IOException{return Files.createTempFile(root.resolve("staging"),"upload-",".tmp",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));}
    private void capacity(long additional)throws IOException{
        long used=0;try(var paths=Files.walk(root)){var iterator=paths.iterator();while(iterator.hasNext()){
            Path path=iterator.next();
            if(Files.isSymbolicLink(path))throw unavailable();if(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)){long length=Files.size(path);if(length>quota-used)throw full();used+=length;}
        }}
        long usable=Files.getFileStore(root).getUsableSpace();
        if(additional>quota-used||usable<reserve||additional>usable-reserve)throw full();
    }
    private static void publish(Path temporary,Path target)throws IOException{
        try(FileChannel channel=FileChannel.open(temporary,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){channel.force(true);}
        // An atomic no-replace hard link prevents UUID collisions from overwriting any existing file.
        Files.createLink(target,temporary);forceDirectory(target.getParent());
    }
    private static void forceDirectory(Path path)throws IOException{if(path!=null)try(FileChannel directory=FileChannel.open(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){directory.force(true);}}
    private static void removeTemporary(Path path){if(path!=null)try{Files.deleteIfExists(path);}catch(IOException ignored){/* Orphan staging bytes remain counted against quota. */}}
    private static void validate(Asset asset){
        if(asset==null||!PhotoTypes.supported(asset.contentType())||asset.byteLength()<1||asset.byteLength()>MAX_BYTES||asset.thumbnailLength()<1||asset.thumbnailLength()>MAX_BYTES||asset.sha256()==null||!asset.sha256().matches("[0-9a-f]{64}")||asset.thumbnailSha256()==null||!asset.thumbnailSha256().matches("[0-9a-f]{64}"))throw unavailable();
    }
    private static void verify(byte[] bytes,long length,String hash){if(bytes.length!=length||!Sha256.hex(bytes).equals(hash))throw unavailable();}
    private static ArchiveProblem full(){return new ArchiveProblem(503,"照片存储空间不足或已达到容量上限，请联系管理员后重试。");}
    private static ArchiveProblem unavailable(){return new ArchiveProblem(503,"照片文件无法安全读取或保存，请联系管理员核验。原记录仍会保留。");}
}
