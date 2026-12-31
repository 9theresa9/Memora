package com.jianzhang.journal;

import com.jianzhang.journal.backup.DatabaseSnapshot;

import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Real MySQL: v3 safety rows and content are one atomic offline restore. */
@EnabledIfEnvironmentVariable(named="MYSQL_RESTORE_URL",matches="jdbc:mysql:.*")
class MySqlSafetySnapshotTest {
    @TempDir Path directory;
    JdbcTemplate source,target;
    @BeforeEach void setup() {
        source=MySqlMemorySnapshotTest.database("MYSQL_TEST_URL","journal_test");
        target=MySqlMemorySnapshotTest.database("MYSQL_RESTORE_URL","journal_restore");
    }
    @AfterEach void cleanup(){if(source!=null)MySqlMemorySnapshotTest.clear(source);if(target!=null)MySqlMemorySnapshotTest.clear(target);}
    @Test void preservesDurableDraftsEventsAndHistoryWithNoSessionOrRateState()throws Exception {
        SafetySnapshotTest.seed(source);Path file=directory.resolve("mysql-safety-v3.zip");new DatabaseSnapshot(source).write(file);
        assertThat(MemoryBackupTest.Archive.read(file).version).isEqualTo(4);
        new DatabaseSnapshot(target).restore(file,true);SafetySnapshotTest.assertEmpty(target);
        new DatabaseSnapshot(target).restore(file,false);SafetySnapshotTest.assertSafetySame(source,target);
        assertThat(target.queryForObject("SELECT COUNT(*) FROM draft_write_limits",Integer.class)).isZero();
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
    }
    @Test void rejectsAuthenticatedStructureCorruptionAndRollsBackLateSafetyInsertFailure()throws Exception {
        SafetySnapshotTest.seed(source);Path file=directory.resolve("mysql-source.zip");new DatabaseSnapshot(source).write(file);
        var bad=MemoryBackupTest.Archive.read(file);bad.row("server_drafts").put("payload_json","{\"form\":{\"password\":\"not-allowed\"},\"attempt\":null}");Path invalid=directory.resolve("mysql-invalid.zip");bad.write(invalid);
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(invalid,false)).isInstanceOf(java.io.IOException.class);SafetySnapshotTest.assertEmpty(target);
        target.execute("ALTER TABLE export_generations ADD CONSTRAINT reject_safety_restore CHECK(byte_count<100)");
        try {assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(java.sql.SQLException.class);SafetySnapshotTest.assertEmpty(target);}
        finally {target.execute("ALTER TABLE export_generations DROP CHECK reject_safety_restore");}
    }
}
