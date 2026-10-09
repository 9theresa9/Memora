package com.jianzhang.journal;

import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_RESTORE_URL", matches="jdbc:mysql:.*")
class MySqlSnapshotTest {
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry p) { MySqlIntegrationTest.mysql(p); }
    @Autowired JdbcTemplate db;
    @TempDir Path directory;
    JdbcTemplate emptySyntheticTarget(String variable,String expectedSchema) throws Exception {
        String url=System.getenv(variable), username=System.getenv("MYSQL_TEST_USERNAME"), password=System.getenv("MYSQL_TEST_PASSWORD");
        var target=new JdbcTemplate(new DriverManagerDataSource(url,username,password));
        // Tests may clear only the two explicitly named disposable schemas, never an arbitrary database.
        assertThat(target.queryForObject("SELECT DATABASE()",String.class)).isEqualTo(expectedSchema);
        Flyway.configure().dataSource(url,username,password).locations("classpath:db/mysql").load().migrate();
        for(String table:java.util.List.of("draft_write_limits","draft_tombstones","server_drafts","security_events","export_generations","topic_entries","fragment_photos","fragments","topics","photos","photo_assets","reflections","entries","stages","users"))target.update("DELETE FROM "+table);
        return target;
    }
    @Test void mysqlBackupRestoresEveryColumnAndPhotoAndNeverOverwritesOccupiedTarget()throws Exception {
        var target=emptySyntheticTarget("MYSQL_RESTORE_URL","journal_restore");
        // This snapshot owns an isolated source schema, not the shared integration database
        // whose test contexts intentionally use separate temporary photo directories.
        var source=emptySyntheticTarget("MYSQL_MIGRATION_TEST_URL","journal_migration_test");
        LogicalBackupTest.seed(source);
        Path file=directory.resolve("mysql-full.zip");
        LogicalBackupTest.command(source,"backup",file,false);
        LogicalBackupTest.command(target,"restore",file,false);
        assertThat(target.queryForObject("SELECT COUNT(*) FROM entries",Integer.class)).isZero();
        LogicalBackupTest.command(target,"restore",file,true);
        LogicalBackupTest.assertSame(source,target);
        assertThatThrownBy(()->LogicalBackupTest.command(target,"restore",file,true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        LogicalBackupTest.assertSame(source,target);
    }
    @Test void explicitLegacyH2SnapshotTransfersIntoEmptyMysqlAndKeepsOriginal()throws Exception {
        var target=emptySyntheticTarget("MYSQL_MIGRATION_TEST_URL","journal_migration_test");
        String url="jdbc:h2:file:"+directory.resolve("legacy/journal");
        Flyway.configure().dataSource(url,"journal","").load().migrate();
        var legacy=new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));LogicalBackupTest.seed(legacy);
        Path file=directory.resolve("legacy-portable.zip");LogicalBackupTest.command(legacy,"portable-backup",file,false);
        LogicalBackupTest.command(target,"restore",file,false);LogicalBackupTest.command(target,"restore",file,true);
        LogicalBackupTest.assertSame(legacy,target);
        assertThat(legacy.queryForObject("SELECT COUNT(*) FROM photos",Integer.class)).isEqualTo(1);
        assertThat(target.queryForObject("SELECT OCTET_LENGTH(image_data) FROM photos WHERE id='p'",Integer.class)).isEqualTo(8*1024*1024);
    }
}
