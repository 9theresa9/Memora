package com.jianzhang.journal;

import com.jianzhang.journal.backup.DatabaseSnapshot;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

/** The offline trust boundary includes durable safety metadata, never active sessions. */
class SafetySnapshotTest {
    @TempDir Path directory;
    static final List<String> SAFETY_TABLES=List.of("security_events","server_drafts","draft_tombstones","export_generations");
    static final String DRAFT=MemoryBackupTest.id("draft"), EVENT=MemoryBackupTest.id("event"), EXPORT=MemoryBackupTest.id("export");
    static final String DRAFT_KEY=MemoryBackupTest.id("draft-key");
    static final String PAYLOAD="{\"form\":{\"title\":\"Recover me\",\"body\":\"Private unfinished text\",\"date\":\"\",\"precision\":\"UNKNOWN\"},\"attempt\":null}";
    JdbcTemplate database(Integer target) {
        String url="jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
        var config=Flyway.configure().dataSource(url,"journal","");if(target!=null)config.target(target.toString());config.load().migrate();
        return new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));
    }
    static void seed(JdbcTemplate db) {
        MemoryBackupTest.seed(db);
        var at=OffsetDateTime.parse("2026-10-01T01:02:03.123456Z");
        db.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,'LOGIN','SUCCESS',?)",EVENT,MemoryBackupTest.OWNER,at);
        db.update("INSERT INTO export_generations(id,owner,generated_at,byte_count) VALUES(?,?,?,?)",EXPORT,MemoryBackupTest.OWNER,at,1234L);
        db.update("INSERT INTO server_drafts(id,owner,kind,target_id,target_version,submission_key,revision,payload_json,created_at,updated_at,expires_at) VALUES(?,?,'entry',NULL,NULL,?,1,?,?,?,?)",DRAFT,MemoryBackupTest.OWNER,DRAFT_KEY,PAYLOAD,at,at,at.plusDays(7));
        db.update("INSERT INTO draft_tombstones(id,owner,expires_at) VALUES(?,?,?)",MemoryBackupTest.id("discarded-draft"),MemoryBackupTest.OWNER,at.plusDays(7));
        db.update("INSERT INTO draft_write_limits(owner,window_started_at,write_count) VALUES(?,?,1)",MemoryBackupTest.OWNER,at);
    }
    static void assertSafetySame(JdbcTemplate source,JdbcTemplate target) {
        MemoryBackupTest.assertMemorySame(source,target);
        for(String table:SAFETY_TABLES)assertThat(LogicalBackupTest.normalizedRows(target,table)).as(table).isEqualTo(LogicalBackupTest.normalizedRows(source,table));
    }
    static void assertEmpty(JdbcTemplate target) {
        MemoryBackupTest.assertEmpty(target);for(String table:SAFETY_TABLES)assertThat(target.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).as(table).isZero();
    }
    @Test void v3RoundTripsDurableSafetyDataButNeverRuntimeSessionOrRateSecrets()throws Exception {
        var source=database(6);seed(source);var path=directory.resolve("safety.zip");new DatabaseSnapshot(source).write(path);
        var file=MemoryBackupTest.Archive.read(path);
        assertThat(file.version).isEqualTo(3);assertThat(file.manifest.getProperty("schema")).isEqualTo("3");
        assertThat(file.tables.keySet()).containsAll(SAFETY_TABLES).doesNotContain("draft_write_limits","sessions","spring_session");
        String serialized=file.tables.entrySet().stream().map(e->e.getKey()+e.getValue().columns.keySet()+e.getValue().rows.toString()).reduce("",String::concat);assertThat(serialized).doesNotContain("JSESSIONID","csrf_token","session_id");
        var target=database(null);new DatabaseSnapshot(target).restore(path,true);assertEmpty(target);new DatabaseSnapshot(target).restore(path,false);assertSafetySame(source,target);
        assertThat(target.queryForObject("SELECT COUNT(*) FROM draft_write_limits",Integer.class)).isZero();
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(path,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
    }
    @Test void independentDraftRecordsMayReferenceTheSameFinalSubmissionKey()throws Exception {
        var source=database(null);seed(source);
        source.update("INSERT INTO server_drafts(id,owner,kind,target_id,target_version,submission_key,revision,payload_json,created_at,updated_at,expires_at) SELECT ?,owner,kind,target_id,target_version,submission_key,revision,payload_json,created_at,updated_at,expires_at FROM server_drafts WHERE id=?",MemoryBackupTest.id("second-draft"),DRAFT);
        var file=directory.resolve("shared-final-key.zip");new DatabaseSnapshot(source).write(file);
        var target=database(null);new DatabaseSnapshot(target).restore(file,false);assertSafetySame(source,target);
    }
    @Test void exactV1AndV2RemainReadableWithoutInventingNewSafetyRecords()throws Exception {
        for(int migration:List.of(2,3)) {
            var source=database(migration);if(migration==2)LogicalBackupTest.seed(source);else MemoryBackupTest.seed(source);
            var path=directory.resolve("legacy-"+migration+".zip");new DatabaseSnapshot(source).write(path);
            assertThat(MemoryBackupTest.Archive.read(path).version).isEqualTo(migration-1);
            var target=database(null);new DatabaseSnapshot(target).restore(path,false);
            if(migration==2)LogicalBackupTest.assertSame(source,target);else MemoryBackupTest.assertMemorySame(source,target);
            for(String table:SAFETY_TABLES)assertThat(target.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).isZero();
        }
    }
    @Test void v3RefusesOldTargetAndPartialNewSchemaBeforeReportingSuccess()throws Exception {
        var source=database(null);seed(source);var file=directory.resolve("latest.zip");new DatabaseSnapshot(source).write(file);
        var old=database(3);assertThatThrownBy(()->new DatabaseSnapshot(old).restore(file,true)).isInstanceOf(java.io.IOException.class).hasMessageContaining("Target schema");
        var partial=database(4);var missing=directory.resolve("partial.zip");assertThatThrownBy(()->new DatabaseSnapshot(partial).write(missing)).isInstanceOf(java.io.IOException.class).hasMessageContaining("schema");assertThat(missing).doesNotExist();
    }
    @Test void excludedOperationalRowsStillMakeRestoreTargetOccupied()throws Exception {
        var source=database(2);var path=directory.resolve("empty-legacy.zip");new DatabaseSnapshot(source).write(path);
        var target=database(null);target.execute("SET REFERENTIAL_INTEGRITY FALSE");
        target.update("INSERT INTO draft_write_limits(owner,window_started_at,write_count) VALUES('orphan',CURRENT_TIMESTAMP,1)");
        target.execute("SET REFERENTIAL_INTEGRITY TRUE");
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(path,true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertThat(target.queryForObject("SELECT write_count FROM draft_write_limits WHERE owner='orphan'",Integer.class)).isEqualTo(1);
    }
    @Test void partialSafetySchemaFailsClosedBeforePublication()throws Exception {
        var partial=database(4);var path=directory.resolve("partial-safety.zip");
        assertThatThrownBy(()->new DatabaseSnapshot(partial).write(path)).isInstanceOf(java.io.IOException.class).hasMessageContaining("schema");
        assertThat(path).doesNotExist();
    }
    @Test void lateSafetyInsertFailureRollsBackAllRestoredContentAndMetadata()throws Exception {
        var source=database(null);seed(source);var path=directory.resolve("rollback.zip");new DatabaseSnapshot(source).write(path);
        var target=database(null);target.execute("ALTER TABLE export_generations ADD CONSTRAINT reject_fixture_export CHECK(byte_count<100)");
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(path,false)).isInstanceOf(java.sql.SQLException.class);assertEmpty(target);
    }
    record Attack(String name,Consumer<MemoryBackupTest.Archive> mutate){@Override public String toString(){return name;}}
    static Stream<Attack> attacks(){return Stream.of(
        new Attack("unknown event owner",a->a.row("security_events").put("owner","unknown")),
        new Attack("unknown event type",a->a.row("security_events").put("event_type","Private secret body")),
        new Attack("unknown event result",a->a.row("security_events").put("result","TOKEN")),
        new Attack("out-of-range safety time",a->a.row("security_events").put("occurred_at","+10000-01-01T00:00:00Z")),
        new Attack("unknown tombstone owner",a->a.row("draft_tombstones").put("owner","unknown")),
        new Attack("draft overlaps discarded identity",a->a.row("draft_tombstones").put("id",DRAFT)),
        new Attack("unsafe event id",a->a.row("security_events").put("id","../escape")),
        new Attack("unknown export owner",a->a.row("export_generations").put("owner","unknown")),
        new Attack("negative export byte count",a->a.row("export_generations").put("byte_count",-1L)),
        new Attack("unknown draft owner",a->a.row("server_drafts").put("owner","unknown")),
        new Attack("unknown draft kind",a->a.row("server_drafts").put("kind","password")),
        new Attack("invalid draft revision",a->a.row("server_drafts").put("revision",0L)),
        new Attack("invalid draft key",a->a.row("server_drafts").put("submission_key","cookie-secret")),
        new Attack("draft unknown private field",a->a.row("server_drafts").put("payload_json","{\"form\":{\"password\":\"secret\"},\"attempt\":null}")),
        new Attack("malformed draft payload",a->a.row("server_drafts").put("payload_json","not-json")),
        new Attack("negative target version",a->{a.row("server_drafts").put("target_id",MemoryBackupTest.ENTRY);a.row("server_drafts").put("target_version",-1L);}),
        new Attack("foreign target owner",a->{a.row("server_drafts").put("target_id",MemoryBackupTest.OTHER_ENTRY);a.row("server_drafts").put("target_version",0L);}),
        new Attack("foreign draft topic reference",a->{var r=a.row("server_drafts");r.put("kind","topic");r.put("payload_json","{\"form\":{\"entryIds\":[\""+MemoryBackupTest.OTHER_ENTRY+"\"]},\"attempt\":null}");}),
        new Attack("more than fifty active drafts",a->{
            var original=a.row("server_drafts");var now=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).minusSeconds(60);
            original.put("created_at",now.toString());original.put("updated_at",now.toString());original.put("expires_at",now.plus(Duration.ofDays(7)).toString());
            for(int n=1;n<51;n++){var r=new LinkedHashMap<>(original);r.put("id",MemoryBackupTest.id("over-cap-"+n));r.put("submission_key",MemoryBackupTest.id("over-key-"+n));a.tables.get("server_drafts").rows.add(r);}
        }),
        new Attack("expiry before save",a->a.row("server_drafts").put("expires_at","2026-09-30T01:02:03Z"))
    );}
    @ParameterizedTest(name="{0}") @MethodSource("attacks") void checksumValidUnsafeSafetyDataFailsBeforeAllWrites(Attack attack)throws Exception {
        var source=database(null);seed(source);var path=directory.resolve("original.zip");new DatabaseSnapshot(source).write(path);
        var file=MemoryBackupTest.Archive.read(path);attack.mutate.accept(file);var invalid=directory.resolve("invalid.zip");file.write(invalid);
        var target=database(null);assertThatThrownBy(()->new DatabaseSnapshot(target).restore(invalid,false)).as(attack.name).isInstanceOf(java.io.IOException.class);assertEmpty(target);
    }
}
