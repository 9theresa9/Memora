package com.jianzhang.journal.archive.adapter.jdbc;

import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcArchiveOverviewQueries implements ArchiveOverviewQueries {
    private final JdbcTemplate db;
    public JdbcArchiveOverviewQueries(JdbcTemplate db){this.db=db;}
    public List<Reflection> reflections(String owner,String stageId,String entryId){
        String column=stageId!=null?"stage_id":"entry_id",id=stageId!=null?stageId:entryId;
        return db.query("SELECT id,body,created_at FROM reflections WHERE owner=? AND "+column+"=? ORDER BY created_at,id",(r,n)->new Reflection(r.getString(1),r.getString(2),DatabaseTime.date(r,"created_at")),owner,id);
    }
    public Optional<ReflectionPreview> latestReflection(String owner) {
        // Both the reflection and its live target must belong to this owner.
        // A trashed experience must never reappear through the home-page preview.
        String sql="SELECT SUBSTRING(r.body,1,360) body,r.created_at,r.stage_id,r.entry_id,COALESCE(s.title,e.title) target_title "
            +"FROM reflections r LEFT JOIN stages s ON s.id=r.stage_id AND s.owner=r.owner "
            +"LEFT JOIN entries e ON e.id=r.entry_id AND e.owner=r.owner "
            +"WHERE r.owner=? AND (s.id IS NOT NULL OR (e.id IS NOT NULL AND e.deleted_at IS NULL)) "
            +"ORDER BY r.created_at DESC,r.id DESC LIMIT 1";
        return db.query(sql,(r,n)->new ReflectionPreview(r.getString("body"),
            DatabaseTime.date(r,"created_at"),
            r.getString("target_title"),(r.getString("stage_id")!=null?"/stages/"+r.getString("stage_id"):"/entries/"+r.getString("entry_id"))+"#reflections-heading"),owner).stream().findFirst();
    }
    public long count(String owner,String what){return switch(what){case "reflections"->db.queryForObject("SELECT COUNT(*) FROM reflections WHERE owner=?",Long.class,owner);case "highlights"->db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL AND highlight=TRUE",Long.class,owner);default->db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL",Long.class,owner);};}
    public List<Integer> years(String owner){return db.query("SELECT DISTINCT EXTRACT(YEAR FROM occurred_on) y FROM entries WHERE owner=? AND occurred_on IS NOT NULL AND deleted_at IS NULL ORDER BY y DESC",(r,n)->r.getInt(1),owner);}
    public long yearCount(String owner,int year,boolean highlights){return db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=?"+(highlights?" AND highlight=TRUE":""),Long.class,owner,year);}
    public long yearStages(String owner,int year){return db.queryForObject("SELECT COUNT(DISTINCT stage_id) FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=?",Long.class,owner,year);}
    public List<Count> categoryCounts(String owner,int year){
        // Keep SQL equality (including the column's collation), even for legacy category values.
        String columns=String.join(",",Collections.nCopies(CATEGORIES.size(),"COUNT(CASE WHEN category=? THEN 1 END)"));
        List<Object> args=new ArrayList<>(CATEGORIES.stream().map(Option::value).toList());
        args.add(owner);args.add(year);
        return db.queryForObject("SELECT "+columns+" FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=?",
            (row,n)->{
                List<Count> counts=new ArrayList<>(CATEGORIES.size());
                for(int i=0;i<CATEGORIES.size();i++) counts.add(new Count(CATEGORIES.get(i).label(),row.getLong(i+1)));
                return List.copyOf(counts);
            },args.toArray());
    }
}
