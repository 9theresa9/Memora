package com.jianzhang.journal;

import com.jianzhang.journal.maintenance.Maintenance;

import java.nio.file.*;
import java.util.*;
import java.sql.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.assertj.core.api.Assertions.*;

class BackupTest {
    @TempDir Path directory;
    @Test void legacyH2BackupRestoresUsersStagesReflectionsAndPhotoBytes()throws Exception{
        String url="jdbc:h2:file:"+directory.resolve("original/journal");Flyway.configure().dataSource(url,"journal","").target("6").load().migrate();
        Path backup=directory.resolve("private-backup.zip");
        try(Connection connection=DriverManager.getConnection(url,"journal","")){
            JdbcTemplate db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            db.update("INSERT INTO users(username,password_hash) VALUES('synthetic-backup-owner','synthetic-hash')");
            db.update("INSERT INTO stages(id,owner,title,summary,submission_key) VALUES('s','synthetic-backup-owner','Synthetic stage','Backup only','s-key')");
            db.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,date_precision,category,mood,place,tags,submission_key) VALUES('e','synthetic-backup-owner','s','Synthetic entry','Body','Feeling','UNKNOWN','DAILY','','','','e-key')");
            db.update("INSERT INTO reflections(id,owner,stage_id,body,submission_key) VALUES('r','synthetic-backup-owner','s','Synthetic insight','r-key')");
            db.update("INSERT INTO photos(id,entry_id,content_type,image_data) VALUES('p','e','image/png',?)",new byte[]{1,2,3});
            var env=new MockEnvironment().withProperty("journal.command","backup").withProperty("journal.backup-path",backup.toString());new Maintenance(env,db,new BCryptPasswordEncoder()).run(new DefaultApplicationArguments());
            assertThat(Files.size(backup)).isPositive();
            assertThatThrownBy(()->new Maintenance(env,db,new BCryptPasswordEncoder()).run(new DefaultApplicationArguments())).isInstanceOf(IllegalArgumentException.class);
        }
        Path restore=directory.resolve("restored");Files.createDirectories(restore);org.h2.tools.Restore.execute(backup.toString(),restore.toString(),"journal");
        try(Connection connection=DriverManager.getConnection("jdbc:h2:file:"+restore.resolve("journal"),"journal","")){
            JdbcTemplate db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));assertThat(db.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isEqualTo(1);assertThat(db.queryForObject("SELECT body FROM reflections WHERE id='r'",String.class)).isEqualTo("Synthetic insight");assertThat(db.queryForObject("SELECT image_data FROM photos WHERE id='p'",byte[].class)).containsExactly((byte)1,(byte)2,(byte)3);
        }
    }
    @Test void backupFileAndTemporaryDirectoryArePrivateBeforeDatabaseWrites()throws Exception{
        String url="jdbc:h2:file:"+directory.resolve("permissions/journal");Flyway.configure().dataSource(url,"journal","").target("6").load().migrate();
        Path target=directory.resolve("sensitive.zip");
        try(Connection connection=DriverManager.getConnection(url,"journal","")){
            JdbcTemplate db=new JdbcTemplate(new SingleConnectionDataSource(connection,true)){
                @Override public void execute(String sql){
                    if(sql.startsWith("BACKUP TO '")){
                        Path writing=Path.of(sql.substring(11,sql.length()-1).replace("''","'"));
                        assertThat(Files.exists(writing)).isTrue();
                        try{assertThat(Files.getPosixFilePermissions(writing)).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));assertThat(Files.getPosixFilePermissions(writing.getParent())).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
                    }
                    super.execute(sql);
                }
            };
            new Maintenance(new MockEnvironment().withProperty("journal.command","backup").withProperty("journal.backup-path",target.toString()),db,new BCryptPasswordEncoder()).run(new DefaultApplicationArguments());
            assertThat(Files.getPosixFilePermissions(target)).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        }
    }
    @Test void migrationFromVersionOnePreservesExistingStages()throws Exception{
        String url="jdbc:h2:file:"+directory.resolve("upgrade/journal");Flyway.configure().dataSource(url,"journal","").target("1").load().migrate();
        try(Connection connection=DriverManager.getConnection(url,"journal","")){JdbcTemplate db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));for(int i=0;i<2;i++)db.update("INSERT INTO stages(id,owner,title,summary,submission_key) VALUES(?,?,?,?,?)",UUID.randomUUID().toString(),"synthetic-migration-owner","Stage "+i,"",UUID.randomUUID().toString());}
        Flyway.configure().dataSource(url,"journal","").load().migrate();
        try(Connection connection=DriverManager.getConnection(url,"journal","")){JdbcTemplate db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));assertThat(db.queryForObject("SELECT COUNT(*) FROM stages",Integer.class)).isEqualTo(2);assertThat(db.queryForObject("SELECT COUNT(*) FROM submission_lock",Integer.class)).isEqualTo(1);}
    }
}
