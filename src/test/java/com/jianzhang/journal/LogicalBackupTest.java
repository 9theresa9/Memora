package com.jianzhang.journal;

import com.jianzhang.journal.maintenance.Maintenance;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.assertj.core.api.Assertions.*;

class LogicalBackupTest {
    @TempDir Path directory;
    JdbcTemplate database(String name) {
        String url="jdbc:h2:file:"+directory.resolve(name+"/journal");
        Flyway.configure().dataSource(url,"journal","").load().migrate();
        return new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));
    }
    static void seed(JdbcTemplate db) {
        db.update("INSERT INTO users(username,password_hash,created_at) VALUES(?,?,?)","synthetic-owner","synthetic-hash",OffsetDateTime.parse("2020-01-01T01:02:03.123456Z"));
        db.update("INSERT INTO stages(id,owner,title,summary,version,submission_key) VALUES('s','synthetic-owner','童年 🌳','Summary',5,'stage-key')");
        db.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,occurred_on,date_precision,category,mood,place,tags,highlight,version,submission_key,deleted_at) VALUES('e','synthetic-owner','s','回忆','Body','Feeling','2000-02-29','DAY','DAILY','','','',TRUE,7,'entry-key',?)",OffsetDateTime.parse("2022-07-06T05:04:03.654321Z"));
        db.update("INSERT INTO reflections(id,owner,entry_id,body,submission_key) VALUES('r','synthetic-owner','e','多年后的感悟 🪷','reflection-key')");
        byte[] image=new byte[8*1024*1024];new Random(7).nextBytes(image);
        db.update("INSERT INTO photos(id,entry_id,content_type,image_data) VALUES('p','e','image/png',?)",image);
    }
    static void command(JdbcTemplate db,String command,Path file,boolean apply) throws Exception {
        var env=new MockEnvironment().withProperty("journal.command",command)
            .withProperty("journal.backup-path",file.toString()).withProperty("journal.restore-path",file.toString())
            .withProperty("journal.restore-apply",Boolean.toString(apply));
        new Maintenance(env,db,new BCryptPasswordEncoder()).run(new DefaultApplicationArguments());
    }
    static List<Map<String,Object>> normalizedRows(JdbcTemplate db,String table) {
        return db.query("SELECT * FROM "+table+" ORDER BY 1",(r,n)->{
            Map<String,Object> result=new LinkedHashMap<>();var meta=r.getMetaData();
            for(int i=1;i<=meta.getColumnCount();i++) {
                Object value=r.getObject(i);
                if(value instanceof Blob)value=r.getBytes(i);
                else if(value instanceof Clob)value=r.getString(i);
                else if(value!=null&&(meta.getColumnType(i)==Types.TIMESTAMP||meta.getColumnType(i)==Types.TIMESTAMP_WITH_TIMEZONE))value=DatabaseTime.instant(r,i);
                else if(value instanceof java.sql.Date)value=r.getObject(i,LocalDate.class);
                result.put(meta.getColumnName(i).toLowerCase(Locale.ROOT),value);
            }
            return result;
        });
    }
    static void assertSame(JdbcTemplate source,JdbcTemplate restored) {
        for(String table:List.of("users","stages","entries","reflections","photos","submission_lock")) {
            var left=normalizedRows(source,table); var right=normalizedRows(restored,table);
            assertThat(right).hasSameSizeAs(left);
            for(int row=0;row<left.size();row++)for(String column:left.get(row).keySet()){
                Object a=left.get(row).get(column),b=right.get(row).get(column);
                if(a instanceof byte[] bytes)assertThat((byte[])b).containsExactly(bytes);
                else assertThat(b).as(table+"."+column).isEqualTo(a);
            }
        }
    }
    @Test void privateFullSnapshotRestoresEveryApplicationColumnAndRejectsOverwrite() throws Exception {
        var source=database("source");seed(source);Path file=directory.resolve("complete.zip");
        command(source,"portable-backup",file,false);
        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        assertThatThrownBy(()->command(source,"portable-backup",file,false)).isInstanceOf(IllegalArgumentException.class);
        var restored=database("restored");command(restored,"restore",file,false);
        assertThat(restored.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isZero();
        command(restored,"restore",file,true);assertSame(source,restored);
        assertThatThrownBy(()->command(restored,"restore",file,true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertSame(source,restored);
    }
    @Test void rejectsCorruptionBeforeWritingAnyRows() throws Exception {
        var source=database("corrupt-source");seed(source);Path file=directory.resolve("original.zip");command(source,"portable-backup",file,false);
        Path bad=directory.resolve("corrupt.zip");
        try(var in=new ZipInputStream(Files.newInputStream(file));var out=new ZipOutputStream(Files.newOutputStream(bad))) {
            ZipEntry entry;while((entry=in.getNextEntry())!=null){out.putNextEntry(new ZipEntry(entry.getName()));byte[] content=in.readAllBytes();if(entry.getName().equals("snapshot.bin")) {for(int i=0;i<content.length-4;i++)if(content[i]=='B'&&content[i+1]=='o'&&content[i+2]=='d'&&content[i+3]=='y'){content[i]='C';break;}}out.write(content);out.closeEntry();}
        }
        var target=database("corrupt-target");assertThatThrownBy(()->command(target,"restore",bad,true)).isInstanceOf(java.io.IOException.class).hasMessageContaining("checksum");
        assertThat(target.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isZero();
        assertThat(target.queryForObject("SELECT COUNT(*) FROM entries",Integer.class)).isZero();
    }
    @Test void aDatabaseInsertFailureRollsBackAllEarlierRows() throws Exception {
        var source=database("rollback-source");seed(source);Path file=directory.resolve("rollback.zip");command(source,"portable-backup",file,false);
        var target=database("rollback-target");target.execute("ALTER TABLE photos ADD CONSTRAINT test_reject_photo CHECK(OCTET_LENGTH(image_data)<10)");
        assertThatThrownBy(()->command(target,"restore",file,true)).isInstanceOf(java.sql.SQLException.class);
        for(String table:List.of("users","stages","entries","reflections","photos"))assertThat(target.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).isZero();
    }
    @Test void aMismatchedManifestRowCountIsRejectedBeforeRestore() throws Exception {
        var source=database("count-source");seed(source);Path file=directory.resolve("count.zip");command(source,"portable-backup",file,false);
        Path bad=directory.resolve("bad-count.zip");
        try(var in=new ZipInputStream(Files.newInputStream(file));var out=new ZipOutputStream(Files.newOutputStream(bad))) {
            ZipEntry entry;while((entry=in.getNextEntry())!=null){out.putNextEntry(new ZipEntry(entry.getName()));byte[] content=in.readAllBytes();if(entry.getName().equals("manifest.properties"))content=new String(content,java.nio.charset.StandardCharsets.ISO_8859_1).replace("rows.users=1","rows.users=2").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);out.write(content);out.closeEntry();}
        }
        var target=database("count-target");assertThatThrownBy(()->command(target,"restore",bad,true)).isInstanceOf(java.io.IOException.class).hasMessageContaining("row count");
        assertThat(target.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isZero();
    }
    @Test void refusesOccupiedTargetEvenForDryRun() throws Exception {
        var source=database("occupied-source");seed(source);Path file=directory.resolve("occupied.zip");command(source,"portable-backup",file,false);
        var target=database("occupied-target");target.update("INSERT INTO users(username,password_hash) VALUES('do-not-touch','hash')");
        assertThatThrownBy(()->command(target,"restore",file,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertThat(target.queryForObject("SELECT password_hash FROM users WHERE username='do-not-touch'",String.class)).isEqualTo("hash");
    }
}
