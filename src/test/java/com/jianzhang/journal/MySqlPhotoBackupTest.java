package com.jianzhang.journal;

import com.jianzhang.journal.backup.DatabaseSnapshot;
import com.jianzhang.journal.backup.EncryptedSnapshot;
import com.jianzhang.journal.media.adapter.storage.DiskPhotoStorage;
import com.jianzhang.journal.media.port.PhotoStorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Genuine MySQL v4 restore with independent private photo roots, never production schemas. */
@EnabledIfEnvironmentVariable(named="MYSQL_RESTORE_URL",matches="jdbc:mysql:.*")
class MySqlPhotoBackupTest {
    @TempDir Path directory;
    JdbcTemplate source,target;
    DiskPhotoStorage sourceFiles,targetFiles;

    @BeforeEach void setup() {
        source=MySqlMemorySnapshotTest.database("MYSQL_MIGRATION_TEST_URL","journal_migration_test");
        target=MySqlMemorySnapshotTest.database("MYSQL_RESTORE_URL","journal_restore");
        sourceFiles=storage("source-photos");targetFiles=storage("target-photos");
    }
    @AfterEach void cleanup() {
        if(source!=null)MySqlMemorySnapshotTest.clear(source);
        if(target!=null)MySqlMemorySnapshotTest.clear(target);
    }
    private DiskPhotoStorage storage(String name) {
        return new DiskPhotoStorage(directory.resolve(name),64L*1024*1024,0);
    }

    @Test void portableV4RoundTripsDiskLegacySharedAndRemovedPhotos()throws Exception {
        var asset=PhotoBackupTest.seedDisk(source,sourceFiles);
        // A migrated legacy association keeps its byte-identical BLOB as a rollback path.
        source.update("UPDATE photos SET image_data=? WHERE id=?",PhotoBackupTest.ORIGINAL,PhotoBackupTest.PHOTO);
        Path backup=directory.resolve("mysql-photo-v4.zip");
        new DatabaseSnapshot(source,sourceFiles).write(backup);
        var archive=MemoryBackupTest.Archive.read(backup);
        assertThat(archive.version).isEqualTo(4);
        assertThat(archive.row("photo_assets").get("original_data")).isEqualTo(PhotoBackupTest.ORIGINAL);
        assertThat(archive.row("photo_assets").get("thumbnail_data")).isEqualTo(PhotoBackupTest.THUMBNAIL);
        var restore=new DatabaseSnapshot(target,targetFiles);
        restore.restore(backup,true);assertEmptyTarget();
        restore.restore(backup,false);assertRestored(asset);
        assertThatThrownBy(()->restore.restore(backup,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertRestored(asset);
    }

    @Test void encryptedV4AuthenticatesThenRoundTripsDiskLegacyAndRemovedPhotos()throws Exception {
        var asset=PhotoBackupTest.seedDisk(source,sourceFiles);
        Path backup=directory.resolve("mysql-photo-v4.jzb");
        char[] passphrase="synthetic mysql photo backup passphrase".toCharArray();
        char[] wrong="wrong synthetic photo passphrase".toCharArray();
        try {
            new EncryptedSnapshot(source,sourceFiles).write(backup,passphrase);
            var restore=new EncryptedSnapshot(target,targetFiles);
            assertThatThrownBy(()->restore.restore(backup,wrong,false)).isInstanceOf(java.io.IOException.class).hasMessageContaining("authentication");
            assertEmptyTarget();
            restore.verify(backup,passphrase);assertEmptyTarget();
            restore.restore(backup,passphrase,true);assertEmptyTarget();
            restore.restore(backup,passphrase,false);assertRestored(asset);
            assertThatThrownBy(()->restore.restore(backup,passphrase,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
            assertRestored(asset);
        } finally {Arrays.fill(passphrase,'\0');Arrays.fill(wrong,'\0');}
    }

    private void assertEmptyTarget() {
        SafetySnapshotTest.assertEmpty(target);
        assertThat(target.queryForObject("SELECT COUNT(*) FROM photo_assets",Integer.class)).isZero();
        assertThat(targetFiles.isEmpty()).isTrue();
    }
    private void assertRestored(PhotoStorage.Asset asset)throws Exception {
        MemoryBackupTest.assertMemorySame(source,target);
        assertThat(LogicalBackupTest.normalizedRows(target,"photo_assets"))
            .isEqualTo(LogicalBackupTest.normalizedRows(source,"photo_assets"));
        assertThat(target.queryForObject("SELECT COUNT(*) FROM photos WHERE deleted_at IS NOT NULL",Integer.class)).isEqualTo(8);
        assertThat(target.queryForObject("SELECT COUNT(*) FROM photos WHERE asset_id=?",Integer.class,asset.id())).isEqualTo(1);
        assertThat(target.queryForObject("SELECT COUNT(*) FROM fragment_photos WHERE asset_id=?",Integer.class,asset.id())).isEqualTo(1);
        assertThat(target.queryForObject("SELECT image_data FROM fragment_photos WHERE id=?",byte[].class,MemoryBackupTest.PHOTO)).containsExactly(1,2,3,4);
        // Reopen the root instead of relying on the restoring storage instance's state.
        DiskPhotoStorage reopened=storage("target-photos");
        assertThat(reopened.read(asset,false)).containsExactly(PhotoBackupTest.ORIGINAL);
        assertThat(reopened.read(asset,true)).containsExactly(PhotoBackupTest.THUMBNAIL);
        try(var files=Files.list(reopened.root().resolve("originals"))){assertThat(files.count()).isEqualTo(1);}
        try(var files=Files.list(reopened.root().resolve("thumbnails"))){assertThat(files.count()).isEqualTo(1);}
    }
}
