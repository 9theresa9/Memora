package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class DraftApiTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ArchiveService archive;
    final JsonMapper json=new JsonMapper();
    MockMvc mvc; String owner; final Set<String> testOwners=new HashSet<>();
    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner="draft-"+UUID.randomUUID();testOwners.add(owner);
        db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",owner,"synthetic-hash");
    }
    @AfterEach void cleanup() {
        for(String who:testOwners) {
            db.update("DELETE FROM draft_write_limits WHERE owner=?",who);
            db.update("DELETE FROM draft_tombstones WHERE owner=?",who);
            db.update("DELETE FROM server_drafts WHERE owner=?",who);
            db.update("DELETE FROM fragment_photos WHERE fragment_id IN (SELECT id FROM fragments WHERE owner=?)",who);
            db.update("DELETE FROM photos WHERE entry_id IN (SELECT id FROM entries WHERE owner=?)",who);
            for(String table:List.of("topic_entries","reflections","fragments","topics","entries","stages","security_events","export_generations"))db.update("DELETE FROM "+table+" WHERE owner=?",who);
            db.update("DELETE FROM users WHERE username=?",who);
        }
    }
    @Test void recallIsExplicitPrivateAndRevisionChecked() throws Exception {
        String path="/api/drafts/"+key();
        var example=json.readTree(getClass().getResourceAsStream("/contracts/recall-sync.json")).path("draft").path("body");
        mvc.perform(write(path,example)).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("NEW")));
        mvc.perform(write(path,example)).andExpect(status().isOk()).andExpect(jsonPath("$.revision",is(1)));
        ((tools.jackson.databind.node.ObjectNode)example.path("form")).put("text","changed");
        mvc.perform(write(path,example)).andExpect(status().isConflict());
        mvc.perform(get("/api/drafts").with(user(owner))).andExpect(jsonPath("$",hasSize(0)));
        mvc.perform(get("/api/drafts?kind=recall").with(user(owner))).andExpect(jsonPath("$",hasSize(1)));
        mvc.perform(get(path).with(user("foreign"))).andExpect(status().isNotFound());
        mvc.perform(write(path+"/recover",Map.of("revision",1))).andExpect(jsonPath("$.form.rows[0].date",is("2018")));
        var row=(tools.jackson.databind.node.ObjectNode)example.path("form").path("rows").get(0);
        row.put("files","x");
        mvc.perform(write("/api/drafts/"+key(),example)).andExpect(status().isBadRequest());
        row.remove("files");row.put("stageId",key());
        mvc.perform(write("/api/drafts/"+key(),example)).andExpect(status().isNotFound());
    }
    @Test void savesIncompleteTypedDraftAndExplicitRecoveryNeverCreatesFinalRecords() throws Exception {
        String id=key();Map<String,Object> request=draft("entry",0,Map.of("body","","title","a start","date","2024-","precision","DAY"));
        Instant beforeSave=Instant.now();
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.id",is(id)))
            .andExpect(jsonPath("$.revision",is(1))).andExpect(jsonPath("$.form.body",is("")))
            .andExpect(jsonPath("$.target.status",is("NEW"))).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/api/drafts").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(1)))
            .andExpect(jsonPath("$[0].form").doesNotExist()).andExpect(jsonPath("$[0].attempt").doesNotExist())
            .andExpect(jsonPath("$[0].target.status",is("NEW")));
        mvc.perform(write("/api/drafts/"+id+"/recover",Map.of("revision",1))).andExpect(status().isOk())
            .andExpect(jsonPath("$.form.date",is("2024-")));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=?",Integer.class,owner)).isZero();
        JsonNode stored=node(mvc.perform(get("/api/drafts/"+id).with(user(owner))).andExpect(status().isOk()).andReturn());
        Instant observedAt=Instant.now();
        Instant created=Instant.parse(stored.get("createdAt").asString());
        Instant updated=Instant.parse(stored.get("updatedAt").asString());
        Instant expires=Instant.parse(stored.get("expiresAt").asString());
        assertThat(created).isBetween(beforeSave,observedAt);
        assertThat(updated).isBetween(beforeSave,observedAt).isEqualTo(created);
        assertThat(expires).isEqualTo(updated.plusSeconds(7*86400));
    }
    @Test void retriesAreIdempotentAndDraftRevisionIsIndependentFromTargetVersion() throws Exception {
        String target=entry(),id=key();Map<String,Object> request=draft("entry",0,Map.of("body","saved draft"));
        request.put("targetId",target);request.put("targetVersion",0);
        JsonNode first=node(mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andReturn());
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.revision",is(1)))
            .andExpect(jsonPath("$.expiresAt",is(first.get("expiresAt").asString())));
        request.put("form",Map.of("body","changed"));mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
        request.put("revision",1);mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk())
            .andExpect(jsonPath("$.revision",is(2))).andExpect(jsonPath("$.targetVersion",is(0)));
        assertThat(archive.entry(owner,target,false).body()).isEqualTo("final original");
        mvc.perform(write("/api/drafts/"+id+"/recover",Map.of("revision",1))).andExpect(status().isConflict());
        mvc.perform(write("/api/drafts/"+id+"/discard",Map.of("revision",1))).andExpect(status().isConflict());
        mvc.perform(write("/api/drafts/"+id+"/discard",Map.of("revision",2))).andExpect(status().isNoContent());
        mvc.perform(get("/api/drafts/"+id).with(user(owner))).andExpect(status().isNotFound());
        request.put("revision",2);mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
    }
    @Test void delayedInitialSaveCannotResurrectDiscardedDraft() throws Exception {
        String id=key();Map<String,Object> request=draft("entry",0,Map.of("body","explicitly discarded text"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());
        Instant before=Instant.now();
        mvc.perform(write("/api/drafts/"+id+"/discard",Map.of("revision",1))).andExpect(status().isNoContent());
        Instant after=Instant.now();
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
        mvc.perform(get("/api/drafts").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(0)));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE id=?",Integer.class,id)).isZero();
        Instant marker=db.queryForObject("SELECT expires_at FROM draft_tombstones WHERE owner=? AND id=?",(row,index)->DatabaseTime.instant(row,1),owner,id);
        assertThat(marker).isBetween(before.plusSeconds(7*86400).minusMillis(1),after.plusSeconds(7*86400).plusMillis(1));
    }
    @Test void delayedInitialSaveCannotResurrectExpiredDraftAfterCleanup() throws Exception {
        String id=key();Map<String,Object> request=draft("entry",0,Map.of("body","expired text"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());
        Instant old=Instant.now().minusSeconds(8*86400);
        db.update("UPDATE server_drafts SET created_at=?,updated_at=?,expires_at=? WHERE id=?",Timestamp.from(old),Timestamp.from(old),Timestamp.from(old.plusSeconds(7*86400)),id);
        mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of()))).andExpect(status().isOk());
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE id=?",Integer.class,id)).isZero();
    }
    @Test void strictAllowlistRejectsSecretsPhotosWrongTypesAndOversizeWithoutSaving() throws Exception {
        List<Map<String,Object>> forms=List.of(Map.of("body","x","password","secret"),Map.of("body","x","photos",List.of()),
            Map.of("body",Map.of("nested","payload")),Map.of("body",123),Map.of("body",true),Map.of("highlight","true"),Map.of("title","x".repeat(121)),
            Map.of("body","x".repeat(100001)),Map.of("entryIds",List.of(key())));
        for(var form:forms)mvc.perform(write("/api/drafts/"+key(),draft("entry",0,form))).andExpect(status().isBadRequest());
        Map<String,Object> forged=draft("entry",0,Map.of());forged.put("owner","other");
        mvc.perform(write("/api/drafts/"+key(),forged)).andExpect(status().isBadRequest());
        Map<String,Object> numeric=draft("entry",0,Map.of());numeric.put("revision","0");
        mvc.perform(write("/api/drafts/"+key(),numeric)).andExpect(status().isBadRequest());
        Map<String,Object> topic=draft("topic",0,Map.of("entryIds",List.of(4)));
        mvc.perform(write("/api/drafts/"+key(),topic)).andExpect(status().isBadRequest());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE owner=?",Integer.class,owner)).isZero();
    }
    @Test void fragmentAndTopicFieldsRoundTripAndReferencesAreOwnerScoped() throws Exception {
        String fragment=key(),topic=key(),ref=entry();
        mvc.perform(write("/api/drafts/"+fragment,draft("fragment",0,Map.of("body","片段 🌱","occurredOn","2024-","date","2024-","precision","YEAR"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.form.occurredOn",is("2024-")));
        mvc.perform(write("/api/drafts/"+topic,draft("topic",0,Map.of("title","","description","a thread","entryIds",List.of(ref)))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.form.entryIds[0]",is(ref)));
        mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of("entryIds",List.of(key()))))).andExpect(status().isNotFound());
        mvc.perform(write("/api/drafts/"+key(),draft("entry",0,Map.of("stageId",key())))).andExpect(status().isNotFound());
        mvc.perform(write("/api/drafts/"+key(),draft("fragment",0,Map.of("body","x".repeat(10001))))).andExpect(status().isBadRequest());
        mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of("entryIds",Collections.nCopies(201,ref))))).andExpect(status().isBadRequest());
    }
    @Test void uncertainOriginalTextAndKeySurviveLaterEditsAndCannotBeRetargeted() throws Exception {
        String id=key();Map<String,Object> request=draft("entry",0,Map.of("body","later editing"));
        Map<String,Object> attempt=new LinkedHashMap<>();attempt.put("submissionKey",request.get("submissionKey"));
        attempt.put("targetId",null);attempt.put("targetVersion",null);attempt.put("form",Map.of("body","immutable original","highlight",false));
        attempt.put("uncertain",true);attempt.put("hadFiles",true);request.put("attempt",attempt);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());
        request.put("revision",1);request.put("form",Map.of("body","more editing"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.form.body",is("immutable original")))
            .andExpect(jsonPath("$.attempt.hadFiles",is(true))).andExpect(jsonPath("$.form.body",is("more editing")));
        request.put("revision",2);attempt.put("form",Map.of("body","wrong new original"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
        request.put("attempt",null);mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
        mvc.perform(write("/api/drafts/"+id+"/recover",Map.of("revision",2))).andExpect(status().isOk())
            .andExpect(jsonPath("$.attempt.submissionKey",is(request.get("submissionKey"))))
            .andExpect(jsonPath("$.attempt.form.body",is("immutable original")));
    }
    @Test void definitivelyRejectedAttemptCanBeExplicitlyClearedBeforeAnotherCheckpoint() throws Exception {
        String id=key();Map<String,Object> request=draft("topic",0,Map.of("title","draft"));
        Map<String,Object> attempt=new LinkedHashMap<>();attempt.put("submissionKey",request.get("submissionKey"));
        attempt.put("targetId",null);attempt.put("targetVersion",null);attempt.put("form",Map.of("title","original"));
        attempt.put("uncertain",false);attempt.put("hadFiles",false);request.put("attempt",attempt);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());
        request.put("revision",1);request.put("attempt",null);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.attempt").isEmpty());
        attempt.put("form",Map.of("title","corrected"));request.put("attempt",attempt);request.put("revision",2);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.attempt.form.title",is("corrected")));
    }
    @Test void draftAndAttemptIdentityCannotChangeAndAttemptRejectsArbitraryData() throws Exception {
        String id=key();Map<String,Object> request=draft("fragment",0,Map.of("body","draft"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());request.put("revision",1);request.put("submissionKey",key());
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isConflict());
        Map<String,Object> attempt=new LinkedHashMap<>();attempt.put("submissionKey",request.get("submissionKey"));attempt.put("form",Map.of("body","x"));
        attempt.put("uncertain",true);attempt.put("hadFiles",false);attempt.put("files",List.of("photo"));request.put("attempt",attempt);request.put("revision",0);
        mvc.perform(write("/api/drafts/"+key(),request)).andExpect(status().isBadRequest());
    }
    @Test void recoveryExplainsStaleDeletedConvertedMissingAndAlreadySubmittedTargets() throws Exception {
        String target=entry(),id=key();Map<String,Object> request=draft("entry",0,Map.of("body","draft"));request.put("targetId",target);request.put("targetVersion",0);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("CURRENT")));
        db.update("UPDATE entries SET version=1 WHERE id=?",target);
        mvc.perform(write("/api/drafts/"+id+"/recover",Map.of("revision",1))).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("STALE")))
            .andExpect(jsonPath("$.target.currentVersion",is(1)));
        archive.changeTrash(owner,target,1,true);
        mvc.perform(get("/api/drafts/"+id).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("DELETED")));
        db.update("DELETE FROM entries WHERE id=?",target);
        mvc.perform(get("/api/drafts/"+id).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("MISSING")));
        String fragment=key(),converted=entry();db.update("INSERT INTO fragments(id,owner,body,date_precision,submission_key,converted_entry_id,conversion_key) VALUES(?,?,?,?,?,?,?)",fragment,owner,"old","UNKNOWN",key(),converted,key());
        Map<String,Object> fragmentDraft=draft("fragment",0,Map.of("body","edited"));fragmentDraft.put("targetId",fragment);fragmentDraft.put("targetVersion",0);
        mvc.perform(write("/api/drafts/"+key(),fragmentDraft)).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("CONVERTED")));
        Map<String,Object> submitted=draft("entry",0,Map.of("body","maybe saved"));String submittedId=key();
        mvc.perform(write("/api/drafts/"+submittedId,submitted)).andExpect(status().isOk());
        var form=new Forms.EntryForm();form.setBody("confirmed final");form.setPrecision("UNKNOWN");form.setSubmissionKey((String)submitted.get("submissionKey"));String saved=archive.saveEntry(owner,null,form,List.of());
        mvc.perform(write("/api/drafts/"+submittedId+"/recover",Map.of("revision",1))).andExpect(status().isOk()).andExpect(jsonPath("$.target.status",is("SUBMITTED")))
            .andExpect(jsonPath("$.target.currentId",is(saved)));
    }
    @Test void authenticationCsrfExpectedAccountAndForeignOwnerIsolationApply() throws Exception {
        String id=key();Map<String,Object> request=draft("entry",0,Map.of("body","private"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());
        String foreign="foreign-"+key();testOwners.add(foreign);db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",foreign,"synthetic-hash");
        mvc.perform(get("/api/drafts").with(user(foreign))).andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(0)));
        mvc.perform(get("/api/drafts/"+id).with(user(foreign))).andExpect(status().isNotFound());
        for(String suffix:List.of("","/recover","/discard")) {
            mvc.perform(post("/api/drafts/"+id+suffix).with(user(foreign)).with(csrf()).header("X-Archive-Account",foreign).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(suffix.isEmpty()?request:Map.of("revision",1)))).andExpect(status().isNotFound());
            mvc.perform(post("/api/drafts/"+id+suffix).with(user(owner)).with(csrf()).header("X-Archive-Account","wrong").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code",is("SESSION_CHANGED")));
            mvc.perform(post("/api/drafts/"+id+suffix).with(user(owner)).header("X-Archive-Account",owner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/drafts")).andExpect(status().isUnauthorized());
    }
    @Test void expiryHidesDraftAndDoesNotAllowStaleRecoveryOrUpdate() throws Exception {
        String id=key();Map<String,Object> request=draft("entry",0,Map.of("body","expired private text"));
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk());
        Instant old=Instant.now().minusSeconds(8*86400);
        db.update("UPDATE server_drafts SET created_at=?,updated_at=?,expires_at=? WHERE id=?",Timestamp.from(old),Timestamp.from(old),Timestamp.from(old.plusSeconds(7*86400)),id);
        mvc.perform(get("/api/drafts").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(0)));
        mvc.perform(get("/api/drafts/"+id).with(user(owner))).andExpect(status().isGone());
        mvc.perform(write("/api/drafts/"+id+"/recover",Map.of("revision",1))).andExpect(status().isGone());
        request.put("revision",1);mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isGone());
    }
    @Test void ownerCapacityAndDurableWriteRateAreBounded() throws Exception {
        for(int i=0;i<50;i++)mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of("title","draft "+i)))).andExpect(status().isOk());
        mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of()))).andExpect(status().isConflict());
        String id=db.queryForObject("SELECT id FROM server_drafts WHERE owner=? ORDER BY id LIMIT 1",String.class,owner);
        JsonNode saved=node(mvc.perform(get("/api/drafts/"+id).with(user(owner))).andReturn());
        Map<String,Object> request=draft("topic",1,Map.of("title","changed"));request.put("submissionKey",saved.get("submissionKey").asString());
        db.update("UPDATE draft_write_limits SET write_count=60 WHERE owner=?",owner);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isTooManyRequests());
        assertThat(db.queryForObject("SELECT revision FROM server_drafts WHERE id=?",Long.class,id)).isEqualTo(1);
        db.update("UPDATE draft_write_limits SET window_started_at=? WHERE owner=?",Timestamp.from(Instant.now().minusSeconds(61)),owner);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.revision",is(2)));
        db.update("UPDATE draft_write_limits SET write_count=60 WHERE owner=?",owner);
        mvc.perform(write("/api/drafts/"+id,request)).andExpect(status().isOk()).andExpect(jsonPath("$.revision",is(2)));
    }
    @Test void parserRejectsOversizeEnvelopeDuplicateKeysAndInvalidIdentity() throws Exception {
        mvc.perform(post("/api/drafts/"+key()).with(user(owner)).with(csrf()).header("X-Archive-Account",owner)
            .contentType(MediaType.APPLICATION_JSON).content(" ".repeat(1200001))).andExpect(status().isContentTooLarge());
        String raw=json.writeValueAsString(draft("entry",0,Map.of("body","x"))).replace("\"revision\":0","\"revision\":0,\"revision\":1");
        mvc.perform(post("/api/drafts/"+key()).with(user(owner)).with(csrf()).header("X-Archive-Account",owner)
            .contentType(MediaType.APPLICATION_JSON).content(raw)).andExpect(status().isBadRequest());
        Map<String,Object> request=draft("entry",0,Map.of());request.put("submissionKey","not-a-uuid");
        mvc.perform(write("/api/drafts/"+key(),request)).andExpect(status().isBadRequest());
        request.put("submissionKey",key());request.put("targetVersion",0);
        mvc.perform(write("/api/drafts/"+key(),request)).andExpect(status().isBadRequest());
    }
    @Test void concurrentCreateRetriesHaveOneResultAndConflictingEditsHaveOneWinner() throws Exception {
        String id=key();Map<String,Object> request=draft("fragment",0,Map.of("body","original"));CountDownLatch gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(4)) {
            List<Future<Integer>> results=new ArrayList<>();for(int i=0;i<4;i++)results.add(pool.submit(()->{gate.await();return mvc.perform(write("/api/drafts/"+id,request)).andReturn().getResponse().getStatus();}));
            gate.countDown();for(var result:results)assertThat(result.get(30,TimeUnit.SECONDS)).isEqualTo(200);
        }
        assertThat(db.queryForObject("SELECT revision FROM server_drafts WHERE id=?",Long.class,id)).isEqualTo(1);
        CountDownLatch editGate=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)) {
            var a=new LinkedHashMap<>(request);a.put("revision",1);a.put("form",Map.of("body","A"));
            var b=new LinkedHashMap<>(request);b.put("revision",1);b.put("form",Map.of("body","B"));
            Future<Integer> first=pool.submit(()->{editGate.await();return mvc.perform(write("/api/drafts/"+id,a)).andReturn().getResponse().getStatus();});
            Future<Integer> second=pool.submit(()->{editGate.await();return mvc.perform(write("/api/drafts/"+id,b)).andReturn().getResponse().getStatus();});
            editGate.countDown();assertThat(List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
    }
    @Test void concurrentCapacityCannotExceedFiftyAndExpiredRowsMakeSpace() throws Exception {
        for(int i=0;i<49;i++)mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of()))).andExpect(status().isOk());
        CountDownLatch gate=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)) {
            Future<Integer> a=pool.submit(()->{gate.await();return mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of()))).andReturn().getResponse().getStatus();});
            Future<Integer> b=pool.submit(()->{gate.await();return mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of()))).andReturn().getResponse().getStatus();});
            gate.countDown();assertThat(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE owner=?",Integer.class,owner)).isEqualTo(50);
        String expired=db.queryForObject("SELECT id FROM server_drafts WHERE owner=? ORDER BY id LIMIT 1",String.class,owner);
        Instant old=Instant.now().minusSeconds(8*86400);
        db.update("UPDATE server_drafts SET created_at=?,updated_at=?,expires_at=? WHERE id=?",Timestamp.from(old),Timestamp.from(old),Timestamp.from(old.plusSeconds(7*86400)),expired);
        mvc.perform(write("/api/drafts/"+key(),draft("topic",0,Map.of()))).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE owner=?",Integer.class,owner)).isEqualTo(50);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM server_drafts WHERE id=?",Integer.class,expired)).isZero();
    }
    String key(){return UUID.randomUUID().toString();}
    String entry(){var f=new Forms.EntryForm();f.setBody("final original");f.setPrecision("UNKNOWN");return archive.saveEntry(owner,null,f,List.of());}
    Map<String,Object> draft(String kind,long revision,Map<String,Object> form){var d=new LinkedHashMap<String,Object>();d.put("kind",kind);d.put("revision",revision);d.put("targetId",null);d.put("targetVersion",null);d.put("submissionKey",key());d.put("form",form);d.put("attempt",null);return d;}
    JsonNode node(MvcResult result) throws Exception {return json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));}
    MockHttpServletRequestBuilder write(String path,Object body){return post(path).with(user(owner)).with(csrf()).header("X-Archive-Account",owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));}
}
