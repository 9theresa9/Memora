package com.jianzhang.journal.archive.application;

import com.jianzhang.journal.archive.domain.ArchiveModels;
import com.jianzhang.journal.media.application.PhotoAssets;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.InvalidForm;
import com.jianzhang.journal.shared.Sha256;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import static com.jianzhang.journal.archive.application.MemoryModels.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.regex.Pattern;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
        String filter="WHERE f.owner=? AND f.deleted_at IS "+(trash?"NOT ":"")+"NULL";
        var fragments=db.query(FRAGMENTS+filter+" ORDER BY f.created_at DESC,f.id",FRAGMENT,owner);
        return withPhotos(fragments,filter,owner);
    }
    private static final int PAGE_SIZE=30, INDEX_SIZE=128;
    @Transactional(readOnly=true)
    public FragmentPage fragmentPage(String owner,boolean trash,int page) {
        InvalidForm.require(page>=0,"page","页码不能为负数。");
        var items=db.query(FRAGMENTS+"WHERE f.owner=? AND f.deleted_at IS "+(trash?"NOT ":"")
            +"NULL ORDER BY f.created_at DESC,f.id LIMIT ? OFFSET ?",FRAGMENT,owner,PAGE_SIZE+1,(long)page*PAGE_SIZE);
        boolean more=items.size()>PAGE_SIZE;
        if(more)items.removeLast();
        return new FragmentPage(details(owner,items),page,more);
    }
    private List<FragmentDetail> details(String owner,List<Fragment> items) {
        if(items.isEmpty())return List.of();
        List<String> params=new ArrayList<>();
        params.add(owner);
        items.forEach(item->params.add(item.id()));
        return withPhotos(items,"WHERE f.owner=? AND f.id IN ("+placeholders(items.size())+")",params.toArray());
    }
    private static String placeholders(int count) {
        return String.join(",",Collections.nCopies(count,"?"));
    }

    private static final Pattern TIME=Pattern.compile("^(?:\\[\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d+)?\\]|\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d+)?(?= |$)) *");
    private static final Pattern SPACES=Pattern.compile("\\p{IsWhite_Space}+");
    @Transactional(readOnly=true)
    public FragmentIndex fragmentIndex(String owner,String after) {
        if(!after.isEmpty())ArchiveService.validateKey(after);
        MessageDigest digest=Sha256.newDigest();
        record Hint(String id,String hash) {}
        var items=db.query("SELECT id,body FROM fragments WHERE owner=? AND deleted_at IS NULL AND id>? ORDER BY id LIMIT ?",
            (r,n)->new Hint(r.getString(1),hash(digest,r.getString(2))),owner,after,INDEX_SIZE+1);
        boolean more=items.size()>INDEX_SIZE;
        if(more)items.removeLast();
        return new FragmentIndex(items.stream().map(Hint::hash).toList(),more?items.getLast().id():null);
    }

    private static String hash(MessageDigest digest,String body) {
        String text=SPACES.matcher(Normalizer.normalize(body,Normalizer.Form.NFC)).replaceAll(" ").strip();
        return HexFormat.of().formatHex(digest.digest(TIME.matcher(text).replaceFirst("").getBytes(StandardCharsets.UTF_8)));
    }

    public record Changes(String cursor,boolean reset,Set<String> added,Set<String> removed) {}
    private record Fingerprint(long version,String hash) {}
    private record Snapshot(String cursor,long created,Map<String,Fingerprint> rows) {
        Set<String> hashes(){
            Set<String> result=new HashSet<>();
            rows.values().forEach(row->result.add(row.hash()));
            return result;
        }
    }
    // One bounded snapshot per recent account. Never cache the text. A stale
    // cursor (including a concurrent device's cursor) simply triggers a reset.
    private final Map<String,Snapshot> recent=new LinkedHashMap<>();
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Changes changes(String owner,String since) {
        if(!since.isEmpty())ArchiveService.validateKey(since);
        Snapshot cached;
        synchronized(recent){
            recent.values().removeIf(s->System.currentTimeMillis()-s.created()>900000L);
            cached=recent.get(owner);
        }
        boolean reset=cached==null||!cached.cursor().equals(since);
        Map<String,Fingerprint> previous=cached==null?Map.of():cached.rows();
        Map<String,Fingerprint> rows=new HashMap<>();
        List<String> missing=new ArrayList<>();
        db.query("SELECT id,version FROM fragments WHERE owner=? AND deleted_at IS NULL LIMIT 20001",r->{
            String id=r.getString(1);
            Fingerprint old=previous.get(id);
            if(old!=null&&old.version()==r.getLong(2))rows.put(id,old);
            else missing.add(id);
        },owner);
        if(rows.size()+missing.size()>20000)return null;
        if(cached!=null&&missing.isEmpty()&&rows.size()==previous.size())
            return new Changes(cached.cursor(),reset,reset?cached.hashes():Set.of(),Set.of());
        MessageDigest digest=Sha256.newDigest();
        for(int i=0;i<missing.size();i+=256) {
            var ids=missing.subList(i,Math.min(i+256,missing.size()));
            List<String> args=new ArrayList<>();args.add(owner);args.addAll(ids);
            db.query("SELECT id,version,body FROM fragments WHERE owner=? AND deleted_at IS NULL AND id IN ("+placeholders(ids.size())+")",
                r->{rows.put(r.getString(1),new Fingerprint(r.getLong(2),hash(digest,r.getString(3))));},args.toArray());
        }
        Snapshot next=new Snapshot(UUID.randomUUID().toString(),System.currentTimeMillis(),rows);
        synchronized(recent){
            recent.remove(owner);
            if(recent.size()>=4)recent.remove(recent.keySet().iterator().next());
            recent.put(owner,next);
        }
        Set<String> added=next.hashes(),removed=new HashSet<>();
        if(!reset){
            Set<String> old=cached.hashes();
            removed.addAll(old);
            removed.removeAll(added);
            added.removeAll(old);
        }
        return new Changes(next.cursor(),reset,added,removed);
    }

    // Lock once for the create-key lookup and insertion. Reuse normal conversion
    // semantics inside this transaction so a failed destination rolls back the batch.
    @Transactional
    public List<FragmentDetail> collect(String owner,List<BatchItem> items) {
        var keys=new LinkedHashSet<String>();
        for(var item:items){
            ArchiveService.validateKey(item.submissionKey());
            InvalidForm.require(keys.add(item.submissionKey()),"submissionKey","请勿重复使用收录标识。");
            if(item.conversion()!=null){
                ArchiveService.validateKey(item.conversion().submissionKey());
                InvalidForm.require(Objects.equals(item.conversion().version(),0L),"version","仅支持新片段。");
            }
        }
        submissionLock();
        String params=placeholders(keys.size());
        var args=new ArrayList<String>();args.add(owner);args.addAll(keys);
        record Saved(Fragment fragment,String conversionKey) {}
        Map<String,Saved> previous=new HashMap<>();
        db.query("SELECT f.*, FALSE converted_unavailable FROM fragments f WHERE owner=? AND submission_key IN ("+params+") FOR UPDATE",
            r->{previous.put(r.getString("submission_key"),new Saved(FRAGMENT.mapRow(r,0),r.getString("conversion_key")));},args.toArray());
        var inserts=new ArrayList<Object[]>();
        var ids=new LinkedHashMap<String,String>();
        for(var item:items){
            var date=normalizeDate(item.occurredOn(),item.precision());
            var saved=previous.get(item.submissionKey());
            String id;
            if(saved==null){
                id=UUID.randomUUID().toString();
                inserts.add(new Object[]{id,owner,item.body(),date,item.precision(),item.submissionKey()});
            } else {
                var old=saved.fragment();
                if(old.deleted()||!old.body().equals(item.body())||!Objects.equals(date,old.occurredOn())
                    ||!old.precision().equals(item.precision())||old.version()!=(item.conversion()==null?0:1)
                    ||!Objects.equals(saved.conversionKey(),item.conversion()==null?null:item.conversion().submissionKey()))
                    throw ArchiveProblem.conflict();
                id=old.id();
            }
            ids.put(item.submissionKey(),id);
        }
        if(!inserts.isEmpty())db.batchUpdate("INSERT INTO fragments(id,owner,body,occurred_on,date_precision,submission_key) VALUES(?,?,?,?,?,?)",inserts);
        for(var item:items)if(item.conversion()!=null&&!previous.containsKey(item.submissionKey()))
            convert(owner,ids.get(item.submissionKey()),item.conversion());
        Map<String,Fragment> results=new HashMap<>();
        db.query(FRAGMENTS+"WHERE f.owner=? AND f.submission_key IN ("+params+")",
            r->{results.put(r.getString("submission_key"),FRAGMENT.mapRow(r,0));},args.toArray());
        return details(owner,keys.stream().map(results::get).toList());
    }

    @Transactional(readOnly=true)
    public FragmentDetail fragmentDetail(String owner,String id,boolean includeTrash) {
        Fragment item=fragment(owner,id,includeTrash,false);
        return withPhotos(List.of(item),"WHERE f.owner=? AND f.id=?",owner,id).getFirst();
    }

    // Match the fragment selection inside the same transaction. Never fetch photo bytes for a list.
    private List<FragmentDetail> withPhotos(List<Fragment> items,String filter,Object... params) {
        if(items.isEmpty())return List.of();
        Map<String,FragmentDetail> details=new LinkedHashMap<>();
        for(Fragment item:items)
            details.put(item.id(),new FragmentDetail(item,new ArrayList<>(),new ArrayList<>()));
        db.query("""
            SELECT p.fragment_id,p.id,p.content_type,p.deleted_at
            FROM fragment_photos p JOIN fragments f ON f.id=p.fragment_id
            """+filter+" ORDER BY p.fragment_id,p.created_at,p.id",r->{
                var item=details.get(r.getString("fragment_id"));
                if(item==null)return;
                var photos=r.getObject("deleted_at")==null?item.photos():item.removedPhotos();
                photos.add(new ArchiveModels.Photo(r.getString("id"),r.getString("content_type")));
            },params);
        return List.copyOf(details.values());
    }
    private Fragment fragment(String owner,String id,boolean includeTrash,boolean lock) {
        // Lock only the aggregate row: avoid opening a repeatable-read snapshot in a nested lookup before a lock wait.
        String select=lock?"SELECT f.*, FALSE converted_unavailable FROM fragments f ":FRAGMENTS;
        return db.query(select+"WHERE f.owner=? AND f.id=?"+(includeTrash?"":" AND f.deleted_at IS NULL")+(lock?" FOR UPDATE":""),FRAGMENT,owner,id)
            .stream().findFirst().orElseThrow(ArchiveProblem::missing);
    }
    private static void validateIntent(String id,Long version,String key) {
        if (id == null) {
            InvalidForm.require(key!=null&&!key.isBlank(),"submissionKey","请提供本次提交的唯一标识。");
        } else {
            InvalidForm.require(version!=null&&version>=0,"version","请提供当前记录的版本。");
        }
    }

    @Transactional
    public String saveFragment(String owner,String id,FragmentRequest form,List<PhotoUpload> files) {
        validateIntent(id,form.getVersion(),form.getSubmissionKey());
        if(id==null) {
            submissionLock();ArchiveService.validateKey(form.getSubmissionKey());
            String existing=existing("fragments",owner,form.getSubmissionKey());if(existing!=null)return existing;
        } else {
            Fragment old=fragment(owner,id,true,true);requireEditable(old,form.getVersion());
        }
        requireText(form.getBody(),10000,"body",true);
        LocalDate date=normalizeDate(form.getOccurredOn(),form.getPrecision());
        if (files == null) {
            files = List.of();
        }
        if (!files.isEmpty()) {
            int existingPhotos = id == null ? 0 : db.queryForObject(
                "SELECT COUNT(*) FROM fragment_photos WHERE fragment_id=? AND deleted_at IS NULL",Integer.class,id);
            if (existingPhotos + files.size() > 6) {
                throw new ArchiveProblem(400,"每条碎片最多放 6 张照片，请先移除一些再添加。");
            }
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
        for(var file:files){PhotoStorage.Asset photo=assets.save(file);db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,asset_id) VALUES(?,?,?,?)",
            UUID.randomUUID().toString(),id,photo.contentType(),photo.id());}
        return id;
    }
    @Transactional
    public String convert(String owner,String id,ConversionRequest form) {
        InvalidForm.require(form.version()!=null&&form.version()>=0,"version","请提供当前记录的版本。");
        ArchiveService.validateKey(form.submissionKey());
        InvalidForm.require(form.stageId()!=null&&!form.stageId().isBlank(),"stageId","请选择这段经历所属的人生阶段。");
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
        return new TopicDetail(topic,archive.topicEntries(owner,id));
    }
    @Transactional
    public String saveTopic(String owner,String id,TopicRequest form) {
        validateIntent(id,form.version(),form.submissionKey());
        Set<String> previous=new HashSet<>();
        if(id==null) {
            submissionLock();ArchiveService.validateKey(form.submissionKey());
            String existing=existing("topics",owner,form.submissionKey());if(existing!=null)return existing;
        } else {
            Topic old=topic(owner,id,true);if(old.version()!=form.version())throw ArchiveProblem.conflict();
            previous.addAll(db.query("SELECT entry_id FROM topic_entries WHERE owner=? AND topic_id=?",(r,n)->r.getString(1),owner,id));
        }
        requireText(form.title(),120,"title",true);requireText(form.description(),10000,"description",false);
        InvalidForm.require(form.entryIds()!=null&&form.entryIds().size()<=200,"entryIds","一个专题最多包含 200 段经历。");
        Set<String> unique=new HashSet<>();
        for(String entryId:form.entryIds()) {
            InvalidForm.require(entryId!=null&&!entryId.isBlank()&&entryId.length()<=36,"entryIds","请选择有效的经历。");
            InvalidForm.require(unique.add(entryId),"entryIds","同一段经历不能重复添加。");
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
        InvalidForm.require((!nonblank||(value!=null&&!value.isBlank()))&&(value==null||value.length()<=max),field,"请填写有效内容，最多 "+max+" 字。");
    }
    private LocalDate normalizeDate(LocalDate date,String precision) {
        ArchiveService.validateOption(precision,ArchiveModels.PRECISIONS);
        if("UNKNOWN".equals(precision))return null;
        if(date==null||date.getYear()<1||date.getYear()>9999)throw new ArchiveProblem(400,"请填写回忆的时间，或选择「时间记不清了」。");
        return switch(precision) {case "YEAR"->date.withDayOfYear(1);case "MONTH"->date.withDayOfMonth(1);default->date;};
    }
}
