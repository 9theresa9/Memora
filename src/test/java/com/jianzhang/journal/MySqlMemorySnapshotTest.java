package com.jianzhang.journal;

import com.jianzhang.journal.backup.DatabaseSnapshot;

import java.nio.file.Path;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

/** Uses only the two explicitly named disposable restore/migration schemas. */
@EnabledIfEnvironmentVariable(named="MYSQL_RESTORE_URL",matches="jdbc:mysql:.*")
class MySqlMemorySnapshotTest {
    @TempDir Path directory;
    JdbcTemplate source,target;
    @BeforeEach void initialize() {
        source=database("MYSQL_MIGRATION_TEST_URL","journal_migration_test");
        target=database("MYSQL_RESTORE_URL","journal_restore");
    }
    static JdbcTemplate database(String variable,String schema) {
        String url=System.getenv(variable),user=System.getenv("MYSQL_TEST_USERNAME"),password=System.getenv("MYSQL_TEST_PASSWORD");
        var db=new JdbcTemplate(new DriverManagerDataSource(url,user,password));
        assertThat(db.queryForObject("SELECT DATABASE()",String.class)).isEqualTo(schema);
        assertThat(db.queryForObject("SELECT VERSION()",String.class)).startsWith("8.4.");
        Flyway.configure().dataSource(url,user,password).locations("classpath:db/mysql").load().migrate();clear(db);return db;
    }
    static void clear(JdbcTemplate db) {
        for(String table:List.of("draft_write_limits","draft_tombstones","server_drafts","security_events","export_generations","topic_entries","fragment_photos","fragments","topics","photos","photo_assets","reflections","entries","stages","users"))db.update("DELETE FROM "+table);
    }
    @AfterEach void cleanup() {if(source!=null)clear(source);if(target!=null)clear(target);}
    @Test void genuineMysqlLatestSnapshotPreservesMemoryColumnsPhotosLinksAndRollback()throws Exception {
        MemoryBackupTest.seed(source);byte[] photo=new byte[8*1024*1024];new java.util.Random(17).nextBytes(photo);
        source.update("UPDATE fragment_photos SET image_data=? WHERE id=?",photo,MemoryBackupTest.PHOTO);
        Path file=directory.resolve("mysql-memory-v2.zip");new DatabaseSnapshot(source).write(file);
        assertThat(MemoryBackupTest.Archive.read(file).version).isEqualTo(4);
        new DatabaseSnapshot(target).restore(file,true);MemoryBackupTest.assertEmpty(target);
        new DatabaseSnapshot(target).restore(file,false);MemoryBackupTest.assertMemorySame(source,target);
        assertThat(target.queryForObject("SELECT OCTET_LENGTH(image_data) FROM fragment_photos",Integer.class)).isEqualTo(8*1024*1024);
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");MemoryBackupTest.assertMemorySame(source,target);
        clear(target);target.execute("ALTER TABLE topic_entries ADD CONSTRAINT reject_memory_restore CHECK(position_index>0)");
        try {assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(java.sql.SQLException.class);MemoryBackupTest.assertEmpty(target);}
        finally {target.execute("ALTER TABLE topic_entries DROP CHECK reject_memory_restore");}
    }
    @Test void oldReadOnlyH2V2DatabaseStillProducesV1AndTransfersIntoNewMysql()throws Exception {
        String url="jdbc:h2:file:"+directory.resolve("old/journal");Flyway.configure().dataSource(url,"journal","").target("2").load().migrate();
        var legacy=new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));LogicalBackupTest.seed(legacy);
        var readOnly=new JdbcTemplate(new DriverManagerDataSource(url+";ACCESS_MODE_DATA=r;IFEXISTS=TRUE;DB_CLOSE_ON_EXIT=FALSE","journal",""));
        Path file=directory.resolve("read-only-v1.zip");new DatabaseSnapshot(readOnly).write(file);assertThat(MemoryBackupTest.Archive.read(file).version).isEqualTo(1);
        new DatabaseSnapshot(target).restore(file,false);LogicalBackupTest.assertSame(legacy,target);
        for(String table:MemoryBackupTest.MEMORY_TABLES)assertThat(target.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).isZero();
    }
}
