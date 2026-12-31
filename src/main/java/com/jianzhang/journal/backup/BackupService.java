package com.jianzhang.journal.backup;

import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Durable metadata about owner-content generation, never a full-system backup assertion. */
@Service
public class BackupService {
    private final JdbcTemplate db;private final boolean mysql;
    public BackupService(JdbcTemplate db){
        this.db=db;
        mysql=Boolean.TRUE.equals(db.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)connection->"MySQL".equals(connection.getMetaData().getDatabaseProductName())));
    }
    public record Generation(String id,String kind,String result,Instant generatedAt,long bytes){}
    public record History(List<Generation> items,int page,boolean hasNext){}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void generated(String owner,long bytes) {
        if(!lockOwner(owner))return;
        db.update("INSERT INTO export_generations(id,owner,byte_count) VALUES(?,?,?)",UUID.randomUUID().toString(),owner,bytes);
        prune(owner);
    }
    @Transactional
    public History history(String owner,int page) {
        if(page<0||page>49)throw new ArchiveProblem(400,"请选择有效的导出记录页码。");
        if(!lockOwner(owner))return new History(List.of(),page,false);
        prune(owner);
        var rows=db.query("SELECT id,generated_at,byte_count FROM export_generations WHERE owner=? ORDER BY generated_at DESC,id DESC LIMIT 21 OFFSET ?",
            (r,n)->new Generation(r.getString(1),"OWNER_CONTENT_EXPORT","GENERATED",DatabaseTime.instant(r,2),r.getLong(3)),owner,page*20);
        return new History(rows.stream().limit(20).toList(),page,rows.size()>20);
    }
    long photoBytes(String owner){
        return db.queryForObject("""
            SELECT COALESCE(SUM(COALESCE(a.byte_length,owned.inline_bytes,0)+COALESCE(a.thumbnail_length,0)),0)
            FROM (
                SELECT p.asset_id,OCTET_LENGTH(p.image_data) inline_bytes FROM photos p JOIN entries e ON p.entry_id=e.id WHERE e.owner=?
                UNION ALL
                SELECT p.asset_id,OCTET_LENGTH(p.image_data) FROM fragment_photos p JOIN fragments f ON p.fragment_id=f.id WHERE f.owner=?
            ) owned LEFT JOIN photo_assets a ON a.id=owned.asset_id
            """,Long.class,owner,owner);
    }
    private boolean lockOwner(String owner) {
        return !db.query("SELECT username FROM users WHERE username=? FOR UPDATE",(r,n)->r.getString(1),owner).isEmpty();
    }
    private void prune(String owner) {
        db.update("DELETE FROM export_generations WHERE owner=? AND generated_at<?",owner,
            timestamp(Instant.now().minus(Duration.ofDays(90))));
        // Bounded batches keep cleanup memory bounded even if an operator imported excess metadata.
        List<String> excess;
        do {
            excess=db.query("SELECT id FROM export_generations WHERE owner=? ORDER BY generated_at DESC,id DESC LIMIT 1000 OFFSET 1000",(r,n)->r.getString(1),owner);
            for(String id:excess)db.update("DELETE FROM export_generations WHERE owner=? AND id=?",owner,id);
        }while(excess.size()==1000);
    }
    private Object timestamp(Instant instant){return mysql?LocalDateTime.ofInstant(instant,ZoneOffset.UTC):instant.atOffset(ZoneOffset.UTC);}
}
