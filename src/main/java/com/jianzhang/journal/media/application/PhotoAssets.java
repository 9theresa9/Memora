package com.jianzhang.journal.media.application;

import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.function.Supplier;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/** Application boundary joining owner-scoped associations to immutable private byte storage. */
@Component
public final class PhotoAssets {
    private final JdbcTemplate db;private final PhotoStorage storage;private final PhotoSanitizer sanitizer;
    private final MeterRegistry metrics;
    public PhotoAssets(JdbcTemplate db,PhotoStorage storage,PhotoSanitizer sanitizer){this(db,storage,sanitizer,null);}
    @org.springframework.beans.factory.annotation.Autowired
    PhotoAssets(JdbcTemplate db,PhotoStorage storage,PhotoSanitizer sanitizer,MeterRegistry metrics){this.db=db;this.storage=storage;this.sanitizer=sanitizer;this.metrics=metrics;}
    private <T> T measured(String operation,Supplier<T> work){
        if(metrics==null)return work.get();
        var sample=Timer.start(metrics);String outcome="failure";
        try{T result=work.get();outcome="success";return result;}
        finally{sample.stop(metrics.timer("journal.photo.operation","operation",operation,"outcome",outcome));}
    }
    public PhotoStorage.Asset save(MultipartFile file){
        PhotoStorage.Asset asset=measured("upload",()->storage.store(new MultipartPhotoUpload(file)));
        db.update("INSERT INTO photo_assets(id,content_type,byte_length,sha256,thumbnail_length,thumbnail_sha256) VALUES(?,?,?,?,?,?)",asset.id(),asset.contentType(),asset.byteLength(),asset.sha256(),asset.thumbnailLength(),asset.thumbnailSha256());
        return asset;
    }
    public PhotoSanitizer.CleanPhoto read(String owner,String id,boolean fragment,boolean thumbnail){
        String table=fragment?"fragment_photos":"photos",parent=fragment?"fragments":"entries",relation=fragment?"fragment_id":"entry_id";
        var photo=db.query("SELECT p.content_type,p.image_data,p.asset_id,a.byte_length,a.sha256,a.thumbnail_length,a.thumbnail_sha256 FROM "+table+" p JOIN "+parent+" e ON e.id=p."+relation+" LEFT JOIN photo_assets a ON a.id=p.asset_id WHERE p.id=? AND e.owner=? AND e.deleted_at IS NULL AND p.deleted_at IS NULL",(r,n)->new Stored(r.getString("content_type"),r.getBytes("image_data"),r.getString("asset_id")==null?null:asset(r)),id,owner).stream().findFirst().orElseThrow(ArchiveProblem::missing);
        if(photo.asset()!=null)return new PhotoSanitizer.CleanPhoto(measured(thumbnail?"thumbnail":"original",()->storage.read(photo.asset(),thumbnail)),thumbnail?PhotoTypes.thumbnail(photo.contentType()):photo.contentType());
        return thumbnail?sanitizer.thumbnail(photo.bytes()):new PhotoSanitizer.CleanPhoto(photo.bytes(),photo.contentType());
    }
    private static PhotoStorage.Asset asset(ResultSet r)throws SQLException{return new PhotoStorage.Asset(r.getString("asset_id"),r.getString("content_type"),r.getLong("byte_length"),r.getString("sha256"),r.getLong("thumbnail_length"),r.getString("thumbnail_sha256"));}
    private record Stored(String contentType,byte[] bytes,PhotoStorage.Asset asset){}
}
