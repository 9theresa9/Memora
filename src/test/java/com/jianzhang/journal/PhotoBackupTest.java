package com.jianzhang.journal;

import com.jianzhang.journal.media.port.PhotoStorage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

class PhotoBackupTest {
    @TempDir Path directory;
    JdbcTemplate database() {
        String url="jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url,"journal","").load().migrate();
        var db=new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));
        return db;
    }
    @Test void latestSchemaEmitsV4WithoutChangingLegacyLayouts()throws Exception {
        var db=database();MemoryBackupTest.seed(db);
        var path=directory.resolve("v4.zip");new DatabaseSnapshot(db).write(path);
        var archive=MemoryBackupTest.Archive.read(path);
        assertThat(archive.version).isEqualTo(4);
        assertThat(archive.tables).containsKey("photo_assets");
        assertThat(archive.tables.get("photos").columns).containsKeys("asset_id","deleted_at");
        assertThat(SnapshotSchema.V1_TABLES.stream().filter(t->t.name().equals("photos")).findFirst().orElseThrow().names()).isEqualTo("id,entry_id,content_type,image_data,created_at");
        assertThat(SnapshotSchema.V2_TABLES.stream().filter(t->t.name().equals("fragment_photos")).findFirst().orElseThrow().names()).isEqualTo("id,fragment_id,content_type,image_data,created_at");
    }
    DiskPhotoStorage storage(String name){return new DiskPhotoStorage(directory.resolve(name),64L*1024*1024,0);}
    static final String ASSET=MemoryBackupTest.id("disk-asset"), PHOTO=MemoryBackupTest.id("disk-photo");
    static final byte[] ORIGINAL=png(12), THUMBNAIL=png(3);
    static byte[] png(int size) {
        try {var out=new ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",out);return out.toByteArray();}
        catch(IOException error){throw new ExceptionInInitializerError(error);}
    }
    static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}
    static PhotoStorage.Asset seedDisk(JdbcTemplate db,PhotoStorage storage)throws Exception {
        MemoryBackupTest.seed(db);
        var asset=new PhotoStorage.Asset(ASSET,"image/png",ORIGINAL.length,hash(ORIGINAL),THUMBNAIL.length,hash(THUMBNAIL));
        storage.restore(asset,ORIGINAL,THUMBNAIL);
        db.update("INSERT INTO photo_assets(id,content_type,byte_length,sha256,thumbnail_length,thumbnail_sha256) VALUES(?,?,?,?,?,?)",asset.id(),asset.contentType(),asset.byteLength(),asset.sha256(),asset.thumbnailLength(),asset.thumbnailSha256());
        db.update("INSERT INTO photos(id,entry_id,content_type,asset_id,deleted_at) VALUES(?,?,'image/png',?,CURRENT_TIMESTAMP)",PHOTO,MemoryBackupTest.ENTRY,ASSET);
        db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,asset_id) VALUES(?,?,'image/png',?)",MemoryBackupTest.id("shared-photo"),MemoryBackupTest.FRAGMENT,ASSET);
        for(int n=0;n<7;n++)db.update("INSERT INTO photos(id,entry_id,content_type,image_data,deleted_at) VALUES(?,?,'image/png',?,CURRENT_TIMESTAMP)",MemoryBackupTest.id("retained-"+n),MemoryBackupTest.ENTRY,new byte[]{3,4});
        return asset;
    }
    @Test void roundTripsOriginalThumbnailSharedAssetLegacyBlobAndRemovedAssociations()throws Exception {
        var source=database();var sourceFiles=storage("source");var asset=seedDisk(source,sourceFiles);
        var backup=directory.resolve("mixed.zip");new DatabaseSnapshot(source,sourceFiles).write(backup);
        var target=database();var targetFiles=storage("target");
        new DatabaseSnapshot(target,targetFiles).restore(backup,true);SafetySnapshotTest.assertEmpty(target);assertThat(targetFiles.isEmpty()).isTrue();
        new DatabaseSnapshot(target,targetFiles).restore(backup,false);MemoryBackupTest.assertMemorySame(source,target);
        assertThat(LogicalBackupTest.normalizedRows(target,"photo_assets")).isEqualTo(LogicalBackupTest.normalizedRows(source,"photo_assets"));
        assertThat(targetFiles.read(asset,false)).containsExactly(ORIGINAL);assertThat(targetFiles.read(asset,true)).containsExactly(THUMBNAIL);
    }
    @Test void validatesAssetBytesAndAllRelationshipsBeforeAnyDestinationWrite()throws Exception {
        var source=database();var sourceFiles=storage("source");seedDisk(source,sourceFiles);
        var backup=directory.resolve("good.zip");new DatabaseSnapshot(source,sourceFiles).write(backup);
        for(String attack:List.of("hash","length","original-bytes","thumbnail-bytes","missing-reference","unsafe-path","late-relationship","cross-owner","two-sources","neither-source","active-cap")) {
            var archive=MemoryBackupTest.Archive.read(backup);
            switch(attack) {
                case "hash"->archive.row("photo_assets").put("sha256","0".repeat(64));
                case "length"->archive.row("photo_assets").put("byte_length",99L);
                case "original-bytes"->archive.row("photo_assets").put("original_data",new byte[ORIGINAL.length]);
                case "thumbnail-bytes"->archive.row("photo_assets").put("thumbnail_data",new byte[THUMBNAIL.length]);
                case "active-cap"->archive.tables.get("photos").rows.forEach(r->r.put("deleted_at",null));
                case "missing-reference"->archive.row("photos").put("asset_id",MemoryBackupTest.id("missing"));
                case "unsafe-path"->archive.row("photo_assets").put("id","../escape");
                case "late-relationship"->archive.row("topic_entries").put("entry_id",MemoryBackupTest.OTHER_ENTRY);
                case "cross-owner"->archive.tables.get("photos").rows.stream().filter(r->ASSET.equals(r.get("asset_id"))).findFirst().orElseThrow().put("entry_id",MemoryBackupTest.OTHER_ENTRY);
                case "two-sources"->archive.tables.get("photos").rows.stream().filter(r->ASSET.equals(r.get("asset_id"))).findFirst().orElseThrow().put("image_data",new byte[]{4});
                case "neither-source"->{var r=archive.tables.get("photos").rows.getFirst();r.put("image_data",null);r.put("asset_id",null);}
            }
            var bad=directory.resolve(attack+".zip");archive.write(bad);var target=database();var targetFiles=storage("target-"+attack);
            assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(bad,false)).as(attack).isInstanceOf(IOException.class);
            SafetySnapshotTest.assertEmpty(target);assertThat(targetFiles.isEmpty()).as(attack).isTrue();
        }
    }
    @Test void rejectsNonemptyAssetDestinationIncludingForLegacySnapshotsAndDryRun()throws Exception {
        var source=database();var backup=directory.resolve("empty.zip");new DatabaseSnapshot(source,storage("source")).write(backup);
        var target=database();var targetFiles=storage("target");Files.createDirectories(targetFiles.root());Files.writeString(targetFiles.root().resolve("keep"),"unrelated retained file");
        assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(backup,true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(backup,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        SafetySnapshotTest.assertEmpty(target);assertThat(Files.readString(targetFiles.root().resolve("keep"))).isEqualTo("unrelated retained file");
    }
    @Test void sourceDamageNeverPublishesSnapshotOrSuccessfulExport()throws Exception {
        var source=database();var files=storage("source");seedDisk(source,files);Files.write(files.root().resolve("originals").resolve(ASSET),new byte[]{1});
        var backup=directory.resolve("damaged.zip");assertThatThrownBy(()->new DatabaseSnapshot(source,files).write(backup)).isInstanceOf(Exception.class);assertThat(backup).doesNotExist();
        assertThatThrownBy(()->new ExportService(source,new BackupService(source),null,null,files).write(MemoryBackupTest.OWNER,new ByteArrayOutputStream())).isInstanceOf(IOException.class);
        assertThat(source.queryForObject("SELECT COUNT(*) FROM export_generations",Integer.class)).isZero();
    }
    @Test void lateDatabaseFailureRollsBackRowsAndReportsRetainedImmutableFiles()throws Exception {
        var source=database();var files=storage("source");var asset=seedDisk(source,files);var backup=directory.resolve("rollback.zip");new DatabaseSnapshot(source,files).write(backup);
        var target=database();var targetFiles=storage("target");target.execute("ALTER TABLE topic_entries ADD CONSTRAINT reject_restore CHECK(position_index>0)");
        assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(backup,false)).isInstanceOf(IOException.class).hasMessageContaining("may remain");
        SafetySnapshotTest.assertEmpty(target);assertThat(targetFiles.read(asset,false)).containsExactly(ORIGINAL);
        assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(backup,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
    }
    @Test void v4ExportIncludesExactOriginalAndRemovedPhotoMetadata()throws Exception {
        var source=database();var files=storage("source");seedDisk(source,files);var out=new ByteArrayOutputStream();new ExportService(source,files).write(MemoryBackupTest.OWNER,out);
        var content=MemoryBackupTest.unzip(out.toByteArray());String path="photos/"+MemoryBackupTest.ENTRY+"/"+PHOTO;
        assertThat(content.get(path+".png")).containsExactly(ORIGINAL);
        var mapper=new tools.jackson.databind.json.JsonMapper();var metadata=mapper.readTree(content.get(path+".json"));
        assertThat(mapper.readTree(content.get("manifest.json")).path("version").asInt()).isEqualTo(4);
        assertThat(metadata.path("removed").asBoolean()).isTrue();assertThat(metadata.path("original_file").asString()).isEqualTo(path+".png");assertThat(metadata.path("asset_id").asString()).isEqualTo(ASSET);
        assertThat(content.get("fragment_photos/"+MemoryBackupTest.FRAGMENT+"/"+MemoryBackupTest.PHOTO+".png")).containsExactly(1,2,3,4);
    }
    @Test void encryptedEnvelopeStillAuthenticatesV4AssetsBeforeRestore()throws Exception {
        var source=database();var files=storage("source");var asset=seedDisk(source,files);var backup=directory.resolve("encrypted.jzb");char[] pass="correct private test passphrase".toCharArray();
        new EncryptedSnapshot(source,files).write(backup,pass);assertThat(Arrays.copyOf(Files.readAllBytes(backup),8)).isEqualTo("JZENC001".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var target=database();var targetFiles=storage("target");new EncryptedSnapshot(target,targetFiles).restore(backup,pass,false);assertThat(targetFiles.read(asset,false)).containsExactly(ORIGINAL);MemoryBackupTest.assertMemorySame(source,target);
    }

    @Test void migratedRetainedBlobAndUnreferencedAssetRemainRecoverable()throws Exception {
        var source=database();var files=storage("source");var asset=seedDisk(source,files);
        source.update("UPDATE photos SET image_data=? WHERE id=?",ORIGINAL,PHOTO);
        source.update("UPDATE fragment_photos SET image_data=? WHERE asset_id=?",ORIGINAL,ASSET);
        var out=new ByteArrayOutputStream();new ExportService(source,files).write(MemoryBackupTest.OWNER,out);
        var backup=directory.resolve("migrated.zip");new DatabaseSnapshot(source,files).write(backup);var target=database();var targetFiles=storage("target");new DatabaseSnapshot(target,targetFiles).restore(backup,false);MemoryBackupTest.assertMemorySame(source,target);
        source.update("UPDATE photos SET asset_id=NULL WHERE asset_id=?",ASSET);source.update("UPDATE fragment_photos SET asset_id=NULL WHERE asset_id=?",ASSET);
        var orphan=directory.resolve("retained.zip");new DatabaseSnapshot(source,files).write(orphan);var other=database();var otherFiles=storage("orphan-target");new DatabaseSnapshot(other,otherFiles).restore(orphan,false);
        assertThat(other.queryForObject("SELECT COUNT(*) FROM photo_assets",Integer.class)).isEqualTo(1);assertThat(otherFiles.read(asset,false)).containsExactly(ORIGINAL);
    }
    @Test void h2BackupCommandUsesFullPortableV4InsteadOfDatabaseOnlyZip()throws Exception {
        var source=database();var files=storage("source");seedDisk(source,files);var backup=directory.resolve("full-command.zip");
        var env=new org.springframework.mock.env.MockEnvironment().withProperty("journal.command","backup").withProperty("journal.backup-path",backup.toString());
        new Maintenance(env,source,new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(),files).run(new org.springframework.boot.DefaultApplicationArguments());
        var archive=MemoryBackupTest.Archive.read(backup);assertThat(archive.version).isEqualTo(4);assertThat(archive.row("photo_assets").get("original_data")).isEqualTo(ORIGINAL);
    }

    @Test void diskCapacityFailureNeverCommitsRestoredDatabaseRows()throws Exception {
        var source=database();var files=storage("source");seedDisk(source,files);var backup=directory.resolve("capacity.zip");new DatabaseSnapshot(source,files).write(backup);
        var target=database();var targetFiles=new DiskPhotoStorage(directory.resolve("too-small"),1,0);
        assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(backup,false)).isInstanceOf(IOException.class).hasMessageContaining("may remain");SafetySnapshotTest.assertEmpty(target);
    }
    @Test void damagedEncryptedAssetArchiveAuthenticatesBeforeAnyTargetMutation()throws Exception {
        var source=database();var files=storage("source");seedDisk(source,files);var backup=directory.resolve("auth.jzb");char[] pass="correct private test passphrase".toCharArray();new EncryptedSnapshot(source,files).write(backup,pass);
        byte[] damaged=Files.readAllBytes(backup);damaged[damaged.length-1]^=1;Files.write(backup,damaged);
        var target=database();var targetFiles=storage("target");assertThatThrownBy(()->new EncryptedSnapshot(target,targetFiles).restore(backup,pass,false)).isInstanceOf(IOException.class).hasMessageContaining("authentication");SafetySnapshotTest.assertEmpty(target);assertThat(targetFiles.isEmpty()).isTrue();
    }

    @Test void incompletePhotoSchemaCannotSilentlyEmitAnOlderFullSnapshot()throws Exception {
        for(int version:List.of(2,3,6)) {
            String url="jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
            Flyway.configure().dataSource(url,"journal","").target(Integer.toString(version)).load().migrate();
            var db=new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));db.execute("CREATE TABLE photo_assets(id VARCHAR(36) PRIMARY KEY)");
            var target=directory.resolve("partial-"+version+".zip");
            assertThatThrownBy(()->new DatabaseSnapshot(db,storage("partial-"+version)).write(target)).isInstanceOf(IOException.class).hasMessageContaining("schema");assertThat(target).doesNotExist();
        }
    }

    @Test void checksumValidNonImageAssetCannotPassContentVerification()throws Exception {
        var source=database();var files=storage("source");seedDisk(source,files);var backup=directory.resolve("valid-images.zip");new DatabaseSnapshot(source,files).write(backup);
        for(String field:List.of("original_data","thumbnail_data")) {
            var archive=MemoryBackupTest.Archive.read(backup);byte[] invalid="not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8);var asset=archive.row("photo_assets");asset.put(field,invalid);
            asset.put(field.equals("original_data")?"byte_length":"thumbnail_length",(long)invalid.length);asset.put(field.equals("original_data")?"sha256":"thumbnail_sha256",hash(invalid));
            var bad=directory.resolve(field+".zip");archive.write(bad);var target=database();var targetFiles=storage("target-"+field);
            assertThatThrownBy(()->new DatabaseSnapshot(target,targetFiles).restore(bad,false)).isInstanceOf(IOException.class).hasMessageContaining("image");SafetySnapshotTest.assertEmpty(target);assertThat(targetFiles.isEmpty()).isTrue();
        }
    }

}
