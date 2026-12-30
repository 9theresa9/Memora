package com.jianzhang.journal.archive.adapter.jdbc;

import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcArchiveReadRepository implements ArchiveReadRepository {
    private final JdbcTemplate db;
    public JdbcArchiveReadRepository(JdbcTemplate db){this.db=db;}
    private static final String STAGES="SELECT s.*, (SELECT COUNT(*) FROM entries e WHERE e.stage_id=s.id AND e.owner=s.owner AND e.deleted_at IS NULL) experience_count, (SELECT COUNT(*) FROM reflections r WHERE r.stage_id=s.id AND r.owner=s.owner) reflection_count FROM stages s ";
    private static final String WITH_STAGE=" FROM entries e LEFT JOIN stages s ON s.id=e.stage_id AND s.owner=e.owner ";
    private static final String ENTRIES="SELECT e.*,s.title stage_title"+WITH_STAGE;
    // Keep the full columns available to WHERE, but only transfer the visible excerpt to the JVM.
    private static final String CARDS="""
        SELECT e.id,e.stage_id,s.title stage_title,e.title,SUBSTRING(e.body,1,320) body,
               '' feelings,e.occurred_on,e.date_precision,e.category,'' mood,'' place,'' tags,
               e.highlight,e.version,e.deleted_at
        """+WITH_STAGE;
    private static final RowMapper<Stage> STAGE=(r,n)->new Stage(r.getString("id"),r.getString("title"),r.getString("summary"),(Integer)r.getObject("start_year"),(Integer)r.getObject("end_year"),r.getBoolean("ongoing"),r.getLong("version"),r.getLong("experience_count"),r.getLong("reflection_count"));
    private static final RowMapper<Entry> ENTRY=(r,n)->mapEntry(r);
    private static Entry mapEntry(ResultSet r)throws SQLException {
        LocalDate date=r.getObject("occurred_on",LocalDate.class);String precision=r.getString("date_precision"),category=r.getString("category");
        String body=r.getString("body");
        // A UTF-16 database can stop a substring between the two halves of an emoji.
        if(!body.isEmpty()&&Character.isHighSurrogate(body.charAt(body.length()-1)))body=body.substring(0,body.length()-1);
        return new Entry(r.getString("id"),r.getString("stage_id"),r.getString("stage_title"),r.getString("title"),body,r.getString("feelings"),date,precision,category,r.getString("mood"),r.getString("place"),r.getString("tags"),r.getBoolean("highlight"),r.getLong("version"),r.getObject("deleted_at")!=null,dateLabel(date,precision),categoryLabel(category));
    }
    public List<Stage> findStages(String owner){return db.query(STAGES+"WHERE s.owner=? ORDER BY CASE WHEN s.start_year IS NULL THEN 1 ELSE 0 END,s.start_year,s.created_at",STAGE,owner);}
    public Optional<Stage> findStage(String owner,String id){return db.query(STAGES+"WHERE s.owner=? AND s.id=?",STAGE,owner,id).stream().findFirst();}
    public Optional<Entry> findEntry(String owner,String id,boolean includeTrash){return db.query(ENTRIES+"WHERE e.owner=? AND e.id=?"+(includeTrash?"":" AND e.deleted_at IS NULL"),ENTRY,owner,id).stream().findFirst();}
    // Keep unavailable links in their original position without reading trashed or foreign content.
    public List<TopicLink> findTopicEntries(String owner,String topicId){
        return db.query("""
            SELECT te.entry_id AS linked_id,e.*,s.title AS stage_title
            FROM topic_entries te
            LEFT JOIN entries e ON e.id=te.entry_id AND e.owner=te.owner AND e.deleted_at IS NULL
            LEFT JOIN stages s ON s.id=e.stage_id AND s.owner=e.owner
            WHERE te.owner=? AND te.topic_id=? ORDER BY te.position_index
            """,(r,n)->new TopicLink(r.getString("linked_id"),r.getString("id")==null?null:mapEntry(r)),owner,topicId);
    }
    private static final String NEWEST=" ORDER BY e.occurred_on DESC,e.created_at DESC,e.id";
    private static void matchKeywords(String q,StringBuilder sql,List<Object> params){
        if(q!=null&&!q.isBlank()) {sql.append(" AND (LOWER(e.title) LIKE ? ESCAPE '!' OR LOWER(e.body) LIKE ? ESCAPE '!' OR LOWER(e.feelings) LIKE ? ESCAPE '!' OR LOWER(e.tags) LIKE ? ESCAPE '!' OR LOWER(e.place) LIKE ? ESCAPE '!')");String s="%"+q.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";for(int i=0;i<5;i++)params.add(s);}
    }
    private static final String SHORTCUTS="SELECT e.id,e.title,e.occurred_on FROM entries e WHERE e.owner=? AND e.deleted_at IS NULL";
    private static final RowMapper<Shortcut> SHORTCUT=(r,i)->new Shortcut(r.getString(1),r.getString(2),r.getObject(3,LocalDate.class));
    public List<Shortcut> anniversaries(String owner,LocalDate today){
        return db.query(SHORTCUTS+" AND e.date_precision='DAY' AND e.occurred_on<? AND MONTH(e.occurred_on)=? AND DAYOFMONTH(e.occurred_on)=?"+NEWEST+" LIMIT 3",
            SHORTCUT,owner,today.withDayOfYear(1),today.getMonthValue(),today.getDayOfMonth());
    }
    public List<Shortcut> suggestions(String owner,String keyword,LocalDate date){
        var sql=new StringBuilder(SHORTCUTS);
        List<Object> params=new ArrayList<>();
        params.add(owner);
        if(date!=null){sql.append(" AND e.date_precision='DAY' AND e.occurred_on=?");params.add(date);}
        matchKeywords(keyword,sql,params);
        return db.query(sql+NEWEST+" LIMIT 5",SHORTCUT,params.toArray());
    }
    public List<Entry> findRecentEntries(String owner,boolean cards){
        return db.query((cards?CARDS:ENTRIES)+"WHERE e.owner=? AND e.deleted_at IS NULL"+NEWEST+" LIMIT 3",ENTRY,owner);
    }
    public List<Entry> findEntries(String owner,EntrySearch search,boolean cards){
        String q=search.q();Integer year=search.year();String category=search.category(),stageId=search.stageId();boolean highlight=search.highlight(),trash=search.trash();int page=search.page();
        StringBuilder sql=new StringBuilder((cards?CARDS:ENTRIES)+"WHERE e.owner=? AND e.deleted_at IS "+(trash?"NOT ":"")+"NULL");List<Object> params=new ArrayList<>();params.add(owner);
        matchKeywords(q,sql,params);
        if(year!=null){
            sql.append(" AND e.occurred_on BETWEEN ? AND ?");
            params.add(LocalDate.of(year,1,1));params.add(LocalDate.of(year,12,31));
        }
        if(category!=null&&!category.isBlank()){sql.append(" AND e.category=?");params.add(category);}
        if(stageId!=null&&!stageId.isBlank()){sql.append(" AND e.stage_id=?");params.add(stageId);}
        if(highlight)sql.append(" AND e.highlight=TRUE");
        sql.append(NEWEST).append(" LIMIT 21 OFFSET ?");params.add((long)Math.max(0,Math.min(page,100000))*20);
        return db.query(sql.toString(),ENTRY,params.toArray());
    }
    public List<Entry> findStageEntries(String owner,String id){return db.query(ENTRIES+"WHERE e.owner=? AND e.stage_id=? AND e.deleted_at IS NULL ORDER BY CASE WHEN e.occurred_on IS NULL THEN 1 ELSE 0 END,e.occurred_on,e.created_at LIMIT 20",ENTRY,owner,id);}
}
