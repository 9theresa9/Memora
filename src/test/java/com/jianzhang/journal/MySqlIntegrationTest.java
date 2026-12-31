package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.backup.ExportService;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL", matches="jdbc:mysql:.*")
public class MySqlIntegrationTest {
    @DynamicPropertySource public static void mysql(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        p.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        p.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
        p.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        p.add("spring.flyway.locations", () -> "classpath:db/mysql");
        p.add("spring.datasource.hikari.data-source-properties.connectionTimeZone", () -> "UTC");
        p.add("spring.datasource.hikari.data-source-properties.forceConnectionTimeZoneToSession", () -> "true");
    }
    @Autowired ArchiveService service;
    @Autowired ExportService exports;
    @Autowired JdbcTemplate db;
    String owner() { return "mysql-" + UUID.randomUUID(); }
    Forms.EntryForm entry(String title, String precision, LocalDate date) {
        var f=new Forms.EntryForm(); f.setTitle(title); f.setBody("真正的经历 🌊"); f.setFeelings("当时的感受 🧡");
        f.setPrecision(precision); f.setOccurredOn(date); return f;
    }
    @Test void readingIndexesPreserveExactDatesAndTheChapterOwnerPrefix() {
        var indexes=db.queryForList("""
            SELECT index_name FROM information_schema.statistics
            WHERE table_schema=DATABASE() AND table_name='entries' AND seq_in_index=1
            """,String.class);
        assertThat(indexes).contains("entry_timeline","entry_anniversary","entry_chapter_timeline").doesNotContain("entry_stage");
        assertThat(db.queryForList("""
            SELECT column_name FROM information_schema.statistics
            WHERE table_schema=DATABASE() AND table_name='entries' AND index_name='entry_chapter_timeline'
            ORDER BY seq_in_index
            """,String.class)).containsExactly("owner","stage_id","deleted_at","occurred_on","created_at","id");
        assertThat(db.queryForObject("""
            SELECT COUNT(*) FROM information_schema.statistics
            WHERE table_schema=DATABASE() AND table_name='entries' AND index_name='entry_anniversary'
              AND expression IS NOT NULL
            """,Integer.class)).isEqualTo(2);
    }
    @Test void isGenuineMysql84WithLargeBlobAndUtcSession() {
        assertThat(db.queryForObject("SELECT VERSION()",String.class)).startsWith("8.4.");
        assertThat(db.queryForObject("SELECT @@session.time_zone",String.class)).isIn("+00:00","UTC");
        assertThat(db.queryForObject("SELECT DATA_TYPE FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='photos' AND column_name='image_data'",String.class)).isEqualTo("mediumblob");
        assertThat(db.queryForObject("SELECT @@max_allowed_packet",Long.class)).isGreaterThanOrEqualTo(64L*1024*1024);
    }
    @Test void persistsUnicodeStagesEntriesDatePrecisionFilteringReflectionsAndExports() throws Exception {
        String who=owner(); var stage=new Forms.StageForm(); stage.setTitle("少年与远方 🌱"); stage.setSummary("记忆".repeat(5000)); stage.setStartYear(2000);
        String sid=service.saveStage(who,null,stage);
        var noDate=new Forms.StageForm(); noDate.setTitle("未定的阶段"); service.saveStage(who,null,noDate);
        assertThat(service.stages(who).getFirst().id()).isEqualTo(sid);
        for(String precision:List.of("DAY","MONTH","YEAR","UNKNOWN")) {
            var form=entry("Precision "+precision,precision,LocalDate.of(2024,7,19)); form.setStageId(sid);form.setTags("literal%_!");
            service.saveEntry(who,null,form,List.of());
        }
        var rows=service.entries(who,null,null,null,null,false,false,0);
        assertThat(rows).hasSize(4); assertThat(rows.getLast().precision()).isEqualTo("UNKNOWN");
        assertThat(rows.stream().filter(e->e.precision().equals("MONTH")).findFirst().orElseThrow().occurredOn()).isEqualTo(LocalDate.of(2024,7,1));
        assertThat(rows.stream().filter(e->e.precision().equals("YEAR")).findFirst().orElseThrow().occurredOn()).isEqualTo(LocalDate.of(2024,1,1));
        assertThat(service.entries(who,"literal%_!",2024,"DAILY",sid,false,false,0)).hasSize(3);
        assertThat(service.entries(who.toUpperCase(Locale.ROOT),null,null,null,null,false,false,0)).isEmpty();
        assertThatThrownBy(()->service.entry("someone-else",rows.getFirst().id(),false)).isInstanceOf(ArchiveProblem.class);
        String eid=rows.getFirst().id();
        var edit=entry("后来补充","DAY",LocalDate.of(2025,8,20));edit.setBody("长篇经历".repeat(20000));edit.setVersion(0);service.saveEntry(who,eid,edit,List.of());
        assertThat(service.entry(who,eid,false).version()).isEqualTo(1);
        String key=UUID.randomUUID().toString(); service.reflect(who,null,eid,"多年后的感悟 🪷",key);service.reflect(who,null,eid,"多年后的感悟 🪷",key);
        service.reflect(who,sid,null,"关于这个阶段的理解",UUID.randomUUID().toString());
        db.update("UPDATE reflections SET created_at=? WHERE owner=?",LocalDateTime.of(2020,12,31,23,59,59,123456000),who);
        assertThat(service.reflections(who,null,eid)).singleElement().satisfies(r->assertThat(r.createdAt()).isEqualTo("2020-12-31"));
        assertThat(service.latestReflection(who)).isPresent();
        ByteArrayOutputStream zip=new ByteArrayOutputStream(); exports.write(who,zip);assertThat(zip.size()).isPositive();
        service.changeTrash(who,eid,1,true);assertThat(service.entries(who,null,null,null,null,false,true,0)).hasSize(1);
        service.changeTrash(who,eid,2,false);assertThat(service.entry(who,eid,false).version()).isEqualTo(3);
    }
    @Test void preservesFullSupportedDateRangeAndMicrosecondsBeyond2038() {
        String who=owner();
        for(LocalDate date:List.of(LocalDate.of(1,1,1),LocalDate.of(9999,12,31))) {
            String id=service.saveEntry(who,null,entry("历史日期","DAY",date),List.of());
            assertThat(service.entry(who,id,false).occurredOn()).isEqualTo(date);
        }
        String id=service.entries(who,null,null,null,null,false,false,0).getFirst().id();
        service.reflect(who,null,id,"未来的感悟",UUID.randomUUID().toString());
        db.update("UPDATE reflections SET created_at=? WHERE owner=?",LocalDateTime.of(2050,1,2,23,59,59,987654000),who);
        assertThat(service.reflections(who,null,id).getFirst().createdAt()).isEqualTo("2050-01-02");
        assertThat(db.queryForObject("SELECT created_at FROM reflections WHERE owner=?",LocalDateTime.class,who).getNano()).isEqualTo(987654000);
    }
    @Test void roundTripsARealSanitizedPhotoLargerThan64KiBAndEnforcesOwner() throws Exception {
        var image=new BufferedImage(700,700,BufferedImage.TYPE_INT_ARGB);var random=new Random(42);
        for(int y=0;y<700;y++)for(int x=0;x<700;x++)image.setRGB(x,y,random.nextInt());
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();ImageIO.write(image,"png",bytes);
        var upload=new MockMultipartFile("photos","synthetic.png","image/png",bytes.toByteArray());
        String who=owner(), id=service.saveEntry(who,null,entry("照片","UNKNOWN",null),MultipartPhotoUpload.from(List.of(upload)));
        String pid=service.photos(who,id).getFirst().id();var photo=service.photo(who,pid);
        assertThat(photo.bytes().length).isGreaterThan(65535);assertThat(ImageIO.read(new java.io.ByteArrayInputStream(photo.bytes())).getWidth()).isEqualTo(700);
        assertThatThrownBy(()->service.photo("other-owner",pid)).isInstanceOf(ArchiveProblem.class);
        assertThat(db.queryForObject("SELECT image_data FROM photos WHERE id=?",byte[].class,pid)).isNull();
        assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,pid)).isNotBlank();
    }
    @Test void contentExportStreamsMysqlRowsAndIncludesEveryPhoto() throws Exception {
        String who=owner(),id=service.saveEntry(who,null,entry("流式导出","UNKNOWN",null),List.of());
        byte[] photo=new byte[512*1024];new Random(17).nextBytes(photo);
        for(int i=0;i<6;i++)db.update("INSERT INTO photos(id,entry_id,content_type,image_data) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id,"image/png",photo);
        var rowCount=new java.util.concurrent.atomic.AtomicInteger();
        var streamingDb=new JdbcTemplate(db.getDataSource()) {
            @Override public void query(org.springframework.jdbc.core.PreparedStatementCreator creator,org.springframework.jdbc.core.RowCallbackHandler callback) {
                super.query(creator,(org.springframework.jdbc.core.RowCallbackHandler)row->{
                    assertThat(row.unwrap(com.mysql.cj.jdbc.result.ResultSetInternalMethods.class).getRows().isDynamic())
                        .as("Connector/J must stream actual rows instead of buffering the complete archive").isTrue();
                    rowCount.incrementAndGet();callback.processRow(row);
                });
            }
        };
        var transaction=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.getDataSource()));
        transaction.setReadOnly(true);transaction.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var output=new ByteArrayOutputStream();
        transaction.executeWithoutResult(status->{try{new ExportService(streamingDb).write(who,output);}catch(java.io.IOException error){throw new java.io.UncheckedIOException(error);}});
        assertThat(rowCount.get()).isEqualTo(7);
        int photos=0;try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(output.toByteArray()))) {
            java.util.zip.ZipEntry item;while((item=zip.getNextEntry())!=null)if(item.getName().startsWith("photos/")&&item.getName().endsWith(".png")){assertThat(zip.readAllBytes()).containsExactly(photo);photos++;}
        }
        assertThat(photos).isEqualTo(6);
    }
    @Test void simultaneousRetriesAreIdempotentAndConcurrentEditsCannotOverwrite() throws Exception {
        String who=owner();var f=entry("并发保存","UNKNOWN",null);CountDownLatch start=new CountDownLatch(1);
        Set<String> ids=new HashSet<>();try(var pool=Executors.newFixedThreadPool(6)){
            var futures=new ArrayList<Future<String>>();for(int i=0;i<6;i++)futures.add(pool.submit(()->{start.await();return service.saveEntry(who,null,f,List.of());}));start.countDown();for(var result:futures)ids.add(result.get(30,TimeUnit.SECONDS));
        }
        assertThat(ids).hasSize(1);String id=ids.iterator().next();assertThat(service.count(who,"entries")).isEqualTo(1);
        var edit=entry("并发修改","UNKNOWN",null);CountDownLatch editStart=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var results=new ArrayList<Future<Boolean>>();for(int i=0;i<2;i++)results.add(pool.submit(()->{editStart.await();try{service.saveEntry(who,id,edit,List.of());return true;}catch(ArchiveProblem expected){assertThat(expected.getMessage()).isNotBlank();return false;}}));
            editStart.countDown();assertThat(List.of(results.get(0).get(30,TimeUnit.SECONDS),results.get(1).get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
        }
        assertThat(service.entry(who,id,false).version()).isEqualTo(1);
    }
}
