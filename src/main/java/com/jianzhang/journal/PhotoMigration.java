package com.jianzhang.journal;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** Offline, repeatable storage migration. No source BLOB, asset metadata or published file is deleted. */
final class PhotoMigration {
    record Report(long inspected,long changed){}
    record Inventory(long assetRows,long originalFiles,long thumbnailFiles,long unreferencedFiles,long stagingFiles){}
    private final JdbcTemplate db;private final PhotoStorage storage;private final TransactionTemplate transaction;
    PhotoMigration(JdbcTemplate db,PhotoStorage storage){this.db=db;this.storage=storage;this.transaction=new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));}
    Report run(String mode,boolean apply){
        if(!Set.of("to-files","to-blobs","verify").contains(mode))throw new IllegalArgumentException("Mode must be to-files, to-blobs or verify");
        long inspected=0,changed=0;
        // Fixed table names; input never supplies SQL identifiers or asset paths.
        for(String table:List.of("photos","fragment_photos")){
            List<String> ids=db.query("SELECT id FROM "+table+" ORDER BY id",(r,n)->r.getString(1));
            for(String id:ids){
                boolean result=Boolean.TRUE.equals(transaction.execute(status->{
                    Map<String,Object> row=db.queryForMap("SELECT image_data,asset_id,content_type FROM "+table+" WHERE id=? FOR UPDATE",id);
                    byte[] blob=bytes(row.get("image_data"));String reference=(String)row.get("asset_id"),mime=(String)row.get("content_type");
                    PhotoStorage.Asset asset=null;byte[] original=blob;
                    if(reference!=null){asset=asset(reference);original=storage.read(asset,false);storage.read(asset,true);if(!asset.contentType().equals(mime)||blob!=null&&!Arrays.equals(blob,original))throw new IllegalStateException("BLOB and asset differ; migration stopped without discarding either source");}
                    else {if(blob==null)throw new IllegalStateException("Photo has no byte source");var preview=new PhotoSanitizer().thumbnail(blob);if(!preview.contentType().equals(mime))throw new IllegalStateException("Photo MIME type differs from decoded bytes");}
                    if(!apply||mode.equals("verify"))return false;
                    if(mode.equals("to-files")&&reference==null){
                        asset=storage.store(new BytesFile(original));
                        db.update("INSERT INTO photo_assets(id,content_type,byte_length,sha256,thumbnail_length,thumbnail_sha256) VALUES(?,?,?,?,?,?)",asset.id(),asset.contentType(),asset.byteLength(),asset.sha256(),asset.thumbnailLength(),asset.thumbnailSha256());
                        // Keep image_data untouched. The old, possibly re-encoded bytes are the only source available.
                        db.update("UPDATE "+table+" SET asset_id=? WHERE id=? AND asset_id IS NULL",asset.id(),id);return true;
                    }
                    if(mode.equals("to-blobs")&&reference!=null){db.update("UPDATE "+table+" SET image_data=?,asset_id=NULL WHERE id=?",original,id);return true;}
                    return false;
                }));inspected++;if(result)changed++;
            }
        }
        // Verify retained asset rows too, including rows without any live association after a rollback.
        for(String id:db.query("SELECT id FROM photo_assets ORDER BY id",(r,n)->r.getString(1))){var asset=asset(id);storage.read(asset,false);storage.read(asset,true);}
        return new Report(inspected,changed);
    }
    Inventory inventory()throws IOException{
        Set<String> known=new HashSet<>(db.query("SELECT id FROM photo_assets",(r,n)->r.getString(1)));
        long originals=0,thumbnails=0,unknown=0,staging=0;Path root=storage.root();
        for(Path p=root;p!=null;p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Photo root contains a symlink");
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS))try(var paths=Files.walk(root)){
            for(Path file:paths.toList()){
                if(Files.isSymbolicLink(file))throw new IOException("Photo inventory refuses symlinks");
                if(Files.isDirectory(file,LinkOption.NOFOLLOW_LINKS))continue;
                Path relative=root.relativize(file);if(relative.getNameCount()!=2){unknown++;continue;}
                String kind=relative.getName(0).toString(),id=relative.getName(1).toString();
                if(kind.equals("originals"))originals++;else if(kind.equals("thumbnails"))thumbnails++;else if(kind.equals("staging")){staging++;continue;}
                if(!known.contains(id))unknown++;
            }
        }
        return new Inventory(known.size(),originals,thumbnails,unknown,staging);
    }
    private PhotoStorage.Asset asset(String id){return db.queryForObject("SELECT * FROM photo_assets WHERE id=?",(r,n)->new PhotoStorage.Asset(r.getString("id"),r.getString("content_type"),r.getLong("byte_length"),r.getString("sha256"),r.getLong("thumbnail_length"),r.getString("thumbnail_sha256")),id);}
    private static byte[] bytes(Object value){if(value==null)return null;if(value instanceof byte[] bytes)return bytes;try{var blob=(java.sql.Blob)value;return blob.getBytes(1,(int)blob.length());}catch(java.sql.SQLException e){throw new IllegalStateException(e);}}
    private record BytesFile(byte[] bytes)implements MultipartFile{
        public String getName(){return "files";}public String getOriginalFilename(){return "legacy-photo";}public String getContentType(){return "application/octet-stream";}public boolean isEmpty(){return bytes.length==0;}public long getSize(){return bytes.length;}public byte[] getBytes(){return bytes;}public InputStream getInputStream(){return new ByteArrayInputStream(bytes);}public void transferTo(File target)throws IOException{Files.write(target.toPath(),bytes);}
    }
}
