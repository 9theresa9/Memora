package com.jianzhang.journal;

import com.jianzhang.journal.backup.BackupService;
import com.jianzhang.journal.backup.ExportService;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class BackupManagementTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ExportService exports;
    MockMvc mvc;String owner,other;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();owner="backup-"+UUID.randomUUID();other="backup-"+UUID.randomUUID();db.update("INSERT INTO users(username,password_hash) VALUES(?,?),(?,?)",owner,"owner-secret-hash",other,"other-secret-hash");}
    @AfterEach void cleanup() {
        for(String table:List.of("draft_tombstones","draft_write_limits","server_drafts","security_events","export_generations","stages"))db.update("DELETE FROM "+table+" WHERE owner IN (?,?)",owner,other);
        db.update("DELETE FROM users WHERE username IN (?,?)",owner,other);
    }
    private Object time(Instant instant){return db.execute((org.springframework.jdbc.core.ConnectionCallback<Object>)connection->"MySQL".equals(connection.getMetaData().getDatabaseProductName())?LocalDateTime.ofInstant(instant,ZoneOffset.UTC):instant.atOffset(ZoneOffset.UTC));}
    @Test void reportsExplicitlyUnconfiguredAndUnverifiedSystemProtection()throws Exception {
        mvc.perform(get("/api/backups/status")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/backups/status").with(user(owner))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.systemBackup.status",is("UNCONFIGURED"))).andExpect(jsonPath("$.systemBackup.verification",is("UNVERIFIED")))
            .andExpect(jsonPath("$.systemBackup.scheduled",is(false))).andExpect(jsonPath("$.systemBackup.offsite",is(false)))
            .andExpect(jsonPath("$.contentExport.includesCredentials",is(false))).andExpect(jsonPath("$.contentExport.restorable",is(false)));
    }
    @Test void completedExportIsOwnerOnlyAndRecordsGenerationWithoutDeliveryClaims()throws Exception {
        db.update("INSERT INTO stages(id,owner,title,summary,submission_key) VALUES(?,?,'Mine','Only my content',?),(?,?,'Other','Other private content',?)",UUID.randomUUID().toString(),owner,UUID.randomUUID().toString(),UUID.randomUUID().toString(),other,UUID.randomUUID().toString());
        MvcResult initial=mvc.perform(post("/api/export").with(user(owner)).with(csrf()).header("X-Archive-Account",owner)).andExpect(request().asyncStarted()).andReturn();
        MvcResult result=mvc.perform(asyncDispatch(initial)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        StringBuilder text=new StringBuilder();try(var zip=new ZipInputStream(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))){ZipEntry entry;while((entry=zip.getNextEntry())!=null){text.append(entry.getName()).append(new String(zip.readAllBytes(),StandardCharsets.UTF_8));}}
        assertThat(text.toString()).contains("Only my content").doesNotContain("Other private content","owner-secret-hash","other-secret-hash","password_hash","snapshot.bin");
        mvc.perform(get("/api/backups/history").with(user(owner)).param("owner",other)).andExpect(status().isOk()).andExpect(jsonPath("$.items",hasSize(1)))
            .andExpect(jsonPath("$.items[0].kind",is("OWNER_CONTENT_EXPORT"))).andExpect(jsonPath("$.items[0].result",is("GENERATED"))).andExpect(jsonPath("$.items[0].generatedAt",not(emptyString())))
            .andExpect(jsonPath("$.items[0].bytes",is(result.getResponse().getContentAsByteArray().length))).andExpect(jsonPath("$.items[0].owner").doesNotExist()).andExpect(jsonPath("$.items[0].downloadUrl").doesNotExist());
        mvc.perform(get("/api/backups/history").with(user(other)).param("owner",owner)).andExpect(jsonPath("$.items",hasSize(0)));
        mvc.perform(get("/api/backups/history")).andExpect(status().isUnauthorized());
    }
    @Test void streamWriteAndCloseFailuresNeverProduceSuccessfulGenerationHistory() {
        OutputStream brokenWrite=new OutputStream(){public void write(int b)throws IOException{throw new IOException("synthetic connection failure");}};
        assertThatThrownBy(()->exports.write(owner,brokenWrite)).isInstanceOf(IOException.class);
        OutputStream brokenClose=new ByteArrayOutputStream(){@Override public void close()throws IOException{throw new IOException("synthetic close failure");}};
        assertThatThrownBy(()->exports.write(owner,brokenClose)).isInstanceOf(IOException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM export_generations WHERE owner=?",Integer.class,owner)).isZero();
    }
    @Test void historyIsBoundedOwnerScopedAndHasNoArbitraryMetadata()throws Exception {
        for(int n=0;n<24;n++)db.update("INSERT INTO export_generations(id,owner,byte_count) VALUES(?,?,?)",UUID.randomUUID().toString(),owner,n+10);
        db.update("INSERT INTO export_generations(id,owner,byte_count) VALUES(?,?,?)",UUID.randomUUID().toString(),other,987654);
        String body=mvc.perform(get("/api/backups/history").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.items",hasSize(20))).andExpect(jsonPath("$.hasNext",is(true))).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(owner,other,"987654","password","path","SUCCESS","RESTORED");
        mvc.perform(get("/api/backups/history").with(user(owner)).param("page","1")).andExpect(jsonPath("$.items",hasSize(4))).andExpect(jsonPath("$.hasNext",is(false)));
        mvc.perform(get("/api/backups/history").with(user(owner)).param("page","-1")).andExpect(status().isBadRequest());
    }
    @Test void exportIncludesOnlyActiveOwnerDraftFormsWithoutAttemptKeys()throws Exception {
        String active=UUID.randomUUID().toString(),expired=UUID.randomUUID().toString(),foreign=UUID.randomUUID().toString();
        String key=UUID.randomUUID().toString();Instant now=Instant.now();
        for(String id:List.of(active,expired,foreign)){
            String text=id.equals(active)?"Active owner draft":id.equals(expired)?"Expired owner draft":"Other owner draft";
            String payload=new JsonMapper().writeValueAsString(Map.of("form",Map.of("title",text,"description","Draft text","entryIds",List.of()),"attempt",Map.of("submissionKey",key,"form",Map.of("title","Old uncertain-attempt text"),"uncertain",true,"hadFiles",false)));
            db.update("INSERT INTO server_drafts(id,owner,kind,submission_key,revision,payload_json,created_at,updated_at,expires_at) VALUES(?,?,'topic',?,1,?,?,?,?)",id,id.equals(foreign)?other:owner,key,payload,time(now.minusSeconds(7200)),time(now.minusSeconds(7200)),time(now.plusSeconds(id.equals(expired)?-60:3600)));
        }
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();exports.write(owner,bytes);Map<String,String> files=new HashMap<>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))){ZipEntry entry;while((entry=zip.getNextEntry())!=null)files.put(entry.getName(),new String(zip.readAllBytes(),StandardCharsets.UTF_8));}
        assertThat(files).containsKey("drafts/"+active+".json").doesNotContainKeys("drafts/"+expired+".json","drafts/"+foreign+".json");
        assertThat(files.get("drafts/"+active+".json")).contains("Active owner draft").doesNotContain(key,"submission_key","submissionKey","attempt","Old uncertain-attempt text",owner,other);
        assertThat(new JsonMapper().readTree(files.get("manifest.json")).path("version").asInt()).isEqualTo(4);
    }
    @Test void malformedDraftPayloadCannotLeakUnexpectedSecretsIntoAnExport() {
        Instant now=Instant.now();db.update("INSERT INTO server_drafts(id,owner,kind,submission_key,revision,payload_json,created_at,updated_at,expires_at) VALUES(?,?,'topic',?,1,?,?,?,?)",UUID.randomUUID().toString(),owner,UUID.randomUUID().toString(),"{\"form\":{\"password\":\"private-secret\"}}",time(now),time(now),time(now.plusSeconds(3600)));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();assertThatThrownBy(()->exports.write(owner,bytes)).isInstanceOf(IOException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM export_generations WHERE owner=?",Integer.class,owner)).isZero();
    }
    @Test void historyRetentionIsNinetyDaysAndAtMostOneThousandPerOwner()throws Exception {
        List<Object[]> rows=new ArrayList<>();for(int n=0;n<1005;n++)rows.add(new Object[]{UUID.randomUUID().toString(),owner,10});
        db.batchUpdate("INSERT INTO export_generations(id,owner,byte_count) VALUES(?,?,?)",rows);
        db.update("INSERT INTO export_generations(id,owner,byte_count,generated_at) VALUES(?,?,1,?)",UUID.randomUUID().toString(),owner,time(Instant.now().minus(Duration.ofDays(91))));
        exports.write(owner,new ByteArrayOutputStream());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM export_generations WHERE owner=?",Integer.class,owner)).isEqualTo(1000);
        mvc.perform(get("/api/backups/history").with(user(owner)).param("page","49")).andExpect(jsonPath("$.items",hasSize(20))).andExpect(jsonPath("$.hasNext",is(false)));
        mvc.perform(get("/api/backups/history").with(user(owner)).param("page","50")).andExpect(status().isBadRequest());
    }
    @Test void ninetyDayRetentionUsesInstantsAcrossDatabaseAndJvmTimezones()throws Exception {
        Instant cutoff=Instant.now().minus(Duration.ofDays(90));String expired=UUID.randomUUID().toString(),retained=UUID.randomUUID().toString();
        db.update("INSERT INTO export_generations(id,owner,byte_count,generated_at) VALUES(?,?,1,?),(?,?,1,?)",expired,owner,time(cutoff.minusSeconds(3600)),retained,owner,time(cutoff.plusSeconds(3600)));
        mvc.perform(get("/api/backups/history").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.items",hasSize(1))).andExpect(jsonPath("$.items[0].id",is(retained)));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM export_generations WHERE owner=?",Integer.class,owner)).isEqualTo(1);
    }
    @Test void onlyExplicitLegacyStandaloneExportAllowsAnAbsentDraftSchema()throws Exception {
        String url="jdbc:h2:mem:legacy-export-"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
        org.flywaydb.core.Flyway.configure().dataSource(url,"sa","").target("3").load().migrate();
        var legacy=new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(url,"sa",""));
        ByteArrayOutputStream standalone=new ByteArrayOutputStream();new ExportService(legacy).write("legacy-owner",standalone);assertThat(standalone.size()).isPositive();
        ByteArrayOutputStream managed=new ByteArrayOutputStream();
        assertThatThrownBy(()->new ExportService(legacy,new BackupService(legacy),null,null).write("legacy-owner",managed)).isInstanceOf(IOException.class).hasMessageContaining("schema");
        assertThat(managed.size()).isZero();
    }
    @Test void concurrentExportsReleaseReadTransactionsBeforeWritingHistory()throws Exception {
        var ready=new java.util.concurrent.CountDownLatch(5);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(5);
        List<java.util.concurrent.Future<?>> jobs=new ArrayList<>();
        try {
            for(int n=0;n<5;n++)jobs.add(executor.submit(()->{
                try {
                    exports.write(owner,new ByteArrayOutputStream(){
                        boolean started;
                        @Override public synchronized void write(byte[] value,int offset,int length){
                            if(!started){started=true;ready.countDown();try{if(!ready.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Exports did not start concurrently");}catch(InterruptedException error){Thread.currentThread().interrupt();throw new IllegalStateException(error);}}
                            super.write(value,offset,length);
                        }
                    });
                }catch(IOException error){throw new UncheckedIOException(error);}
            }));
            for(var job:jobs)job.get(8,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM export_generations WHERE owner=?",Integer.class,owner)).isEqualTo(5);
        } finally {for(var job:jobs)job.cancel(true);executor.shutdownNow();executor.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS);}
    }
    @Test void credentialsAndSystemSnapshotsHaveNoDownloadApiAndExportsKeepAccountFence()throws Exception {
        mvc.perform(post("/api/export").with(user(owner)).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(post("/api/export").with(user(owner)).with(csrf()).header("X-Archive-Account",other)).andExpect(status().isUnauthorized());
        for(String path:List.of("/api/backups/system","/api/backups/download","/api/backup","/api/backups/restore"))mvc.perform(get(path).with(user(owner))).andExpect(status().isNotFound());
    }
}
