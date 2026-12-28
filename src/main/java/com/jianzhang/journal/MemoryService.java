package com.jianzhang.journal;

import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import com.jianzhang.journal.media.port.PhotoStorage;

import com.jianzhang.journal.archive.domain.ArchiveModels;

import static com.jianzhang.journal.MemoryModels.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class MemoryService {
    private final JdbcTemplate db;
    private final ArchiveService archive;
    private final PhotoAssets assets;
    public MemoryService(JdbcTemplate db,ArchiveService archive,PhotoAssets assets) {
        this.db=db;this.archive=archive;this.assets=assets;
    }
    private static final String FRAGMENTS="SELECT f.*, CASE WHEN f.converted_entry_id IS NOT NULL AND NOT EXISTS "
        +"(SELECT 1 FROM entries e WHERE e.id=f.converted_entry_id AND e.owner=f.owner AND e.deleted_at IS NULL) "
        +"THEN TRUE ELSE FALSE END converted_unavailable FROM fragments f ";
    private static final RowMapper<Fragment> FRAGMENT=(r,n)->{
        LocalDate date=r.getObject("occurred_on",LocalDate.class);String precision=r.getString("date_precision");
        return new Fragment(r.getString("id"),r.getString("body"),date,precision,r.getLong("version"),
            r.getObject("deleted_at")!=null,r.getString("converted_entry_id"),r.getBoolean("converted_unavailable"),
            ArchiveModels.dateLabel(date,precision),DatabaseTime.instant(r,r.findColumn("created_at")).toString(),
            DatabaseTime.instant(r,r.findColumn("updated_at")).toString());
    };
    private static final String TOPICS="SELECT t.*, (SELECT COUNT(*) FROM topic_entries te WHERE te.topic_id=t.id AND te.owner=t.owner) entry_count FROM topics t ";
    private static final RowMapper<Topic> TOPIC=(r,n)->new Topic(r.getString("id"),r.getString("title"),r.getString("description"),
        r.getLong("version"),r.getLong("entry_count"),DatabaseTime.instant(r,r.findColumn("created_at")).toString(),
        DatabaseTime.instant(r,r.findColumn("updated_at")).toString());

    @Transactional(readOnly=true)
    public List<FragmentDetail> fragments(String owner,boolean trash) {
        return db.query(FRAGMENTS+"WHERE f.owner=? AND f.deleted_at IS "+(trash?"NOT ":"")+"NULL ORDER BY f.created_at DESC,f.id",FRAGMENT,owner)
            .stream().map(f->new FragmentDetail(f,photos(owner,f.id()),removedPhotos(owner,f.id()))).toList();
    }
    @Transactional(readOnly=true)
    public FragmentDetail fragmentDetail(String owner,String id,boolean includeTrash) {
        Fragment fragment=fragment(owner,id,includeTrash,false);
        return new FragmentDetail(fragment,photos(owner,id),removedPhotos(owner,id));
    }
    private Fragment fragment(String owner,String id,boolean includeTrash,boolean lock) {
        // Lock only the aggregate row: avoid opening a repeatable-read snapshot in a nested lookup before a lock wait.
        String select=lock?"SELECT f.*, FALSE converted_unavailable FROM fragments f ":FRAGMENTS;
        return db.query(select+"WHERE f.owner=? AND f.id=?"+(includeTrash?"":" AND f.deleted_at IS NULL")+(lock?" FOR UPDATE":""),FRAGMENT,owner,id)
            .stream().findFirst().orElseThrow(ArchiveProblem::missing);
    }
    private List<ArchiveModels.Photo> photos(String owner,String id) {return photos(owner,id,false);}
    private List<ArchiveModels.Photo> removedPhotos(String owner,String id) {return photos(owner,id,true);}
    private List<ArchiveModels.Photo> photos(String owner,String id,boolean removed) {
        return db.query("SELECT p.id,p.content_type FROM fragment_photos p JOIN fragments f ON p.fragment_id=f.id WHERE f.owner=? AND f.id=? AND p.deleted_at IS "+(removed?"NOT ":"")+"NULL ORDER BY p.created_at,p.id",
            (r,n)->new ArchiveModels.Photo(r.getString(1),r.getString(2)),owner,id);
    }
    @Transactional
    public String saveFragment(String owner,String id,FragmentRequest form,List<MultipartFile> files) {
        form.validateIntent(id);
        if(id==null) {
            submissionLock();ArchiveService.validateKey(form.getSubmissionKey());
            String existing=existing("fragments",owner,form.getSubmissionKey());if(existing!=null)return existing;
        } else {
            Fragment old=fragment(owner,id,true,true);requireEditable(old,form.getVersion());
        }
        requireText(form.getBody(),10000,"body",true);
        LocalDate date=normalizeDate(form.getOccurredOn(),form.getPrecision());
        List<MultipartFile> clean=new ArrayList<>();
        int existingPhotos=id==null?0:db.queryForObject("SELECT COUNT(*) FROM fragment_photos WHERE fragment_id=? AND deleted_at IS NULL",Integer.class,id);
        if(files!=null)for(MultipartFile file:files)if(!file.isEmpty()) {
            if(existingPhotos+clean.size()>=6)throw new ArchiveProblem(400,"每条碎片最多放 6 张照片，请先移除一些再添加。");
            clean.add(file);
        }
        if(id==null) {
            id=UUID.randomUUID().toString();
            db.update("INSERT INTO fragments(id,owner,body,occurred_on,date_precision,submission_key) VALUES(?,?,?,?,?,?)",
                id,owner,form.getBody(),date,form.getPrecision(),form.getSubmissionKey());
        } else {
            int changed=db.update("UPDATE fragments SET body=?,occurred_on=?,date_precision=?,version=version+1,updated_at=CURRENT_TIMESTAMP(6) "
                +"WHERE id=? AND owner=? AND version=? AND deleted_at IS NULL AND converted_entry_id IS NULL",
                form.getBody(),date,form.getPrecision(),id,owner,form.getVersion());
            if(changed!=1)throw ArchiveProblem.conflict();
        }
        for(var file:clean){PhotoStorage.Asset photo=assets.save(file);db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,asset_id) VALUES(?,?,?,?)",
            UUID.randomUUID().toString(),id,photo.contentType(),photo.id());}
        return id;
    }
    @Transactional
    public String convert(String owner,String id,ConversionRequest form) {
        ApiSupport.require(form.version()!=null&&form.version()>=0,"version","请提供当前记录的版本。");
        ArchiveService.validateKey(form.submissionKey());
        ApiSupport.require(form.stageId()!=null&&!form.stageId().isBlank(),"stageId","请选择这段经历所属的人生阶段。");
        requireText(form.title(),120,"title",false);requireText(form.feelings(),30000,"feelings",false);
        // The shared submission lock serializes exact and fresh-key retries until commit.
        // The fragment row lock prevents editing/trash from racing the source snapshot.
        submissionLock();
        Fragment source=fragment(owner,id,true,true);
        archive.stage(owner,form.stageId());
        if(source.deleted())throw ArchiveProblem.conflict();
        if(source.convertedEntryId()!=null)return source.convertedEntryId();
        requireEditable(source,form.version());
        if(!db.query("SELECT id FROM fragments WHERE owner=? AND conversion_key=?",(r,n)->r.getString(1),owner,form.submissionKey()).isEmpty())
            throw new ArchiveProblem(409,"这次整理标识已用于另一条碎片，请重新打开后再整理。");
        Forms.EntryForm entry=new Forms.EntryForm();
        entry.setStageId(form.stageId());entry.setTitle(ArchiveService.safe(form.title()));entry.setBody(source.body());
        entry.setFeelings(ArchiveService.safe(form.feelings()));entry.setOccurredOn(source.occurredOn());entry.setPrecision(source.precision());
        // Entry submissions and fragment conversions have separate key namespaces.
        String entryId=archive.saveEntry(owner,null,entry,List.of());
        List<Map<String,Object>> originals=db.queryForList("SELECT image_data,content_type,asset_id FROM fragment_photos WHERE fragment_id=? AND deleted_at IS NULL ORDER BY created_at,id",id);
        for(var photo:originals)db.update("INSERT INTO photos(id,entry_id,content_type,image_data,asset_id) VALUES(?,?,?,?,?)",
            UUID.randomUUID().toString(),entryId,photo.get("content_type"),photo.get("image_data"),photo.get("asset_id"));
        int changed=db.update("UPDATE fragments SET converted_entry_id=?,conversion_key=?,version=version+1,updated_at=CURRENT_TIMESTAMP(6) "
            +"WHERE id=? AND owner=? AND version=? AND deleted_at IS NULL AND converted_entry_id IS NULL",
            entryId,form.submissionKey(),id,owner,form.version());
        if(changed!=1)throw ArchiveProblem.conflict();
        return entryId;
    }
    @Transactional
    public void changeTrash(String owner,String id,long version,boolean trash) {
        Fragment old=fragment(owner,id,true,true);if(old.deleted()==trash)return;
        int changed=db.update("UPDATE fragments SET deleted_at="+(trash?"CURRENT_TIMESTAMP(6)":"NULL")
            +",version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE owner=? AND id=? AND version=?",owner,id,version);
        if(changed!=1)throw ArchiveProblem.conflict();
    }
    @Transactional
    public void removePhoto(String owner,String id,String photoId,long version){changePhoto(owner,id,photoId,version,true);}
    @Transactional
    public void restorePhoto(String owner,String id,String photoId,long version){changePhoto(owner,id,photoId,version,false);}
    private void changePhoto(String owner,String id,String photoId,long version,boolean remove) {
        Fragment old=fragment(owner,id,true,true);requireEditable(old,version);
        if(db.queryForObject("SELECT COUNT(*) FROM fragment_photos WHERE id=? AND fragment_id=? AND deleted_at IS "+(remove?"":"NOT ")+"NULL",Integer.class,photoId,id)==0)throw ArchiveProblem.missing();
        if(!remove&&db.queryForObject("SELECT COUNT(*) FROM fragment_photos WHERE fragment_id=? AND deleted_at IS NULL",Integer.class,id)>=6)throw new ArchiveProblem(400,"每条碎片最多放 6 张照片，请先移除一些再恢复。");
        int changed=db.update("UPDATE fragments SET version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE owner=? AND id=? AND version=? AND deleted_at IS NULL AND converted_entry_id IS NULL",owner,id,version);
        if(changed!=1)throw ArchiveProblem.conflict();
        db.update("UPDATE fragment_photos SET deleted_at="+(remove?"CURRENT_TIMESTAMP(6)":"NULL")+" WHERE id=? AND fragment_id=?",photoId,id);
    }
    public PhotoSanitizer.CleanPhoto photo(String owner,String photoId){return photo(owner,photoId,false);}
    public PhotoSanitizer.CleanPhoto photo(String owner,String photoId,boolean thumbnail){return assets.read(owner,photoId,true,thumbnail);}
    @Transactional(readOnly=true)
    public List<Topic> topics(String owner) { return db.query(TOPICS+"WHERE t.owner=? ORDER BY t.updated_at DESC,t.id",TOPIC,owner); }
    private Topic topic(String owner,String id,boolean lock) {
        String select=lock?"SELECT t.*, 0 entry_count FROM topics t ":TOPICS;
        return db.query(select+"WHERE t.owner=? AND t.id=?"+(lock?" FOR UPDATE":""),TOPIC,owner,id)
            .stream().findFirst().orElseThrow(ArchiveProblem::missing);
    }
    @Transactional(readOnly=true)
    public TopicDetail topicDetail(String owner,String id) {
        Topic topic=topic(owner,id,false);
        List<String> ids=db.query("SELECT entry_id FROM topic_entries WHERE owner=? AND topic_id=? ORDER BY position_index",(r,n)->r.getString(1),owner,id);
        List<TopicEntry> entries=new ArrayList<>();
        for(String entryId:ids) {
            try { entries.add(new TopicEntry(entryId,false,archive.entry(owner,entryId,false))); }
            catch(ArchiveProblem problem) {
                if(problem.status()!=404)throw problem;
                entries.add(new TopicEntry(entryId,true,null));
            }
        }
        return new TopicDetail(topic,List.copyOf(entries));
    }
    @Transactional
    public String saveTopic(String owner,String id,TopicRequest form) {
        form.validateIntent(id);
        Set<String> previous=new HashSet<>();
        if(id==null) {
            submissionLock();ArchiveService.validateKey(form.submissionKey());
            String existing=existing("topics",owner,form.submissionKey());if(existing!=null)return existing;
        } else {
            Topic old=topic(owner,id,true);if(old.version()!=form.version())throw ArchiveProblem.conflict();
            previous.addAll(db.query("SELECT entry_id FROM topic_entries WHERE owner=? AND topic_id=?",(r,n)->r.getString(1),owner,id));
        }
        requireText(form.title(),120,"title",true);requireText(form.description(),10000,"description",false);
        ApiSupport.require(form.entryIds()!=null&&form.entryIds().size()<=200,"entryIds","一个专题最多包含 200 段经历。");
        Set<String> unique=new HashSet<>();
        for(String entryId:form.entryIds()) {
            ApiSupport.require(entryId!=null&&!entryId.isBlank()&&entryId.length()<=36,"entryIds","请选择有效的经历。");
            ApiSupport.require(unique.add(entryId),"entryIds","同一段经历不能重复添加。");
        }
        // Lock in canonical order so different topic edits cannot deadlock on shared entries.
        for(String entryId:unique.stream().sorted().toList()) {
            List<Boolean> deleted=db.query("SELECT CASE WHEN deleted_at IS NULL THEN FALSE ELSE TRUE END FROM entries WHERE owner=? AND id=? FOR UPDATE",
                (r,n)->r.getBoolean(1),owner,entryId);
            if(deleted.isEmpty()||(deleted.getFirst()&&!previous.contains(entryId)))throw ArchiveProblem.missing();
        }
        if(id==null) {
            id=UUID.randomUUID().toString();
            db.update("INSERT INTO topics(id,owner,title,description,submission_key) VALUES(?,?,?,?,?)",
                id,owner,form.title().trim(),ArchiveService.safe(form.description()),form.submissionKey());
        } else {
            int changed=db.update("UPDATE topics SET title=?,description=?,version=version+1,updated_at=CURRENT_TIMESTAMP(6) WHERE owner=? AND id=? AND version=?",
                form.title().trim(),ArchiveService.safe(form.description()),owner,id,form.version());
            if(changed!=1)throw ArchiveProblem.conflict();
            db.update("DELETE FROM topic_entries WHERE owner=? AND topic_id=?",owner,id);
        }
        for(int position=0;position<form.entryIds().size();position++)db.update("INSERT INTO topic_entries(id,owner,topic_id,entry_id,position_index) VALUES(?,?,?,?,?)",
            UUID.randomUUID().toString(),owner,id,form.entryIds().get(position),position);
        return id;
    }
    private void submissionLock() { db.queryForObject("SELECT id FROM submission_lock WHERE id=1 FOR UPDATE",Integer.class); }
    private String existing(String table,String owner,String key) {
        return db.query("SELECT id FROM "+table+" WHERE owner=? AND submission_key=?",(r,n)->r.getString(1),owner,key).stream().findFirst().orElse(null);
    }
    private void requireEditable(Fragment fragment,Long version) {
        if(version==null||fragment.version()!=version||fragment.deleted()||fragment.convertedEntryId()!=null)throw ArchiveProblem.conflict();
    }
    private void requireText(String value,int max,String field,boolean nonblank) {
        ApiSupport.require((!nonblank||(value!=null&&!value.isBlank()))&&(value==null||value.length()<=max),field,"请填写有效内容，最多 "+max+" 字。");
    }
    private LocalDate normalizeDate(LocalDate date,String precision) {
        ArchiveService.validateOption(precision,ArchiveModels.PRECISIONS);
        if("UNKNOWN".equals(precision))return null;
        if(date==null||date.getYear()<1||date.getYear()>9999)throw new ArchiveProblem(400,"请填写回忆的时间，或选择「时间记不清了」。");
        return switch(precision) {case "YEAR"->date.withDayOfYear(1);case "MONTH"->date.withDayOfMonth(1);default->date;};
    }
}
