package com.jianzhang.journal;

import com.jianzhang.journal.backup.DatabaseSnapshot;
import com.jianzhang.journal.backup.ExportService;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

class MemoryBackupTest {
    @TempDir Path directory;
    static final String OWNER="memory-owner", OTHER="other-owner";
    static final String STAGE=id("stage"), ENTRY=id("entry"), OTHER_ENTRY=id("other-entry"),
        FRAGMENT=id("fragment"), TOPIC=id("topic"), REF=id("reference"), PHOTO=id("fragment-photo");
    static final List<String> MEMORY_TABLES=List.of("fragments","fragment_photos","topics","topic_entries");
    static String id(String text){return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8)).toString();}
    JdbcTemplate database(boolean legacy) {
        String url="jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
        var config=Flyway.configure().dataSource(url,"journal","");if(legacy)config.target("2");config.load().migrate();
        return new JdbcTemplate(new DriverManagerDataSource(url,"journal",""));
    }
    static void seed(JdbcTemplate db) {
        db.update("INSERT INTO users(username,password_hash) VALUES(?,?),(?,?)",OWNER,"private-hash",OTHER,"other-private-hash");
        db.update("INSERT INTO stages(id,owner,title,summary,submission_key) VALUES(?,?,'原来的阶段','保留',?)",STAGE,OWNER,id("stage-key"));
        for(String owner:List.of(OWNER,OTHER))db.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,date_precision,category,mood,place,tags,submission_key) VALUES(?,?,?,'整理后的经历','Edited body','后来修改','UNKNOWN','DAILY','','','',?)",owner.equals(OWNER)?ENTRY:OTHER_ENTRY,owner,owner.equals(OWNER)?STAGE:null,id(owner+"entry-key"));
        db.update("INSERT INTO fragments(id,owner,body,occurred_on,date_precision,version,submission_key,converted_entry_id,conversion_key,deleted_at,created_at,updated_at) VALUES(?,?,?,'1999-01-01','YEAR',4,?,?,?,?,?,?)",FRAGMENT,OWNER,"原始片段 🌱",id("fragment-key"),ENTRY,id("conversion-key"),OffsetDateTime.parse("2026-10-01T01:02:03.123456Z"),OffsetDateTime.parse("2026-09-01T01:02:03.123456Z"),OffsetDateTime.parse("2026-10-01T01:02:03.123456Z"));
        db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,image_data) VALUES(?,?,'image/png',?)",PHOTO,FRAGMENT,new byte[]{1,2,3,4});
        db.update("INSERT INTO topics(id,owner,title,description,version,submission_key) VALUES(?,?,?,'这些经历的联系',3,?)",TOPIC,OWNER,"与远方有关 🗺️",id("topic-key"));
        db.update("INSERT INTO topic_entries(id,owner,topic_id,entry_id,position_index) VALUES(?,?,?,?,0)",REF,OWNER,TOPIC,ENTRY);
    }
    Path snapshot(JdbcTemplate source,String name)throws Exception {Path path=directory.resolve(name+".zip");new DatabaseSnapshot(source).write(path);return path;}
    static void assertEmpty(JdbcTemplate db) {for(String table:List.of("users","stages","entries","reflections","photos","fragments","fragment_photos","topics","topic_entries"))assertThat(db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).as(table).isZero();}
    static void assertMemorySame(JdbcTemplate source,JdbcTemplate target) {
        LogicalBackupTest.assertSame(source,target);
        for(String table:MEMORY_TABLES){var left=LogicalBackupTest.normalizedRows(source,table);var right=LogicalBackupTest.normalizedRows(target,table);assertThat(right).hasSameSizeAs(left);for(int n=0;n<left.size();n++)for(String field:left.get(n).keySet()){Object a=left.get(n).get(field),b=right.get(n).get(field);if(a instanceof byte[] bytes)assertThat((byte[])b).containsExactly(bytes);else assertThat(b).as(table+"."+field).isEqualTo(a);}}
    }
    @Test void writesExplicitV2AndRoundTripsEveryMemoryColumnIncludingImmutableConvertedSource()throws Exception {
        String oldUrl="jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(oldUrl,"journal","").target("3").load().migrate();
        var source=new JdbcTemplate(new DriverManagerDataSource(oldUrl,"journal",""));seed(source);Path file=snapshot(source,"v2");var archive=Archive.read(file);
        assertThat(archive.manifest.getProperty("version")).isEqualTo("2");assertThat(archive.manifest.getProperty("schema")).isEqualTo("2");assertThat(archive.version).isEqualTo(2);
        assertThat(archive.tables.keySet()).containsAll(MEMORY_TABLES);
        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
        var target=database(false);new DatabaseSnapshot(target).restore(file,true);assertEmpty(target);new DatabaseSnapshot(target).restore(file,false);assertMemorySame(source,target);
        assertThat(target.queryForObject("SELECT body FROM fragments WHERE id=?",String.class,FRAGMENT)).isEqualTo("原始片段 🌱");
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");assertMemorySame(source,target);
    }
    @Test void restoresExactLegacyV1IntoEmptyNewSchemaWithoutInventingMemoryData()throws Exception {
        var legacy=database(true);LogicalBackupTest.seed(legacy);Path file=snapshot(legacy,"v1");var archive=Archive.read(file);
        assertThat(archive.version).isEqualTo(1);assertThat(archive.tables.keySet()).containsExactly("users","stages","entries","reflections","photos","submission_lock");
        var target=database(false);new DatabaseSnapshot(target).restore(file,false);LogicalBackupTest.assertSame(legacy,target);
        for(String table:MEMORY_TABLES)assertThat(target.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).isZero();
    }
    @Test void v1CannotRestoreOverMemoryRowsEvenWhenLegacyTablesAreEmpty()throws Exception {
        var legacy=database(true);Path file=snapshot(legacy,"empty-v1");var target=database(false);
        target.execute("SET REFERENTIAL_INTEGRITY FALSE");target.update("INSERT INTO topics(id,owner,title,description,submission_key) VALUES(?,?,'keep','',?)",TOPIC,OWNER,id("occupied-topic-key"));target.execute("SET REFERENTIAL_INTEGRITY TRUE");
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertThat(target.queryForObject("SELECT title FROM topics",String.class)).isEqualTo("keep");
    }
    @Test void lateMemoryInsertFailureRollsBackLegacyAndMemoryRowsTogether()throws Exception {
        var source=database(false);seed(source);Path file=snapshot(source,"rollback");var target=database(false);target.execute("ALTER TABLE topic_entries ADD CONSTRAINT refuse_restore CHECK(position_index>0)");
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(file,false)).isInstanceOf(java.sql.SQLException.class);assertEmpty(target);
    }
    @Test void v2DryRunRejectsAnUnupgradedTargetBeforeReportingSuccess()throws Exception {
        var source=database(false);seed(source);Path file=snapshot(source,"new-schema");var legacyTarget=database(true);
        assertThatThrownBy(()->new DatabaseSnapshot(legacyTarget).restore(file,true)).isInstanceOf(IOException.class).hasMessageContaining("Target schema");
        assertThat(legacyTarget.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isZero();
    }
    @Test void unknownVersionAndPartialMemorySchemaFailClosed()throws Exception {
        var source=database(false);seed(source);Path original=snapshot(source,"unknown");var archive=Archive.read(original);archive.version=99;archive.manifest.setProperty("version","99");archive.manifest.setProperty("schema","99");Path bad=directory.resolve("unknown-version.zip");archive.write(bad);var target=database(false);
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(bad,false)).isInstanceOf(IOException.class).hasMessageContaining("Unsupported");assertEmpty(target);
        var partial=database(true);partial.execute("CREATE TABLE fragments(id VARCHAR(36))");Path incomplete=directory.resolve("incomplete.zip");assertThatThrownBy(()->new DatabaseSnapshot(partial).write(incomplete)).isInstanceOf(IOException.class).hasMessageContaining("schema");assertThat(incomplete).doesNotExist();
    }
    record Attack(String name,Consumer<Archive> mutation){@Override public String toString(){return name;}}
    static Stream<Attack> invalidMemoryRows(){return Stream.of(
        new Attack("unknown fragment owner",a->a.row("fragments").put("owner","missing-owner")),
        new Attack("foreign conversion target",a->a.row("fragments").put("converted_entry_id",OTHER_ENTRY)),
        new Attack("missing conversion target",a->a.row("fragments").put("converted_entry_id",id("missing"))),
        new Attack("unpaired conversion key",a->a.row("fragments").put("conversion_key",null)),
        new Attack("duplicate conversion target",a->{var row=new LinkedHashMap<>(a.row("fragments"));row.put("id",id("duplicate-fragment"));row.put("submission_key",id("duplicate-submission"));row.put("conversion_key",id("different-conversion"));a.tables.get("fragments").rows.add(row);}),
        new Attack("duplicate conversion key",a->{var row=new LinkedHashMap<>(a.row("fragments"));row.put("id",id("duplicate-fragment"));row.put("submission_key",id("duplicate-submission"));a.tables.get("fragments").rows.add(row);}),
        new Attack("invalid submission key",a->a.row("fragments").put("submission_key","unsafe/key")),
        new Attack("invalid fragment id",a->a.row("fragments").put("id","../outside")),
        new Attack("negative version",a->a.row("topics").put("version",-1L)),
        new Attack("unknown topic owner",a->a.row("topics").put("owner","missing-owner")),
        new Attack("foreign reference owner",a->a.row("topic_entries").put("owner",OTHER)),
        new Attack("foreign topic entry",a->a.row("topic_entries").put("entry_id",OTHER_ENTRY)),
        new Attack("missing topic",a->a.row("topic_entries").put("topic_id",id("missing-topic"))),
        new Attack("negative order",a->a.row("topic_entries").put("position_index",-1)),
        new Attack("order gap",a->a.row("topic_entries").put("position_index",1)),
        new Attack("duplicate reference",a->{var row=new LinkedHashMap<>(a.row("topic_entries"));row.put("id",id("duplicate-reference"));row.put("position_index",1);a.tables.get("topic_entries").rows.add(row);}),
        new Attack("missing fragment photo parent",a->a.row("fragment_photos").put("fragment_id",id("missing-fragment"))),
        new Attack("unsafe photo mime",a->a.row("fragment_photos").put("content_type","image/svg+xml")),
        new Attack("oversized photo",a->a.row("fragment_photos").put("image_data",new byte[8*1024*1024+1])),
        new Attack("empty photo",a->a.row("fragment_photos").put("image_data",new byte[0])),
        new Attack("too many fragment photos",a->{for(int n=1;n<7;n++){var row=new LinkedHashMap<>(a.row("fragment_photos"));row.put("id",id("extra-photo-"+n));a.tables.get("fragment_photos").rows.add(row);}}),
        new Attack("unknown precision",a->a.row("fragments").put("date_precision","AROUND")),
        new Attack("unknown precision with date",a->a.row("fragments").put("date_precision","UNKNOWN")),
        new Attack("unnormalized month",a->{a.row("fragments").put("date_precision","MONTH");a.row("fragments").put("occurred_on","2000-02-02");}),
        new Attack("too long topic title",a->a.row("topics").put("title","a".repeat(121))),
        new Attack("too long fragment body",a->a.row("fragments").put("body","a".repeat(10001))),
        new Attack("too long topic description",a->a.row("topics").put("description","a".repeat(10001))),
        new Attack("blank fragment body",a->a.row("fragments").put("body"," ")),
        new Attack("blank topic title",a->a.row("topics").put("title"," ")),
        new Attack("too many topic references",a->{
            var entry=a.tables.get("entries").rows.stream().filter(row->OWNER.equals(row.get("owner"))).findFirst().orElseThrow();
            a.tables.get("topic_entries").rows.clear();
            for(int n=0;n<201;n++){String eid=id("bulk-entry-"+n);var copy=new LinkedHashMap<>(entry);copy.put("id",eid);copy.put("submission_key",id("bulk-entry-key-"+n));a.tables.get("entries").rows.add(copy);var reference=new LinkedHashMap<String,Object>();reference.put("id",id("bulk-reference-"+n));reference.put("owner",OWNER);reference.put("topic_id",TOPIC);reference.put("entry_id",eid);reference.put("position_index",n);a.tables.get("topic_entries").rows.add(reference);}
        })
    );}
    @ParameterizedTest(name="{0}") @MethodSource("invalidMemoryRows") void rejectsChecksumValidMaliciousRowsBeforeAnyWrite(Attack attack)throws Exception {
        var source=database(false);seed(source);var archive=Archive.read(snapshot(source,"source"));assertThat(archive.tables.keySet()).containsAll(MEMORY_TABLES);attack.mutation.accept(archive);Path bad=directory.resolve("hostile.zip");archive.write(bad);var target=database(false);
        assertThatThrownBy(()->new DatabaseSnapshot(target).restore(bad,false)).as(attack.name).isInstanceOf(IOException.class);assertEmpty(target);
    }
    @Test void contentExportContainsOwnedSourcePhotosAndOrderedTopicReferencesWithoutCredentialsOrOtherOwnerData()throws Exception {
        var source=database(false);seed(source);
        source.update("INSERT INTO fragments(id,owner,body,date_precision,submission_key) VALUES(?,?,'OTHER PRIVATE FRAGMENT','UNKNOWN',?)",id("other-fragment"),OTHER,id("other-fragment-key"));
        source.update("INSERT INTO fragment_photos(id,fragment_id,content_type,image_data) VALUES(?,?,'image/png',?)",id("other-photo"),id("other-fragment"),"OTHER PRIVATE PHOTO".getBytes(StandardCharsets.UTF_8));
        source.update("INSERT INTO topics(id,owner,title,description,submission_key) VALUES(?,?,'OTHER PRIVATE TOPIC','',?)",id("other-topic"),OTHER,id("other-topic-key"));
        source.update("UPDATE entries SET deleted_at=CURRENT_TIMESTAMP WHERE id=?",ENTRY);
        source.execute("SET REFERENTIAL_INTEGRITY FALSE");source.update("INSERT INTO fragments(id,owner,body,date_precision,submission_key,converted_entry_id,conversion_key) VALUES(?,?,'Owned corrupt source','UNKNOWN',?,?,?)",id("foreign-linked-fragment"),OWNER,id("foreign-linked-key"),OTHER_ENTRY,id("foreign-conversion-key"));source.update("INSERT INTO topic_entries(id,owner,topic_id,entry_id,position_index) VALUES(?,?,?,?,1)",id("foreign-reference"),OWNER,TOPIC,OTHER_ENTRY);source.execute("SET REFERENTIAL_INTEGRITY TRUE");
        var output=new ByteArrayOutputStream();new ExportService(source).write(OWNER,output);var files=unzip(output.toByteArray());
        assertThat(new String(files.get("manifest.json"),StandardCharsets.UTF_8)).contains("\"version\":4");
        assertThat(files).containsKeys("fragments/"+FRAGMENT+".json","fragments/"+FRAGMENT+".md","fragment_photos/"+FRAGMENT+"/"+PHOTO+".png","topics/"+TOPIC+".json","topic_entries/"+TOPIC+"/"+REF+".json");
        assertThat(new String(files.get("fragments/"+FRAGMENT+".json"),StandardCharsets.UTF_8)).contains("原始片段 🌱",ENTRY,"deleted_at");
        assertThat(files.get("fragment_photos/"+FRAGMENT+"/"+PHOTO+".png")).containsExactly(1,2,3,4);
        assertThat(new String(files.get("topic_entries/"+TOPIC+"/"+REF+".json"),StandardCharsets.UTF_8)).contains("\"position_index\":0","\"entry_available\":false");
        assertThat(String.join("\n",files.keySet())).doesNotContain(id("other-fragment"),id("other-topic"),id("other-photo"),id("foreign-reference"));
        String all=files.entrySet().stream().filter(e->!e.getKey().endsWith(".png")).map(e->new String(e.getValue(),StandardCharsets.UTF_8)).reduce("",String::concat);
        assertThat(all).doesNotContain("private-hash","OTHER PRIVATE",OTHER_ENTRY,"password_hash","conversion_key","submission_key");
    }
    static Map<String,byte[]> unzip(byte[] bytes)throws IOException {Map<String,byte[]> result=new LinkedHashMap<>();try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){ZipEntry e;while((e=zip.getNextEntry())!=null)result.put(e.getName(),zip.readAllBytes());}return result;}
    static class Archive {
        Properties manifest=new Properties();int version;LinkedHashMap<String,DataTable> tables=new LinkedHashMap<>();
        Map<String,Object> row(String name){return tables.get(name).rows.getFirst();}
        static Archive read(Path file)throws Exception {
            var a=new Archive();var parts=unzip(Files.readAllBytes(file));a.manifest.load(new ByteArrayInputStream(parts.get("manifest.properties")));
            try(var in=new DataInputStream(new ByteArrayInputStream(parts.get("snapshot.bin")))){assertThat(in.readUTF()).isEqualTo("jianzhang-database-snapshot");a.version=in.readInt();int count=in.readInt();for(int i=0;i<count;i++){String name=in.readUTF();var table=new DataTable();int columns=in.readInt();for(int c=0;c<columns;c++)table.columns.put(in.readUTF(),in.readUTF());long rows=in.readLong();for(int r=0;r<rows;r++){var row=new LinkedHashMap<String,Object>();for(var column:table.columns.entrySet()){Object value=null;if(in.readBoolean())value=switch(column.getValue()){case "INTEGER"->in.readInt();case "LONG"->in.readLong();case "BOOLEAN"->in.readBoolean();case "BYTES"->in.readNBytes(in.readInt());default->new String(in.readNBytes(in.readInt()),StandardCharsets.UTF_8);};row.put(column.getKey(),value);}table.rows.add(row);}a.tables.put(name,table);}}
            return a;
        }
        void write(Path path)throws Exception {
            var payload=new ByteArrayOutputStream();try(var out=new DataOutputStream(payload)){out.writeUTF("jianzhang-database-snapshot");out.writeInt(version);out.writeInt(tables.size());for(var tableEntry:tables.entrySet()){out.writeUTF(tableEntry.getKey());var table=tableEntry.getValue();out.writeInt(table.columns.size());for(var col:table.columns.entrySet()){out.writeUTF(col.getKey());out.writeUTF(col.getValue());}out.writeLong(table.rows.size());manifest.setProperty("rows."+tableEntry.getKey(),Integer.toString(table.rows.size()));for(var row:table.rows)for(var col:table.columns.entrySet()){Object value=row.get(col.getKey());out.writeBoolean(value!=null);if(value==null)continue;switch(col.getValue()){case "INTEGER"->out.writeInt((Integer)value);case "LONG"->out.writeLong((Long)value);case "BOOLEAN"->out.writeBoolean((Boolean)value);default->{byte[] bytes=value instanceof byte[] b?b:value.toString().getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);}}}}}
            manifest.setProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())));
            try(var zip=new ZipOutputStream(Files.newOutputStream(path))){zip.putNextEntry(new ZipEntry("snapshot.bin"));zip.write(payload.toByteArray());zip.closeEntry();zip.putNextEntry(new ZipEntry("manifest.properties"));manifest.store(zip,"Checksum-valid malicious fixture");zip.closeEntry();}
        }
    }
    static class DataTable {LinkedHashMap<String,String> columns=new LinkedHashMap<>();List<Map<String,Object>> rows=new ArrayList<>();}
}
