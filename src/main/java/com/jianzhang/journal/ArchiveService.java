package com.jianzhang.journal;

import com.jianzhang.journal.media.port.PhotoStorage;

import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import static com.jianzhang.journal.Forms.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ArchiveService {
    private final JdbcTemplate db;
    private final PhotoAssets assets;
    public ArchiveService(JdbcTemplate db,PhotoAssets assets){this.db=db;this.assets=assets;}
    private static final String STAGES="SELECT s.*, (SELECT COUNT(*) FROM entries e WHERE e.stage_id=s.id AND e.owner=s.owner AND e.deleted_at IS NULL) experience_count, (SELECT COUNT(*) FROM reflections r WHERE r.stage_id=s.id AND r.owner=s.owner) reflection_count FROM stages s ";
    private static final String ENTRIES="SELECT e.*,s.title stage_title FROM entries e LEFT JOIN stages s ON s.id=e.stage_id AND s.owner=e.owner ";
    private static final RowMapper<Stage> STAGE=(r,n)->new Stage(r.getString("id"),r.getString("title"),r.getString("summary"),(Integer)r.getObject("start_year"),(Integer)r.getObject("end_year"),r.getBoolean("ongoing"),r.getLong("version"),r.getLong("experience_count"),r.getLong("reflection_count"));
    private static final RowMapper<Entry> ENTRY=(r,n)->mapEntry(r);
    private static Entry mapEntry(ResultSet r)throws SQLException {
        LocalDate date=r.getObject("occurred_on",LocalDate.class);String precision=r.getString("date_precision"),category=r.getString("category");
        return new Entry(r.getString("id"),r.getString("stage_id"),r.getString("stage_title"),r.getString("title"),r.getString("body"),r.getString("feelings"),date,precision,category,r.getString("mood"),r.getString("place"),r.getString("tags"),r.getBoolean("highlight"),r.getLong("version"),r.getObject("deleted_at")!=null,dateLabel(date,precision),categoryLabel(category));
    }
    public List<Stage> stages(String owner){return db.query(STAGES+"WHERE s.owner=? ORDER BY CASE WHEN s.start_year IS NULL THEN 1 ELSE 0 END,s.start_year,s.created_at",STAGE,owner);}
    public Stage stage(String owner,String id){return db.query(STAGES+"WHERE s.owner=? AND s.id=?",STAGE,owner,id).stream().findFirst().orElseThrow(ArchiveProblem::missing);}
    public Entry entry(String owner,String id,boolean includeTrash){return db.query(ENTRIES+"WHERE e.owner=? AND e.id=?"+(includeTrash?"":" AND e.deleted_at IS NULL"),ENTRY,owner,id).stream().findFirst().orElseThrow(ArchiveProblem::missing);}
    public List<Entry> entries(String owner,String q,Integer year,String category,String stageId,boolean highlight,boolean trash,int page){
        StringBuilder sql=new StringBuilder(ENTRIES+"WHERE e.owner=? AND e.deleted_at IS "+(trash?"NOT ":"")+"NULL");List<Object> params=new ArrayList<>();params.add(owner);
        if(q!=null&&!q.isBlank()) {if(q.length()>200)throw new ArchiveProblem(400,"搜索词请控制在 200 字以内。");sql.append(" AND (LOWER(e.title) LIKE ? ESCAPE '!' OR LOWER(e.body) LIKE ? ESCAPE '!' OR LOWER(e.feelings) LIKE ? ESCAPE '!' OR LOWER(e.tags) LIKE ? ESCAPE '!' OR LOWER(e.place) LIKE ? ESCAPE '!')");String s="%"+q.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";for(int i=0;i<5;i++)params.add(s);}
        if(year!=null){if(year<1||year>9999)throw new ArchiveProblem(400,"年份需要在 1 到 9999 之间。");sql.append(" AND EXTRACT(YEAR FROM e.occurred_on)=?");params.add(year);}
        if(category!=null&&!category.isBlank()){validateOption(category,CATEGORIES);sql.append(" AND e.category=?");params.add(category);}
        if(stageId!=null&&!stageId.isBlank()){stage(owner,stageId);sql.append(" AND e.stage_id=?");params.add(stageId);}
        if(highlight)sql.append(" AND e.highlight=TRUE");
        sql.append(" ORDER BY CASE WHEN e.occurred_on IS NULL THEN 1 ELSE 0 END,e.occurred_on DESC,e.created_at DESC,e.id LIMIT 21 OFFSET ?");params.add((long)Math.max(0,Math.min(page,100000))*20);
        return db.query(sql.toString(),ENTRY,params.toArray());
    }
    record EntryAssociations(List<Photo> photos,List<Reflection> reflections,List<Photo> removedPhotos) {}
    Map<String,EntryAssociations> entryAssociations(String owner,List<Entry> entries){
        if(entries.isEmpty())return Map.of();
        Map<String,EntryAssociations> result=new HashMap<>();
        List<Object> params=new ArrayList<>();params.add(owner);
        for(Entry entry:entries){
            params.add(entry.id());
            result.put(entry.id(),new EntryAssociations(new ArrayList<>(),new ArrayList<>(),new ArrayList<>()));
        }
        String placeholders=String.join(",",Collections.nCopies(entries.size(),"?"));
        // Only the displayed page's metadata is read; photo bytes stay out of list queries.
        db.query("SELECT p.entry_id,p.id,p.deleted_at FROM photos p JOIN entries e ON e.id=p.entry_id "
            +"WHERE e.owner=? AND p.entry_id IN ("+placeholders+") ORDER BY p.created_at,p.id",r->{
                EntryAssociations associations=result.get(r.getString("entry_id"));
                (r.getObject("deleted_at")==null?associations.photos():associations.removedPhotos()).add(new Photo(r.getString("id")));
            },params.toArray());
        db.query("SELECT r.entry_id,r.id,r.body,r.created_at FROM reflections r JOIN entries e ON e.id=r.entry_id AND e.owner=r.owner "
            +"WHERE r.owner=? AND r.entry_id IN ("+placeholders+") ORDER BY r.created_at,r.id",r->{
                result.get(r.getString("entry_id")).reflections().add(new Reflection(r.getString("id"),r.getString("body"),DatabaseTime.date(r,"created_at")));
            },params.toArray());
        return result;
    }
    public List<Entry> stageEntries(String owner,String id){stage(owner,id);return db.query(ENTRIES+"WHERE e.owner=? AND e.stage_id=? AND e.deleted_at IS NULL ORDER BY CASE WHEN e.occurred_on IS NULL THEN 1 ELSE 0 END,e.occurred_on,e.created_at LIMIT 20",ENTRY,owner,id);}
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
    public List<Photo> photos(String owner,String entryId){return photos(owner,entryId,false);}
    public List<Photo> removedPhotos(String owner,String entryId){return photos(owner,entryId,true);}
    private List<Photo> photos(String owner,String entryId,boolean removed){entry(owner,entryId,true);return db.query("SELECT id FROM photos WHERE entry_id=? AND deleted_at IS "+(removed?"NOT ":"")+"NULL ORDER BY created_at,id",(r,n)->new Photo(r.getString(1)),entryId);}
    public long count(String owner,String what){return switch(what){case "reflections"->db.queryForObject("SELECT COUNT(*) FROM reflections WHERE owner=?",Long.class,owner);case "highlights"->db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL AND highlight=TRUE",Long.class,owner);default->db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL",Long.class,owner);};}
    @Transactional
    public String saveStage(String owner,String id,StageForm f){
        if(f.getStartYear()!=null&&f.getEndYear()!=null&&f.getEndYear()<f.getStartYear())throw new ArchiveProblem(400,"结束年份不能早于开始年份。");
        if(f.getOngoing())f.setEndYear(null);
        if(id==null){submissionLock();validateKey(f.getSubmissionKey());String existing=existing("stages",owner,f.getSubmissionKey());if(existing!=null)return existing;id=UUID.randomUUID().toString();db.update("INSERT INTO stages(id,owner,title,summary,start_year,end_year,ongoing,submission_key) VALUES(?,?,?,?,?,?,?,?)",id,owner,f.getTitle().trim(),safe(f.getSummary()),f.getStartYear(),f.getEndYear(),f.getOngoing(),f.getSubmissionKey());}
        else{stage(owner,id);int changed=db.update("UPDATE stages SET title=?,summary=?,start_year=?,end_year=?,ongoing=?,version=version+1 WHERE id=? AND owner=? AND version=?",f.getTitle().trim(),safe(f.getSummary()),f.getStartYear(),f.getEndYear(),f.getOngoing(),id,owner,f.getVersion());if(changed!=1)throw ArchiveProblem.conflict();}
        return id;
    }
    @Transactional
    public String saveEntry(String owner,String id,EntryForm f,List<MultipartFile> files){
        if(id==null){submissionLock();validateKey(f.getSubmissionKey());String existing=existing("entries",owner,f.getSubmissionKey());if(existing!=null)return existing;}
        else {lockEntry(owner,id,f.getVersion());entry(owner,id,true);}
        validateOption(f.getCategory(),CATEGORIES);validateOption(f.getPrecision(),PRECISIONS);
        String stageId=safe(f.getStageId()).isBlank()?null:f.getStageId();if(stageId!=null)stage(owner,stageId);
        LocalDate date=f.getOccurredOn();if("UNKNOWN".equals(f.getPrecision()))date=null;
        else if(date==null||date.getYear()<1||date.getYear()>9999)throw new ArchiveProblem(400,"请填写回忆的时间，或选择「时间记不清了」。");
        else if("YEAR".equals(f.getPrecision()))date=date.withDayOfYear(1);else if("MONTH".equals(f.getPrecision()))date=date.withDayOfMonth(1);
        List<MultipartFile> clean=new ArrayList<>();if(files!=null)for(MultipartFile file:files)if(!file.isEmpty()){if(clean.size()>=6)throw new ArchiveProblem(400,"每段经历最多放 6 张照片。");clean.add(file);}
        String title=safe(f.getTitle()).trim();if(title.isBlank())title="未命名的经历";
        if(id==null){id=UUID.randomUUID().toString();db.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,occurred_on,date_precision,category,mood,place,tags,highlight,submission_key) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",id,owner,stageId,title,f.getBody(),safe(f.getFeelings()),date,f.getPrecision(),f.getCategory(),safe(f.getMood()),safe(f.getPlace()),safe(f.getTags()),f.getHighlight(),f.getSubmissionKey());}
        else {int changed=db.update("UPDATE entries SET stage_id=?,title=?,body=?,feelings=?,occurred_on=?,date_precision=?,category=?,mood=?,place=?,tags=?,highlight=?,version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE id=? AND owner=? AND version=? AND deleted_at IS NULL",stageId,title,f.getBody(),safe(f.getFeelings()),date,f.getPrecision(),f.getCategory(),safe(f.getMood()),safe(f.getPlace()),safe(f.getTags()),f.getHighlight(),id,owner,f.getVersion());if(changed!=1)throw ArchiveProblem.conflict();}
        int count=db.queryForObject("SELECT COUNT(*) FROM photos WHERE entry_id=? AND deleted_at IS NULL",Integer.class,id);if(count+clean.size()>6)throw new ArchiveProblem(400,"每段经历最多放 6 张照片，请先移除一些再添加。");
        for(MultipartFile file:clean){PhotoStorage.Asset photo=assets.save(file);db.update("INSERT INTO photos(id,entry_id,content_type,asset_id) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id,photo.contentType(),photo.id());}
        return id;
    }
    @Transactional
    public void changeTrash(String owner,String id,long version,boolean trash){
        Entry old=entry(owner,id,true);if(old.deleted()==trash)return;
        int changed=db.update("UPDATE entries SET deleted_at="+(trash?"CURRENT_TIMESTAMP(6)":"NULL")+",version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE owner=? AND id=? AND version=?",owner,id,version);if(changed!=1)throw ArchiveProblem.conflict();
    }
    @Transactional
    public void reflect(String owner,String stageId,String entryId,String body,String token){
        submissionLock();
        if(stageId!=null)stage(owner,stageId);else entry(owner,entryId,false);
        if(body==null||body.isBlank()||body.length()>50000)throw new ArchiveProblem(400,"请写下这次感悟，最多 50000 字。");validateKey(token);
        if(existing("reflections",owner,token)!=null)return;
        db.update("INSERT INTO reflections(id,owner,stage_id,entry_id,body,submission_key) VALUES(?,?,?,?,?,?)",UUID.randomUUID().toString(),owner,stageId,entryId,body,token);
    }
    @Transactional
    public void removePhoto(String owner,String id,String photo,long version){changePhoto(owner,id,photo,version,true);}
    @Transactional
    public void restorePhoto(String owner,String id,String photo,long version){changePhoto(owner,id,photo,version,false);}
    private void changePhoto(String owner,String id,String photo,long version,boolean remove){
        lockEntry(owner,id,version);entry(owner,id,false);
        if(db.queryForObject("SELECT COUNT(*) FROM photos WHERE id=? AND entry_id=? AND deleted_at IS "+(remove?"":"NOT ")+"NULL",Integer.class,photo,id)==0)throw ArchiveProblem.missing();
        int changed=db.update("UPDATE entries SET version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE id=? AND owner=? AND version=? AND deleted_at IS NULL",id,owner,version);if(changed!=1)throw ArchiveProblem.conflict();
        if(!remove&&db.queryForObject("SELECT COUNT(*) FROM photos WHERE entry_id=? AND deleted_at IS NULL",Integer.class,id)>=6)throw new ArchiveProblem(400,"每段经历最多放 6 张照片，请先移除一些再恢复。");
        db.update("UPDATE photos SET deleted_at="+(remove?"CURRENT_TIMESTAMP(6)":"NULL")+" WHERE id=? AND entry_id=?",photo,id);
    }
    public PhotoSanitizer.CleanPhoto photo(String owner,String id){return photo(owner,id,false);}
    public PhotoSanitizer.CleanPhoto photo(String owner,String id,boolean thumbnail){return assets.read(owner,id,false,thumbnail);}
    public List<Integer> years(String owner){return db.query("SELECT DISTINCT EXTRACT(YEAR FROM occurred_on) y FROM entries WHERE owner=? AND occurred_on IS NOT NULL AND deleted_at IS NULL ORDER BY y DESC",(r,n)->r.getInt(1),owner);}
    public long yearCount(String owner,int year,boolean highlights){return db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=?"+(highlights?" AND highlight=TRUE":""),Long.class,owner,year);}
    public long yearStages(String owner,int year){return db.queryForObject("SELECT COUNT(DISTINCT stage_id) FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=?",Long.class,owner,year);}
    public List<Count> categoryCounts(String owner,int year){return CATEGORIES.stream().map(c->new Count(c.label(),db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=? AND deleted_at IS NULL AND EXTRACT(YEAR FROM occurred_on)=? AND category=?",Long.class,owner,year,c.value()))).toList();}
    private void lockEntry(String owner,String id,long version){
        // A locking first read avoids a stale repeatable-read photo-count snapshot after waiting for another writer.
        Long current=db.query("SELECT version FROM entries WHERE owner=? AND id=? FOR UPDATE",(r,n)->r.getLong(1),owner,id).stream().findFirst().orElseThrow(ArchiveProblem::missing);
        if(current!=version)throw ArchiveProblem.conflict();
    }
    private void submissionLock(){db.queryForObject("SELECT id FROM submission_lock WHERE id=1 FOR UPDATE",Integer.class);}
    private String existing(String table,String owner,String key){return db.query("SELECT id FROM "+table+" WHERE owner=? AND submission_key=?",(r,n)->r.getString(1),owner,key).stream().findFirst().orElse(null);}
    static void validateKey(String key){try{if(!UUID.fromString(key).toString().equals(key))throw new IllegalArgumentException();}catch(Exception e){throw new ArchiveProblem(400,"表单已失效，请重新打开后再保存。");}}
    static void validateOption(String value,List<Option> options){if(options.stream().noneMatch(o->o.value().equals(value)))throw new ArchiveProblem(400,"请选择有效的分类或时间精度。");}
    static String safe(String value){return value==null?"":value;}
}
