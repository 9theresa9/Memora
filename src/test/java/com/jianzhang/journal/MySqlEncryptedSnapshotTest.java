package com.jianzhang.journal;

import com.jianzhang.journal.backup.EncryptedSnapshot;

import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="MYSQL_RESTORE_URL",matches="jdbc:mysql:.*")
class MySqlEncryptedSnapshotTest {
    @TempDir Path directory;
    JdbcTemplate source,target;
    @BeforeEach void setup(){source=MySqlMemorySnapshotTest.database("MYSQL_TEST_URL","journal_test");target=MySqlMemorySnapshotTest.database("MYSQL_RESTORE_URL","journal_restore");}
    @AfterEach void cleanup(){if(source!=null)MySqlMemorySnapshotTest.clear(source);if(target!=null)MySqlMemorySnapshotTest.clear(target);}
    @Test void encryptedV3AuthenticatesBeforeRestoringRealMysqlAndRejectsOccupiedTarget()throws Exception {
        SafetySnapshotTest.seed(source);Path path=directory.resolve("mysql-encrypted.jzb");char[] passphrase="synthetic mysql backup passphrase".toCharArray();
        try {
            new EncryptedSnapshot(source).write(path,passphrase);
            assertThatThrownBy(()->new EncryptedSnapshot(target).restore(path,"wrong synthetic passphrase".toCharArray(),false)).isInstanceOf(java.io.IOException.class);
            SafetySnapshotTest.assertEmpty(target);
            new EncryptedSnapshot(target).restore(path,passphrase,true);SafetySnapshotTest.assertEmpty(target);
            new EncryptedSnapshot(target).restore(path,passphrase,false);SafetySnapshotTest.assertSafetySame(source,target);
            assertThatThrownBy(()->new EncryptedSnapshot(target).restore(path,passphrase,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
            SafetySnapshotTest.assertSafetySame(source,target);
        } finally {java.util.Arrays.fill(passphrase,'\0');}
    }
}
