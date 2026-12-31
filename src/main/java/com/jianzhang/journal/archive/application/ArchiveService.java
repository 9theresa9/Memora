package com.jianzhang.journal.archive.application;

import com.jianzhang.journal.archive.port.ArchiveOverviewQueries;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.EntrySearch;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.Shortcut;
import com.jianzhang.journal.archive.port.ArchiveReadRepository;
import com.jianzhang.journal.archive.review.AnnualReview;
import com.jianzhang.journal.archive.review.ReviewStatsCache;
import com.jianzhang.journal.media.application.PhotoAssets;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import static com.jianzhang.journal.archive.application.Forms.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ArchiveService {
    private final JdbcTemplate db;
    private final PhotoAssets assets;
    private final ArchiveReadRepository reads;
    private final ArchiveOverviewQueries overview;
    private final ReviewStatsCache reviewCache;
    public ArchiveService(JdbcTemplate db,PhotoAssets assets,ArchiveReadRepository reads,ArchiveOverviewQueries overview){
        this(db,assets,reads,overview,ReviewStatsCache.disabled());
    }
    @org.springframework.beans.factory.annotation.Autowired
    ArchiveService(JdbcTemplate db,PhotoAssets assets,ArchiveReadRepository reads,ArchiveOverviewQueries overview,ReviewStatsCache reviewCache){
        this.db=db;this.assets=assets;this.reads=reads;this.overview=overview;this.reviewCache=reviewCache;
    }
    public List<Stage> stages(String owner){return reads.findStages(owner);}
    public Stage stage(String owner,String id){return reads.findStage(owner,id).orElseThrow(ArchiveProblem::missing);}
    public Entry entry(String owner,String id,boolean includeTrash){return reads.findEntry(owner,id,includeTrash).orElseThrow(ArchiveProblem::missing);}
    public List<Shortcut> anniversaries(String owner){return reads.anniversaries(owner,LocalDate.now());}
    public List<Shortcut> suggestions(String owner,String q,LocalDate day){
        if(q.length()>200)throw new ArchiveProblem(400,"搜索内容过长。");
        if(q.isBlank()&&day==null)return List.of();
        return reads.suggestions(owner,q.strip(),day);
    }
    public List<Entry> recentEntries(String owner,boolean cards){return reads.findRecentEntries(owner,cards);}
    List<MemoryModels.TopicEntry> topicEntries(String owner,String topicId){
        return reads.findTopicEntries(owner,topicId).stream()
            .map(link->new MemoryModels.TopicEntry(link.entryId(),link.entry()==null,link.entry())).toList();
    }
    public List<Entry> entries(String owner,String q,Integer year,String category,String stageId,boolean highlight,boolean trash,int page){
        return entries(owner,q,year,category,stageId,highlight,trash,page,false);
    }
    public List<Entry> entries(String owner,String q,Integer year,String category,String stageId,boolean highlight,boolean trash,int page,boolean cards){
        if(q!=null&&!q.isBlank()){if(q.length()>200)throw new ArchiveProblem(400,"搜索词请控制在 200 字以内。");}
        if(year!=null){if(year<1||year>9999)throw new ArchiveProblem(400,"年份需要在 1 到 9999 之间。");}
        if(category!=null&&!category.isBlank())validateOption(category,CATEGORIES);
        if(stageId!=null&&!stageId.isBlank())stage(owner,stageId);
        return reads.findEntries(owner,new EntrySearch(q,year,category,stageId,highlight,trash,page),cards);
    }
    public record EntryAssociations(List<Photo> photos,List<Reflection> reflections,List<Photo> removedPhotos) {}
    public Map<String,EntryAssociations> entryAssociations(String owner,List<Entry> entries,boolean cards){
        if(entries.isEmpty())return Map.of();
        Map<String,EntryAssociations> result=new HashMap<>();
        List<Object> params=new ArrayList<>();params.add(owner);
        for(Entry entry:entries){
            params.add(entry.id());
            result.put(entry.id(),new EntryAssociations(new ArrayList<>(),new ArrayList<>(),new ArrayList<>()));
        }
        String placeholders=String.join(",",Collections.nCopies(entries.size(),"?"));
        // Only the displayed page's metadata is read; photo bytes stay out of list queries.
        db.query("SELECT p.entry_id,p.id,p.deleted_at,p.content_type FROM photos p JOIN entries e ON e.id=p.entry_id "
            +"WHERE e.owner=? AND p.entry_id IN ("+placeholders+") "+(cards?"AND p.deleted_at IS NULL AND e.deleted_at IS NULL ":"")+"ORDER BY p.created_at,p.id",r->{
                EntryAssociations associations=result.get(r.getString("entry_id"));
                (r.getObject("deleted_at")==null?associations.photos():associations.removedPhotos()).add(new Photo(r.getString("id"),r.getString("content_type")));
            },params.toArray());
        if(cards)return result;
        db.query("SELECT r.entry_id,r.id,r.body,r.created_at FROM reflections r JOIN entries e ON e.id=r.entry_id AND e.owner=r.owner "
            +"WHERE r.owner=? AND r.entry_id IN ("+placeholders+") ORDER BY r.created_at,r.id",r->{
                result.get(r.getString("entry_id")).reflections().add(new Reflection(r.getString("id"),r.getString("body"),DatabaseTime.date(r,"created_at")));
            },params.toArray());
        return result;
    }
    public List<Entry> stageEntries(String owner,String id){return reads.findStageEntries(owner,id);}
    public List<Reflection> reflections(String owner,String stageId,String entryId){return overview.reflections(owner,stageId,entryId);}
    public Optional<ReflectionPreview> latestReflection(String owner){return overview.latestReflection(owner);}
    public List<Photo> photos(String owner,String entryId){return photos(owner,entryId,false);}
    public List<Photo> removedPhotos(String owner,String entryId){return photos(owner,entryId,true);}
    private List<Photo> photos(String owner,String entryId,boolean removed){entry(owner,entryId,true);return db.query("SELECT id,content_type FROM photos WHERE entry_id=? AND deleted_at IS "+(removed?"NOT ":"")+"NULL ORDER BY created_at,id",(r,n)->new Photo(r.getString(1),r.getString(2)),entryId);}
    public long count(String owner,String what){return overview.count(owner,what);}
    @Transactional
    public String saveStage(String owner,String id,StageForm f){
        if(f.getStartYear()!=null&&f.getEndYear()!=null&&f.getEndYear()<f.getStartYear())throw new ArchiveProblem(400,"结束年份不能早于开始年份。");
        if(f.getOngoing())f.setEndYear(null);
        if(id==null){submissionLock();validateKey(f.getSubmissionKey());String existing=existing("stages",owner,f.getSubmissionKey());if(existing!=null)return existing;id=UUID.randomUUID().toString();db.update("INSERT INTO stages(id,owner,title,summary,start_year,end_year,ongoing,submission_key) VALUES(?,?,?,?,?,?,?,?)",id,owner,f.getTitle().trim(),safe(f.getSummary()),f.getStartYear(),f.getEndYear(),f.getOngoing(),f.getSubmissionKey());}
        else{stage(owner,id);int changed=db.update("UPDATE stages SET title=?,summary=?,start_year=?,end_year=?,ongoing=?,version=version+1 WHERE id=? AND owner=? AND version=?",f.getTitle().trim(),safe(f.getSummary()),f.getStartYear(),f.getEndYear(),f.getOngoing(),id,owner,f.getVersion());if(changed!=1)throw ArchiveProblem.conflict();}
        reviewCache.invalidateAfterCommit(owner);
        return id;
    }
    @Transactional
    public String saveEntry(String owner,String id,EntryForm f,List<MultipartFile> files){
        if(id==null){submissionLock();validateKey(f.getSubmissionKey());String existing=existing("entries",owner,f.getSubmissionKey());if(existing!=null)return existing;}
        else lockEntry(owner,id,f.getVersion());
        validateOption(f.getCategory(),CATEGORIES);validateOption(f.getPrecision(),PRECISIONS);
        String stageId=safe(f.getStageId()).isBlank()?null:f.getStageId();if(stageId!=null)stage(owner,stageId);
        LocalDate date=f.getOccurredOn();if("UNKNOWN".equals(f.getPrecision()))date=null;
        else if(date==null||date.getYear()<1||date.getYear()>9999)throw new ArchiveProblem(400,"请填写回忆的时间，或选择「时间记不清了」。");
        else if("YEAR".equals(f.getPrecision()))date=date.withDayOfYear(1);else if("MONTH".equals(f.getPrecision()))date=date.withDayOfMonth(1);
        List<MultipartFile> clean=new ArrayList<>();if(files!=null)for(MultipartFile file:files)if(!file.isEmpty()){if(clean.size()>=6)throw new ArchiveProblem(400,"每段经历最多放 6 张照片。");clean.add(file);}
        String title=safe(f.getTitle()).trim();if(title.isBlank())title="未命名的经历";
        if(id==null){id=UUID.randomUUID().toString();db.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,occurred_on,date_precision,category,mood,place,tags,highlight,submission_key) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",id,owner,stageId,title,f.getBody(),safe(f.getFeelings()),date,f.getPrecision(),f.getCategory(),safe(f.getMood()),safe(f.getPlace()),safe(f.getTags()),f.getHighlight(),f.getSubmissionKey());}
        else {
            int changed=db.update("UPDATE entries SET stage_id=?,title=?,body=?,feelings=?,occurred_on=?,date_precision=?,category=?,mood=?,place=?,tags=?,highlight=?,version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE id=? AND owner=? AND version=? AND deleted_at IS NULL",stageId,title,f.getBody(),safe(f.getFeelings()),date,f.getPrecision(),f.getCategory(),safe(f.getMood()),safe(f.getPlace()),safe(f.getTags()),f.getHighlight(),id,owner,f.getVersion());
            if(changed!=1)throw ArchiveProblem.conflict();
            if(!clean.isEmpty()){
                int count=db.queryForObject("SELECT COUNT(*) FROM photos WHERE entry_id=? AND deleted_at IS NULL",Integer.class,id);
                if(count+clean.size()>6)throw new ArchiveProblem(400,"每段经历最多放 6 张照片，请先移除一些再添加。");
            }
        }
        for(MultipartFile file:clean){PhotoStorage.Asset photo=assets.save(file);db.update("INSERT INTO photos(id,entry_id,content_type,asset_id) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id,photo.contentType(),photo.id());}
        reviewCache.invalidateAfterCommit(owner);
        return id;
    }
    @Transactional
    public void setHighlight(String owner,String id,long version,boolean highlight){
        int changed=db.update("""
            UPDATE entries SET highlight=?,version=version+1,updated_at=CURRENT_TIMESTAMP(6)
            WHERE owner=? AND id=? AND version=? AND deleted_at IS NULL
            """,highlight,owner,id,version);
        if(changed!=1){
            // Only failed conditional updates need to distinguish a stale version from a hidden row.
            boolean visible=Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM entries WHERE owner=? AND id=? AND deleted_at IS NULL)",Boolean.class,owner,id));
            throw visible?ArchiveProblem.conflict():ArchiveProblem.missing();
        }
        reviewCache.invalidateAfterCommit(owner);
    }
    @Transactional
    public void changeTrash(String owner,String id,long version,boolean trash){
        Entry old=entry(owner,id,true);if(old.deleted()==trash)return;
        int changed=db.update("UPDATE entries SET deleted_at="+(trash?"CURRENT_TIMESTAMP(6)":"NULL")+",version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE owner=? AND id=? AND version=?",owner,id,version);if(changed!=1)throw ArchiveProblem.conflict();
        reviewCache.invalidateAfterCommit(owner);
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
    public AnnualReview annualReview(String owner,Integer year){return AnnualReview.load(owner,year,reads,overview,reviewCache,java.time.Clock.systemDefaultZone());}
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
