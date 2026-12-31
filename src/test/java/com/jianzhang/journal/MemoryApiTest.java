package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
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
class MemoryApiTest {
    @Test void changesCompareSetsAndRejectForeignCursors() throws Exception {
        String url="/api/fragments/changes";
        String id=key();
        for(String item:List.of(id,key()))db.update("INSERT INTO fragments(id,owner,body,date_precision,submission_key) VALUES(?,?,?,'UNKNOWN',?)",item,owner,"经历",key());
        var first=node(mvc.perform(get(url).with(user(owner))).andExpect(jsonPath("$.added",hasSize(1))).andReturn());
        String cursor=first.path("cursor").asString();
        mvc.perform(get(url).param("since",cursor).with(user("foreign"))).andExpect(jsonPath("$.reset",is(true))).andExpect(jsonPath("$.added",hasSize(0)));
        db.update("DELETE FROM fragments WHERE id=?",id);
        var second=node(mvc.perform(get(url).param("since",cursor).with(user(owner))).andExpect(jsonPath("$.reset",is(false)))
            .andExpect(jsonPath("$.removed",hasSize(0))).andReturn());
        db.update("UPDATE fragments SET version=version+1,body='新经历' WHERE owner=?",owner);
        mvc.perform(get(url).param("since",second.path("cursor").asString()).with(user(owner)))
            .andExpect(jsonPath("$.removed[0]",is(first.path("added").get(0).asString()))).andExpect(jsonPath("$.added",hasSize(1)));
        mvc.perform(get(url).param("since","bad").with(user(owner))).andExpect(status().isBadRequest());
    }
    @Test void recallContractAndAccountIsolation() throws Exception {
        JsonNode fixture;
        try(var in=getClass().getResourceAsStream("/contracts/recall.json")){fixture=json.readTree(in);}
        var body=fixture.at("/batch/request");
        var path=fixture.at("/batch/path").asString();
        mvc.perform(post(path).with(user(owner)).header("X-Archive-Account",owner).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
            .andExpect(status().isForbidden());
        var saved=node(mvc.perform(write(path,body)).andExpect(status().isOk()).andReturn());
        assertThat(saved.at("/0/fragment/dateLabel")).isEqualTo(fixture.at("/batch/response/0/fragment/dateLabel"));
        var page=fixture.at("/page/path").asString();
        assertThat(node(mvc.perform(get(page).with(user(owner))).andReturn()).get("items")).isEqualTo(saved);
        String index=fixture.at("/index/path").asString();
        assertThat(node(mvc.perform(get(index).with(user(owner))).andReturn())).isEqualTo(fixture.at("/index/response"));
        mvc.perform(get(index).with(user("foreign"))).andExpect(jsonPath("$.hashes",hasSize(0)));
        mvc.perform(get(page).with(user("foreign"))).andExpect(jsonPath("$.items",hasSize(0)));
        mvc.perform(get(index).param("after","invalid").with(user(owner))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/fragments/page?page=-1").with(user(owner))).andExpect(status().isBadRequest());
        mvc.perform(write("/api/fragments/"+saved.at("/0/fragment/id").asString()+"/trash",Map.of("version",0))).andExpect(status().isNoContent());
        mvc.perform(get(index).with(user(owner))).andExpect(jsonPath("$.hashes",hasSize(0)));
        mvc.perform(get("/api/fragments/page?trash=true").with(user(owner))).andExpect(jsonPath("$.items",hasSize(1)));
        mvc.perform(write(path,body)).andExpect(status().isConflict());
    }
    @Test void atomicBatchOnlyReplaysSameSourceAndConversion() throws Exception {
        String path="/api/fragments/batch";
        var first=Map.of("body","一","precision","UNKNOWN","submissionKey",key());
        var second=new HashMap<String,Object>(Map.of("body","二","precision","UNKNOWN","submissionKey",key()));
        var request=Map.of("items",List.of(first,second));
        var conversion=new HashMap<String,Object>(Map.of("stageId",key(),"submissionKey",key(),"version",0));
        second.put("conversion",conversion);
        mvc.perform(write(path,request)).andExpect(status().isNotFound());
        mvc.perform(get("/api/fragments").with(user(owner))).andExpect(jsonPath("$",hasSize(0)));
        conversion.put("stageId",stage(owner));
        var saved=node(mvc.perform(write(path,request)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].fragment.body",is("一"))).andExpect(jsonPath("$[1].fragment.convertedEntryId",notNullValue())).andReturn());
        assertThat(node(mvc.perform(write(path,request)).andExpect(status().isOk()).andReturn())).isEqualTo(saved);
        assertThat(archive.count(owner,"entries")).isOne();
        second.put("body","不同原文");
        mvc.perform(write(path,request)).andExpect(status().isConflict());
        mvc.perform(write(path,Map.of("items",List.of(first,first)))).andExpect(status().isBadRequest());
        mvc.perform(write(path,Map.of("items",List.of()))).andExpect(status().isBadRequest());
        mvc.perform(write(path,Map.of("items",Collections.nCopies(21,first)))).andExpect(status().isBadRequest());
    }
    @Test void recallIndexCursorAndInboxPageBoundaries() throws Exception {
        for(int i=0;i<129;i++)db.update("INSERT INTO fragments(id,owner,body,date_precision,submission_key) VALUES(?,?,?,'UNKNOWN',?)",key(),owner,"经历"+i,key());
        String next=node(mvc.perform(get("/api/fragments/index").with(user(owner))).andExpect(jsonPath("$.hashes",hasSize(128))).andReturn()).get("next").asString();
        mvc.perform(get("/api/fragments/index").param("after",next).with(user(owner))).andExpect(jsonPath("$.hashes",hasSize(1))).andExpect(jsonPath("$.next",nullValue()));
        mvc.perform(get("/api/fragments/page").with(user(owner))).andExpect(jsonPath("$.items",hasSize(30))).andExpect(jsonPath("$.hasNext",is(true)));
        mvc.perform(get("/api/fragments/page?page=4").with(user(owner))).andExpect(jsonPath("$.items",hasSize(9))).andExpect(jsonPath("$.hasNext",is(false)));
    }
    @Autowired WebApplicationContext context;
    @Autowired ArchiveService archive;
    @Autowired JdbcTemplate db;
    final JsonMapper json = new JsonMapper();
    MockMvc mvc;
    String owner;
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = "memory-" + UUID.randomUUID();
        db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",owner,"synthetic-hash");
    }
    @Test void fragmentCreatesOnceNormalizesDateAndScopesReads() throws Exception {
        String key = key();
        JsonNode first = node(mvc.perform(fragment("/api/fragments", key).file(photo()).param("occurredOn","2024-07-19").param("precision","MONTH"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fragment.occurredOn",is("2024-07-01"))).andExpect(jsonPath("$.photos",hasSize(1))).andReturn());
        String id = first.at("/fragment/id").asString();
        mvc.perform(fragment("/api/fragments", key).file(photo())).andExpect(status().isOk()).andExpect(jsonPath("$.fragment.id",is(id)))
            .andExpect(jsonPath("$.photos",hasSize(1)));
        mvc.perform(get("/api/fragments").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(1)))
            .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/api/fragments/"+id).with(user("foreign"))).andExpect(status().isNotFound());
        assertThat(db.queryForObject("SELECT owner FROM fragments WHERE id=?",String.class,id)).isEqualTo(owner);
    }
    @Test void fragmentEditAndTrashAreVersionSafeAndPhotosArePrivate() throws Exception {
        JsonNode first = node(mvc.perform(fragment("/api/fragments",key()).file(photo())).andExpect(status().isOk()).andReturn());
        String id=first.at("/fragment/id").asString(), pid=first.at("/photos/0/id").asString();
        mvc.perform(get("/api/fragments/photos/"+pid).with(user(owner))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/api/fragments/photos/"+pid).with(user("foreign"))).andExpect(status().isNotFound());
        mvc.perform(fragment("/api/fragments/"+id,key()).param("version","0").param("precision","UNKNOWN")).andExpect(status().isOk())
            .andExpect(jsonPath("$.fragment.version",is(1))).andExpect(jsonPath("$.fragment.occurredOn").isEmpty());
        mvc.perform(fragment("/api/fragments/"+id,key()).param("version","0")).andExpect(status().isConflict());
        mvc.perform(write("/api/fragments/"+id+"/trash",Map.of("version",0))).andExpect(status().isConflict());
        mvc.perform(write("/api/fragments/"+id+"/trash",Map.of("version",1))).andExpect(status().isNoContent());
        mvc.perform(get("/api/fragments/"+id).with(user(owner))).andExpect(status().isNotFound());
        mvc.perform(get("/api/fragments/photos/"+pid).with(user(owner))).andExpect(status().isNotFound());
        mvc.perform(get("/api/fragments").param("trash","true").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$",hasSize(1)));
        mvc.perform(write("/api/fragments/"+id+"/restore",Map.of("version",1))).andExpect(status().isConflict());
        mvc.perform(write("/api/fragments/"+id+"/restore",Map.of("version",2))).andExpect(status().isNoContent());
        mvc.perform(get("/api/fragments/"+id).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.fragment.version",is(3)));
        mvc.perform(get("/api/fragments/photos/"+pid).with(user(owner))).andExpect(status().isOk());
    }
    @Test void conversionIsIdempotentPreservesSourceAndDoesNotResurrectTrashedEntry() throws Exception {
        JsonNode first=node(mvc.perform(fragment("/api/fragments",key()).file(photo()).param("precision","YEAR").param("occurredOn","2005-07-23"))
            .andExpect(status().isOk()).andReturn());
        String id=first.at("/fragment/id").asString(), pid=first.at("/photos/0/id").asString(), stage=stage(owner);
        Map<String,Object> request=Map.of("version",0,"submissionKey",key(),"stageId",stage,"title","整理后的经历","feelings","当时的感受");
        JsonNode converted=node(mvc.perform(write("/api/fragments/"+id+"/convert",request)).andExpect(status().isOk())
            .andExpect(jsonPath("$.fragment.body",is("原来的碎片 🌱"))).andExpect(jsonPath("$.fragment.version",is(1))).andReturn());
        String entry=converted.at("/fragment/convertedEntryId").asString();
        mvc.perform(write("/api/fragments/"+id+"/convert",request)).andExpect(status().isOk()).andExpect(jsonPath("$.fragment.convertedEntryId",is(entry)));
        mvc.perform(write("/api/fragments/"+id+"/convert",Map.of("version",0,"submissionKey",key(),"stageId",stage)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fragment.convertedEntryId",is(entry)));
        assertThat(archive.entry(owner,entry,false).body()).isEqualTo("原来的碎片 🌱");
        assertThat(archive.entry(owner,entry,false).occurredOn()).hasToString("2005-01-01");
        assertThat(archive.entry(owner,entry,false).feelings()).isEqualTo("当时的感受");
        assertThat(archive.photos(owner,entry)).hasSize(1);
        assertThat(archive.photos(owner,entry).getFirst().id()).isNotEqualTo(pid);
        assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE entry_id=?",String.class,entry))
            .isEqualTo(db.queryForObject("SELECT asset_id FROM fragment_photos WHERE id=?",String.class,pid));
        assertThat(archive.photo(owner,archive.photos(owner,entry).getFirst().id()).bytes()).isEqualTo(photo().getBytes());
        mvc.perform(fragment("/api/fragments/"+id,key()).param("version","1")).andExpect(status().isConflict());
        mvc.perform(write("/api/fragments/"+id+"/photos/"+pid+"/remove",Map.of("version",1))).andExpect(status().isConflict());
        archive.changeTrash(owner,entry,0,true);
        mvc.perform(write("/api/fragments/"+id+"/convert",request)).andExpect(status().isOk())
            .andExpect(jsonPath("$.fragment.convertedEntryId",is(entry))).andExpect(jsonPath("$.fragment.convertedEntryUnavailable",is(true)));
        assertThat(archive.count(owner,"entries")).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=?",Integer.class,owner)).isEqualTo(1);
    }
    @Test void conversionRejectsForeignStagesStaleVersionAndMissingIntentWithoutSideEffects() throws Exception {
        String id=createFragment(), foreignStage=stage("foreign"), stage=stage(owner);
        mvc.perform(write("/api/fragments/"+id+"/convert",Map.of("version",0,"submissionKey",key(),"stageId",foreignStage))).andExpect(status().isNotFound());
        mvc.perform(write("/api/fragments/"+id+"/convert",Map.of("version",1,"submissionKey",key(),"stageId",stage))).andExpect(status().isConflict());
        for(Map<String,Object> request:List.<Map<String,Object>>of(Map.of("submissionKey",key(),"stageId",stage),Map.of("version",0,"stageId",stage),Map.of("version",0,"submissionKey",key()))) {
            mvc.perform(write("/api/fragments/"+id+"/convert",request)).andExpect(status().isBadRequest());
        }
        assertThat(archive.count(owner,"entries")).isZero();
        assertThat(db.queryForObject("SELECT version FROM fragments WHERE id=?",Long.class,id)).isZero();
    }
    @Test void topicPreservesOrderedReferencesAndHidesTrashedContent() throws Exception {
        String one=entry(owner),two=entry(owner),key=key();
        Map<String,Object> request=Map.of("title","关于勇气","description","一条线索","entryIds",List.of(two,one),"submissionKey",key);
        JsonNode created=node(mvc.perform(write("/api/topics",request)).andExpect(status().isOk())
            .andExpect(jsonPath("$.entries[*].entryId",contains(two,one))).andReturn());
        String topic=created.at("/topic/id").asString();
        mvc.perform(write("/api/topics",request)).andExpect(status().isOk()).andExpect(jsonPath("$.topic.id",is(topic)));
        mvc.perform(write("/api/topics/"+topic,Map.of("title","新的顺序","description","","entryIds",List.of(one,two),"version",0)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.entries[*].entryId",contains(one,two))).andExpect(jsonPath("$.topic.version",is(1)));
        mvc.perform(write("/api/topics/"+topic,Map.of("title","旧顺序","entryIds",List.of(two,one),"version",0))).andExpect(status().isConflict());
        archive.changeTrash(owner,one,0,true);
        mvc.perform(get("/api/topics/"+topic).with(user(owner))).andExpect(status().isOk())
            .andExpect(jsonPath("$.entries[0].entryId",is(one))).andExpect(jsonPath("$.entries[0].unavailable",is(true)))
            .andExpect(jsonPath("$.entries[0].entry").doesNotExist()).andExpect(jsonPath("$.entries[1].entry.body",is("私人的经历")));
        mvc.perform(write("/api/topics/"+topic,Map.of("title","保留引用","entryIds",List.of(two,one),"version",1)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.entries[*].entryId",contains(two,one)));
        mvc.perform(get("/api/topics/"+topic).with(user("foreign"))).andExpect(status().isNotFound());
        archive.changeTrash(owner,one,1,false);
        mvc.perform(get("/api/topics/"+topic).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.entries[1].unavailable",is(false)));
    }
    @Test void topicRejectsDuplicateForeignTrashedOrExcessReferencesAtomically() throws Exception {
        String own=entry(owner),foreign=entry("foreign"),trashed=entry(owner);archive.changeTrash(owner,trashed,0,true);
        for(List<String> ids:List.of(List.of(own,own),List.of(foreign),List.of(trashed),Collections.nCopies(201,own))) {
            mvc.perform(write("/api/topics",Map.of("title","错误的专题","entryIds",ids,"submissionKey",key())))
                .andExpect(status().is4xxClientError());
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM topics WHERE owner=?",Integer.class,owner)).isZero();
        String topic=node(mvc.perform(write("/api/topics",Map.of("title","保留","entryIds",List.of(own),"submissionKey",key())))
            .andExpect(status().isOk()).andReturn()).at("/topic/id").asString();
        mvc.perform(write("/api/topics/"+topic,Map.of("title","不应保存","entryIds",List.of(foreign),"version",0))).andExpect(status().isNotFound());
        mvc.perform(get("/api/topics/"+topic).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.topic.title",is("保留")))
            .andExpect(jsonPath("$.topic.version",is(0))).andExpect(jsonPath("$.entries[*].entryId",contains(own)));
    }
    @Test void invalidPhotosAndLimitsRollbackFragmentCreateOrEdit() throws Exception {
        mvc.perform(fragment("/api/fragments",key()).file(new MockMultipartFile("files","bad.png","image/png",new byte[]{1,2,3})))
            .andExpect(status().isBadRequest());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM fragments WHERE owner=?",Integer.class,owner)).isZero();
        var six=fragment("/api/fragments",key());for(int i=0;i<6;i++)six.file(photo());
        String id=node(mvc.perform(six).andExpect(status().isOk()).andReturn()).at("/fragment/id").asString();
        mvc.perform(fragment("/api/fragments/"+id,key()).file(photo()).param("version","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/fragments/"+id).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.fragment.version",is(0)))
            .andExpect(jsonPath("$.photos",hasSize(6)));
    }
    @Test void requiredIntentBoundsCsrfAndExpectedAccountApplyToAllWrites() throws Exception {
        mvc.perform(multipart("/api/fragments").with(user(owner)).with(csrf()).header("X-Archive-Account",owner).param("body","无标识"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.submissionKey").exists());
        String id=createFragment();
        mvc.perform(fragment("/api/fragments/"+id,key())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.version").exists());
        mvc.perform(fragment("/api/fragments",key()).param("body","x".repeat(10001))).andExpect(status().isBadRequest());
        mvc.perform(fragment("/api/fragments",key()).param("precision","DAY")).andExpect(status().isBadRequest());
        mvc.perform(write("/api/topics",Map.of("title","无标识","entryIds",List.of()))).andExpect(status().isBadRequest());
        mvc.perform(write("/api/topics",Map.of("title","x".repeat(121),"entryIds",List.of(),"submissionKey",key()))).andExpect(status().isBadRequest());
        for(String path:List.of("/api/fragments/"+id+"/trash","/api/fragments/"+id+"/restore","/api/fragments/"+id+"/convert","/api/topics")) {
            mvc.perform(post(path).with(user(owner)).header("X-Archive-Account",owner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
            mvc.perform(post(path).with(user(owner)).with(csrf()).header("X-Archive-Account","wrong").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code",is("SESSION_CHANGED")));
        }
        for(String path:List.of("/api/fragments","/api/topics"))mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }
    @Test void concurrentConvertRetriesAndTopicReordersHaveOneWinner() throws Exception {
        String id=createFragment(),stage=stage(owner);
        var start=new java.util.concurrent.CountDownLatch(1);
        Set<String> converted=new HashSet<>();
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(6)) {
            var futures=new ArrayList<java.util.concurrent.Future<String>>();
            for(int i=0;i<6;i++)futures.add(pool.submit(()->{start.await();return node(mvc.perform(write("/api/fragments/"+id+"/convert",Map.of("version",0,"submissionKey",key(),"stageId",stage)))
                .andExpect(status().isOk()).andReturn()).at("/fragment/convertedEntryId").asString();}));
            start.countDown();for(var result:futures)converted.add(result.get(30,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertThat(converted).hasSize(1);assertThat(archive.count(owner,"entries")).isEqualTo(1);
        String one=converted.iterator().next(),two=entry(owner);
        String topic=node(mvc.perform(write("/api/topics",Map.of("title","原顺序","entryIds",List.of(one,two),"submissionKey",key())))
            .andExpect(status().isOk()).andReturn()).at("/topic/id").asString();
        var reorderStart=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{reorderStart.await();return mvc.perform(write("/api/topics/"+topic,Map.of("title","甲","entryIds",List.of(two,one),"version",0))).andReturn().getResponse().getStatus();});
            var b=pool.submit(()->{reorderStart.await();return mvc.perform(write("/api/topics/"+topic,Map.of("title","乙","entryIds",List.of(one,two),"version",0))).andReturn().getResponse().getStatus();});
            reorderStart.countDown();assertThat(List.of(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(db.queryForObject("SELECT version FROM topics WHERE id=?",Long.class,topic)).isEqualTo(1);
    }
    @Test void removablePhotosAdvanceVersionAndRejectForeignOrStaleMutation() throws Exception {
        JsonNode first=node(mvc.perform(fragment("/api/fragments",key()).file(photo())).andExpect(status().isOk()).andReturn());
        String id=first.at("/fragment/id").asString(),photo=first.at("/photos/0/id").asString();
        mvc.perform(write("/api/fragments/"+id+"/photos/"+photo+"/remove",Map.of("version",1))).andExpect(status().isConflict());
        mvc.perform(post("/api/fragments/"+id+"/photos/"+photo+"/remove").with(user("foreign")).with(csrf()).header("X-Archive-Account","foreign")
            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}")).andExpect(status().isNotFound());
        mvc.perform(write("/api/fragments/"+id+"/photos/"+photo+"/remove",Map.of("version",0))).andExpect(status().isNoContent());
        mvc.perform(get("/api/fragments/"+id).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.fragment.version",is(1)))
            .andExpect(jsonPath("$.photos",hasSize(0)));
    }
    String key(){return UUID.randomUUID().toString();}
    String stage(String who){var f=new Forms.StageForm();f.setTitle("人生阶段");return archive.saveStage(who,null,f);}
    String entry(String who){var f=new Forms.EntryForm();f.setBody("私人的经历");f.setPrecision("UNKNOWN");return archive.saveEntry(who,null,f,List.of());}
    String createFragment()throws Exception{return node(mvc.perform(fragment("/api/fragments",key())).andExpect(status().isOk()).andReturn()).at("/fragment/id").asString();}
    JsonNode node(MvcResult r)throws Exception{return json.readTree(r.getResponse().getContentAsString());}
    MockHttpServletRequestBuilder write(String path,Object body)throws Exception{return post(path).with(user(owner)).with(csrf()).header("X-Archive-Account",owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));}
    MockMultipartHttpServletRequestBuilder fragment(String path,String key){var r=multipart(path).param("body","原来的碎片 🌱").param("submissionKey",key).param("owner","forged");r.with(user(owner)).with(csrf()).header("X-Archive-Account",owner);return r;}
    MockMultipartFile photo()throws IOException{var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),"png",bytes);return new MockMultipartFile("files","fixture.png","image/png",bytes.toByteArray());}
}
