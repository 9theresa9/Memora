package com.jianzhang.journal.draft;

import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import static com.jianzhang.journal.draft.DraftModels.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class DraftService {
    private static final int MAX_DRAFTS=50,MAX_WRITES=60;
    private static final Duration RETENTION=Duration.ofDays(7);
    private final JdbcTemplate db;
    public DraftService(JdbcTemplate db){this.db=db;}
    private record Row(String id,String kind,String targetId,Long targetVersion,String key,long revision,String payload,
                       Instant created,Instant updated,Instant expires) {}
    private static final RowMapper<Row> ROW=(r,n)->new Row(r.getString("id"),r.getString("kind"),r.getString("target_id"),
        r.getObject("target_version",Long.class),r.getString("submission_key"),r.getLong("revision"),r.getString("payload_json"),
        DatabaseTime.instant(r,r.findColumn("created_at")),DatabaseTime.instant(r,r.findColumn("updated_at")),DatabaseTime.instant(r,r.findColumn("expires_at")));
    private static final String METADATA="id,kind,target_id,target_version,submission_key,revision,NULL AS payload_json,created_at,updated_at,expires_at";

    @Transactional(readOnly=true)
    public List<Summary> list(String owner,boolean recall) {
        String filter=recall?"kind='recall'":"kind<>'recall'";
        return db.query("SELECT "+METADATA+" FROM server_drafts WHERE owner=? AND expires_at>? AND "+filter+" ORDER BY updated_at DESC,id LIMIT 50",ROW,
            owner,time(Instant.now())).stream().map(r->new Summary(r.id,r.kind,r.revision,r.targetId,r.targetVersion,r.key,
                r.created.toString(),r.updated.toString(),r.expires.toString(),target(owner,r))).toList();
    }
    @Transactional(readOnly=true)
    public Detail detail(String owner,String id){return detail(owner,active(owner,id));}
    @Transactional(readOnly=true)
    public Detail recover(String owner,String id,long revision) {
        Row row=active(owner,id);if(row.revision!=revision)throw revisionConflict();return detail(owner,row);
    }
    @Transactional
    public void discard(String owner,String id,long revision) {
        lockOwner(owner);Row row=find(owner,id);
        if(row==null)throw ArchiveProblem.missing();
        if(row.revision!=revision)throw revisionConflict();
        tombstone(owner,id,Instant.now().truncatedTo(ChronoUnit.MICROS));
    }
    @Transactional
    public Detail save(String owner,String id,DraftPayload.Save request) {
        checkId(id);lockOwner(owner);
        Row old=find(owner,id);Instant now=Instant.now().truncatedTo(ChronoUnit.MICROS);
        db.update("DELETE FROM draft_tombstones WHERE owner=? AND expires_at<=?",owner,time(now));
        if(old!=null) {
            requireActive(old,now);requireIdentity(old,request);
            JsonNode stored=payload(old);
            if(request.revision()==old.revision-1&&stored.get("form").equals(request.form())&&stored.get("attempt").equals(request.attempt()))
                return detail(owner,old);
            if(request.revision()!=old.revision)throw revisionConflict();
            immutableAttempt(stored.get("attempt"),request.attempt());
            references(owner,request,stored);
        } else {
            // No owner data is returned for a UUID already used by somebody else.
            if(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE id=?",Integer.class,id)>0)throw ArchiveProblem.missing();
            if(db.queryForObject("SELECT COUNT(*) FROM draft_tombstones WHERE owner=? AND id=?",Integer.class,owner,id)>0)
                throw new ArchiveProblem(409,"这份草稿已经丢弃或过期。请使用新的草稿标识，避免恢复已清除的文字。");
            if(db.queryForObject("SELECT COUNT(*) FROM draft_tombstones WHERE id=?",Integer.class,id)>0)throw ArchiveProblem.missing();
            if(request.revision()!=0)throw revisionConflict();
            if(request.targetId()!=null&&!exists(owner,table(request.kind()),request.targetId()))throw ArchiveProblem.missing();
            references(owner,request,null);
        }
        // Expired private content is cleaned only within this owner's successful save transaction.
        for(String expired:db.query("SELECT id FROM server_drafts WHERE owner=? AND expires_at<=?",(r,n)->r.getString(1),owner,time(now)))
            tombstone(owner,expired,now);
        if(old==null&&db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE owner=?",Integer.class,owner)>=MAX_DRAFTS)
            throw new ArchiveProblem(409,"最多保留 50 份草稿，请先恢复或丢弃一些草稿。");
        rate(owner,now);
        if(old==null) {
            db.update("INSERT INTO server_drafts(id,owner,kind,target_id,target_version,submission_key,revision,payload_json,created_at,updated_at,expires_at) VALUES(?,?,?,?,?,?,1,?,?,?,?)",
                id,owner,request.kind(),request.targetId(),request.targetVersion(),request.submissionKey(),request.json(),time(now),time(now),time(now.plus(RETENTION)));
        } else {
            if(old.revision==Long.MAX_VALUE)throw revisionConflict();
            int changed=db.update("UPDATE server_drafts SET revision=revision+1,payload_json=?,updated_at=?,expires_at=? WHERE owner=? AND id=? AND revision=?",
                request.json(),time(now),time(now.plus(RETENTION)),owner,id,old.revision);
            if(changed!=1)throw revisionConflict();
        }
        return detail(owner,Objects.requireNonNull(find(owner,id)));
    }
    private void tombstone(String owner,String id,Instant now) {
        // One owner row lock covers replacing text with its bounded, content-free anti-replay marker.
        db.update("DELETE FROM server_drafts WHERE owner=? AND id=?",owner,id);
        db.update("INSERT INTO draft_tombstones(id,owner,expires_at) VALUES(?,?,?)",id,owner,time(now.plus(RETENTION)));
    }
    private void lockOwner(String owner) {
        if(db.query("SELECT username FROM users WHERE username=? FOR UPDATE",(r,n)->r.getString(1),owner).isEmpty())throw ArchiveProblem.missing();
    }
    private Row find(String owner,String id) {
        checkId(id);return db.query("SELECT * FROM server_drafts WHERE owner=? AND id=?",ROW,owner,id).stream().findFirst().orElse(null);
    }
    private Row active(String owner,String id) {
        Row row=find(owner,id);if(row==null)throw ArchiveProblem.missing();requireActive(row,Instant.now());return row;
    }
    private void requireActive(Row row,Instant now){if(!row.expires.isAfter(now))throw new ArchiveProblem(410,"这份草稿已超过七天保留期，无法恢复。当前编辑中的文字仍保留在这里。");}
    private Detail detail(String owner,Row row) {
        JsonNode content=payload(row);return new Detail(row.id,row.kind,row.revision,row.targetId,row.targetVersion,row.key,
            content.get("form"),content.get("attempt"),row.created.toString(),row.updated.toString(),row.expires.toString(),target(owner,row));
    }
    private JsonNode payload(Row row){return DraftPayload.validateStored(row.kind,row.targetId,row.targetVersion,row.key,row.payload);}
    private void requireIdentity(Row old,DraftPayload.Save request) {
        if(!old.kind.equals(request.kind())||!Objects.equals(old.targetId,request.targetId())||!Objects.equals(old.targetVersion,request.targetVersion())||!old.key.equals(request.submissionKey()))
            throw new ArchiveProblem(409,"草稿的原记录与提交标识不能更换，请先明确丢弃旧草稿再建立新草稿。");
    }
    private void immutableAttempt(JsonNode old,JsonNode next) {
        if(old.isNull())return;
        if(next.isNull()){if(old.get("uncertain").booleanValue())throw attemptConflict();return;}
        if(!old.get("form").equals(next.get("form"))||!old.get("hadFiles").equals(next.get("hadFiles"))||
            (old.get("uncertain").booleanValue()&&!next.get("uncertain").booleanValue()))throw attemptConflict();
    }
    private void references(String owner,DraftPayload.Save request,JsonNode previous) {
        Map<String,Set<String>> before=previous==null?Map.of():references(previous.get("form"),previous.get("attempt"));
        for(var group:references(request.form(),request.attempt()).entrySet())for(String id:group.getValue())
            if(!before.getOrDefault(group.getKey(),Set.of()).contains(id)&&!exists(owner,group.getKey(),id))throw ArchiveProblem.missing();
    }
    private Map<String,Set<String>> references(JsonNode form,JsonNode attempt) {
        Map<String,Set<String>> refs=new HashMap<>();collectReferences(refs,form);
        if(!attempt.isNull())collectReferences(refs,attempt.get("form"));return refs;
    }
    private void collectReferences(Map<String,Set<String>> refs,JsonNode form) {
        for(JsonNode row:form.path("rows"))collectReferences(refs,row);
        JsonNode stage=form.get("stageId");if(stage!=null&&stage.isString()&&!stage.asString().isEmpty())refs.computeIfAbsent("stages",key->new HashSet<>()).add(stage.asString());
        JsonNode entries=form.get("entryIds");if(entries!=null)for(JsonNode id:entries)refs.computeIfAbsent("entries",key->new HashSet<>()).add(id.asString());
    }
    private boolean exists(String owner,String table,String id) {
        return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE owner=? AND id=?",Integer.class,owner,id)>0;
    }
    private record TargetRow(String id,long version,boolean deleted,boolean converted) {}
    private Target target(String owner,Row draft) {
        if(draft.kind.equals("recall"))return new Target("NEW",null,null);
        String table=table(draft.kind),extra=switch(draft.kind){case "entry"->"deleted_at,NULL AS converted_entry_id";case "fragment"->"deleted_at,converted_entry_id";default->"NULL AS deleted_at,NULL AS converted_entry_id";};
        List<TargetRow> rows=db.query("SELECT id,version,"+extra+" FROM "+table+" WHERE owner=? AND "+(draft.targetId==null?"submission_key":"id")+"=?",
            (r,n)->new TargetRow(r.getString("id"),r.getLong("version"),r.getObject("deleted_at")!=null,r.getString("converted_entry_id")!=null),owner,draft.targetId==null?draft.key:draft.targetId);
        if(rows.isEmpty())return new Target(draft.targetId==null?"NEW":"MISSING",null,null);
        TargetRow current=rows.getFirst();String status=current.deleted?"DELETED":current.converted?"CONVERTED":draft.targetId==null?"SUBMITTED":
            current.version==draft.targetVersion?"CURRENT":"STALE";
        return new Target(status,current.version,current.id);
    }
    private static String table(String kind){return switch(kind){case "entry"->"entries";case "fragment"->"fragments";case "topic"->"topics";default->throw new IllegalArgumentException("Invalid draft kind");};}
    private record Rate(Instant start,int count) {}
    private void rate(String owner,Instant now) {
        List<Rate> rows=db.query("SELECT window_started_at,write_count FROM draft_write_limits WHERE owner=?",(r,n)->new Rate(DatabaseTime.instant(r,1),r.getInt(2)),owner);
        if(rows.isEmpty())db.update("INSERT INTO draft_write_limits(owner,window_started_at,write_count) VALUES(?,?,1)",owner,time(now));
        else if(!rows.getFirst().start.plusSeconds(60).isAfter(now))db.update("UPDATE draft_write_limits SET window_started_at=?,write_count=1 WHERE owner=?",time(now),owner);
        else {
            if(rows.getFirst().count>=MAX_WRITES)throw new ArchiveProblem(429,"草稿保存太频繁，请稍等一分钟再试。文字仍保留在当前编辑器中。");
            db.update("UPDATE draft_write_limits SET write_count=write_count+1 WHERE owner=?",owner);
        }
    }
    private static Timestamp time(Instant instant){return Timestamp.from(instant);}
    private static void checkId(String id){try{DraftPayload.uuid(id);}catch(IllegalArgumentException e){throw new ArchiveProblem(400,"草稿标识无效。");}}
    private static ArchiveProblem revisionConflict(){return new ArchiveProblem(409,"这份草稿已在别处更新。请保留当前文字，并重新查看服务器草稿。");}
    private static ArchiveProblem attemptConflict(){return new ArchiveProblem(409,"上次提交结果仍待确认，不能改写或移除原提交内容。请先确认结果或明确丢弃草稿。");}
}
