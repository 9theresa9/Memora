package com.jianzhang.journal.maintenance;

import com.jianzhang.journal.media.adapter.storage.DiskPhotoStorage;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

class PhotoMigrationTest {
    @TempDir Path directory;
    JdbcTemplate database(){String url="jdbc:h2:mem:migrate-"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";Flyway.configure().dataSource(url,"sa","").locations("classpath:db/migration").load().migrate();return new JdbcTemplate(new DriverManagerDataSource(url,"sa",""));}
    byte[] image()throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(4,5,BufferedImage.TYPE_INT_ARGB),"png",out);out.write("already-sanitized-legacy".getBytes());return out.toByteArray();}
    String seed(JdbcTemplate db)throws Exception{String entry=UUID.randomUUID().toString(),photo=UUID.randomUUID().toString();db.update("INSERT INTO users(username,password_hash) VALUES('owner','fixture')");db.update("INSERT INTO entries(id,owner,title,body,feelings,date_precision,category,mood,place,tags,submission_key) VALUES(?,'owner','Legacy','fixture','','UNKNOWN','DAILY','','','',?)",entry,UUID.randomUUID().toString());db.update("INSERT INTO photos(id,entry_id,content_type,image_data) VALUES(?,?,?,?)",photo,entry,"image/png",image());return photo;}
    @Test void dryRunDoesNotWriteThenRepeatedMigrationAndBlobRollbackPreserveBytes()throws Exception{
        var db=database();String photo=seed(db);var storage=new DiskPhotoStorage(directory.resolve("assets"),64*1024*1024,0);var migration=new PhotoMigration(db,storage);
        assertThat(migration.run("to-files",false).changed()).isZero();assertThat(storage.isEmpty()).isTrue();assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo)).isNull();
        assertThat(migration.run("to-files",true).changed()).isEqualTo(1);String asset=db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo);assertThat(asset).isNotBlank();assertThat(db.queryForObject("SELECT image_data FROM photos WHERE id=?",byte[].class,photo)).isEqualTo(image());
        assertThat(migration.run("to-files",true).changed()).isZero();assertThat(migration.run("verify",false).inspected()).isEqualTo(1);
        assertThat(migration.run("to-blobs",false).changed()).isZero();assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo)).isEqualTo(asset);
        assertThat(migration.run("to-blobs",true).changed()).isEqualTo(1);assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo)).isNull();assertThat(db.queryForObject("SELECT image_data FROM photos WHERE id=?",byte[].class,photo)).isEqualTo(image());assertThat(storage.isEmpty()).isFalse();
    }
    @Test void corruptFileStopsRollbackWithoutChangingAssociation()throws Exception{
        var db=database();String photo=seed(db);var storage=new DiskPhotoStorage(directory.resolve("assets"),64*1024*1024,0);var migration=new PhotoMigration(db,storage);migration.run("to-files",true);String asset=db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo);java.nio.file.Files.write(storage.root().resolve("originals").resolve(asset),new byte[]{0});
        assertThatThrownBy(()->migration.run("to-blobs",true)).isInstanceOf(ArchiveProblem.class);assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo)).isEqualTo(asset);assertThat(db.queryForObject("SELECT image_data FROM photos WHERE id=?",byte[].class,photo)).isEqualTo(image());
    }
}
