package com.jianzhang.journal;

import static com.jianzhang.journal.SnapshotSchema.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Offline administrator backup. Not a public endpoint or a substitute for user content export. */
final class DatabaseSnapshot {
    private static final String FORMAT="jianzhang-database-snapshot";
    private static final long MAX_BYTES=20L*1024*1024*1024;
    private static final long MAX_ROWS=1_000_000;
    private final JdbcTemplate db;
    DatabaseSnapshot(JdbcTemplate db) { this.db=db; }
    private static Calendar utc() { return Calendar.getInstance(TimeZone.getTimeZone("UTC")); }

    void write(Path destination) throws Exception {
        Path target=destination.toAbsolutePath().normalize();
        if(!target.toString().endsWith(".zip")||Files.exists(target,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Backup must be a new .zip path; existing files are never overwritten");
        Path directory=privateDirectory(target.getParent());
        Path temporary=Files.createTempFile(directory,"snapshot-",".zip",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            try(Connection connection=Objects.requireNonNull(db.getDataSource()).getConnection()) {
                connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                connection.setReadOnly(true);connection.setAutoCommit(false);
                try(var zip=new ZipOutputStream(Files.newOutputStream(temporary))) {
                    Properties manifest=new Properties();manifest.setProperty("format",FORMAT);manifest.setProperty("version","1");manifest.setProperty("schema","1");
                    manifest.setProperty("createdAt",Instant.now().toString());manifest.setProperty("database",connection.getMetaData().getDatabaseProductName());
                    MessageDigest digest=MessageDigest.getInstance("SHA-256");
                    zip.putNextEntry(new ZipEntry("snapshot.bin"));
                    var data=new DataOutputStream(new DigestOutputStream(zip,digest));
                    data.writeUTF(FORMAT);data.writeInt(1);data.writeInt(TABLES.size());
                    for(Table table:TABLES) {
                        data.writeUTF(table.name());data.writeInt(table.columns().size());
                        for(Column column:table.columns()) { data.writeUTF(column.name());data.writeUTF(column.kind().name()); }
                        long count;try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table.name())) {rows.next();count=rows.getLong(1);}
                        if(count>MAX_ROWS)throw new IOException("Snapshot row limit exceeded");
                        data.writeLong(count);manifest.setProperty("rows."+table.name(),Long.toString(count));
                        try(var statement=connection.prepareStatement(table.select(),ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY)) {
                            statement.setFetchSize(connection.getMetaData().getDatabaseProductName().equals("MySQL")?Integer.MIN_VALUE:100);
                            try(var rows=statement.executeQuery()) {
                                long written=0;while(rows.next()) {for(int i=0;i<table.columns().size();i++)writeValue(data,table.columns().get(i),rows,i+1);written++;}
                                if(written!=count)throw new IOException("Database changed inside snapshot");
                            }
                        }
                    }
                    data.flush();zip.closeEntry();manifest.setProperty("sha256",HexFormat.of().formatHex(digest.digest()));
                    zip.putNextEntry(new ZipEntry("manifest.properties"));manifest.store(zip,"Private archive: includes account hashes and photo bytes");zip.closeEntry();
                    connection.commit();
                } catch(Exception error) {connection.rollback();throw error;}
            }
            // Verify the complete file before publication. A failed write never leaves a partial destination.
            inspect(temporary,null);
            Files.createLink(target,temporary);
        } finally {Files.deleteIfExists(temporary);Files.deleteIfExists(directory);}
    }

    void restore(Path source,boolean dryRun) throws Exception {
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Restore requires a regular snapshot .zip file");
        // Work on a private immutable copy so a changed input cannot bypass validation between passes.
        Path directory=privateDirectory(Path.of(System.getProperty("java.io.tmpdir")));
        Path copy=Files.createTempFile(directory,"restore-",".zip",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            try(var input=Files.newInputStream(source);var output=Files.newOutputStream(copy)) {
                byte[] buffer=new byte[65536];long total=0;int size;
                while((size=input.read(buffer))!=-1) {total+=size;if(total>MAX_BYTES)throw new IOException("Snapshot exceeds 20 GiB restore limit");output.write(buffer,0,size);}
            }
            inspect(copy,null); // All structure, row counts, types, relationships and checksum checked before writes.
            try(Connection connection=Objects.requireNonNull(db.getDataSource()).getConnection()) {
                connection.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);connection.setAutoCommit(false);
                try {
                    try(var statement=connection.createStatement();var lock=statement.executeQuery("SELECT id FROM submission_lock WHERE id=1 FOR UPDATE")) {
                        if(!lock.next())throw new IllegalStateException("Target schema is not initialized");
                    }
                    for(Table table:TABLES) {
                        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table.name())) {
                            rows.next();if(rows.getLong(1)!=(table.name().equals("submission_lock")?1:0))throw new IllegalStateException("Restore requires an empty target database; existing data is never overwritten");
                        }
                    }
                    if(!dryRun)inspect(copy,connection);
                    connection.commit();
                } catch(Exception error) {connection.rollback();throw error;}
            }
        } finally {Files.deleteIfExists(copy);Files.deleteIfExists(directory);}
    }

    private static Path privateDirectory(Path parent) throws IOException {
        Files.createDirectories(parent);
        if(!Files.getFileStore(parent).supportsFileAttributeView("posix"))throw new IllegalStateException("Private snapshot operations require a POSIX filesystem");
        return Files.createTempDirectory(parent,".jianzhang-snapshot-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    }

    private static void writeValue(DataOutputStream out,Column column,ResultSet row,int index) throws Exception {
        boolean present=row.getObject(index)!=null;out.writeBoolean(present);if(!present){if(!column.nullable())throw new IOException("Null required field");return;}
        switch(column.kind()) {
            case INTEGER->out.writeInt(row.getInt(index));
            case LONG->out.writeLong(row.getLong(index));
            case BOOLEAN->out.writeBoolean(row.getBoolean(index));
            case TEXT->bytes(out,row.getString(index).getBytes(StandardCharsets.UTF_8),column.maxBytes());
            case BYTES->bytes(out,row.getBytes(index),column.maxBytes());
            case DATE->bytes(out,row.getObject(index,LocalDate.class).toString().getBytes(StandardCharsets.UTF_8),64);
            case INSTANT->bytes(out,DatabaseTime.instant(row,index).toString().getBytes(StandardCharsets.UTF_8),64);
        }
    }
    private static void bytes(DataOutputStream out,byte[] value,int maximum)throws IOException {
        if(value.length>maximum)throw new IOException("Snapshot field exceeds schema limit");out.writeInt(value.length);out.write(value);
    }
    private static Object readValue(DataInputStream in,Column column)throws IOException {
        int present=in.readUnsignedByte();if(present==0){if(!column.nullable())throw new IOException("Null required field");return null;}if(present!=1)throw new IOException("Invalid null marker");
        try {
            return switch(column.kind()) {
                case INTEGER->in.readInt();case LONG->in.readLong();
                case BOOLEAN->{int value=in.readUnsignedByte();if(value>1)throw new IOException("Invalid boolean");yield value==1;}
                case BYTES->readBytes(in,column.maxBytes());
                case TEXT->decode(readBytes(in,column.maxBytes()));
                case DATE->{LocalDate date=LocalDate.parse(decode(readBytes(in,64)));if(date.getYear()<1||date.getYear()>9999)throw new IOException("Invalid date");yield date;}
                case INSTANT->Instant.parse(decode(readBytes(in,64)));
            };
        } catch(java.time.DateTimeException error) {throw new IOException("Invalid snapshot timestamp",error);}
    }
    private static byte[] readBytes(DataInputStream in,int maximum)throws IOException {
        int length=in.readInt();if(length<0||length>maximum)throw new IOException("Invalid field length");byte[] bytes=in.readNBytes(length);if(bytes.length!=length)throw new EOFException("Truncated snapshot");return bytes;
    }
    private static String decode(byte[] bytes)throws IOException {return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}

    private static void inspect(Path path,Connection destination)throws Exception {
        try(var zip=new ZipFile(path.toFile())) {
            var entries=Collections.list(zip.entries());
            if(entries.size()!=2||entries.stream().map(ZipEntry::getName).distinct().count()!=2||zip.getEntry("manifest.properties")==null||zip.getEntry("snapshot.bin")==null)throw new IOException("Unexpected snapshot entries");
            Properties manifest=new Properties();
            try(var stream=zip.getInputStream(zip.getEntry("manifest.properties"))) {byte[] bytes=stream.readNBytes(16385);if(bytes.length>16384)throw new IOException("Manifest too large");manifest.load(new ByteArrayInputStream(bytes));}
            if(!FORMAT.equals(manifest.getProperty("format"))||!"1".equals(manifest.getProperty("version"))||!"1".equals(manifest.getProperty("schema")))throw new IOException("Unsupported snapshot format or schema");
            String expected=manifest.getProperty("sha256","");if(!expected.matches("[0-9a-f]{64}"))throw new IOException("Missing snapshot checksum");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            var validation=new Relationships();
            try(var raw=zip.getInputStream(zip.getEntry("snapshot.bin"));var input=new DataInputStream(new DigestInputStream(new LimitedInputStream(raw),digest))) {
                if(!FORMAT.equals(input.readUTF())||input.readInt()!=1||input.readInt()!=TABLES.size())throw new IOException("Invalid snapshot header");
                for(Table table:TABLES) {
                    if(!table.name().equals(input.readUTF())||input.readInt()!=table.columns().size())throw new IOException("Unexpected snapshot table");
                    for(Column column:table.columns())if(!column.name().equals(input.readUTF())||!column.kind().name().equals(input.readUTF()))throw new IOException("Unexpected snapshot columns");
                    long count=input.readLong();if(count<0||count>MAX_ROWS||!Long.toString(count).equals(manifest.getProperty("rows."+table.name())))throw new IOException("Invalid snapshot row count");
                    Set<Object> keys=new HashSet<>();Set<List<Object>> submissions=new HashSet<>();
                    try(PreparedStatement statement=destination==null||table.name().equals("submission_lock")?null:destination.prepareStatement(table.insert())) {
                        for(long n=0;n<count;n++) {
                            Map<String,Object> values=new LinkedHashMap<>();for(Column column:table.columns())values.put(column.name(),readValue(input,column));
                            if(!keys.add(values.values().iterator().next()))throw new IOException("Duplicate snapshot primary key");
                            if(values.containsKey("submission_key")&&!submissions.add(List.of(values.get("owner"),values.get("submission_key"))))throw new IOException("Duplicate submission key");
                            validation.check(table,values);
                            if(statement!=null) {
                                int index=1;for(Column column:table.columns()) {Object value=values.get(column.name());if(value instanceof Instant instant)statement.setObject(index,destination.getMetaData().getDatabaseProductName().equals("MySQL")?LocalDateTime.ofInstant(instant,ZoneOffset.UTC):instant.atOffset(ZoneOffset.UTC));else statement.setObject(index,value);index++;}statement.executeUpdate();
                            }
                        }
                    }
                    if(table.name().equals("submission_lock")&&count!=1)throw new IOException("Invalid submission lock");
                }
                if(input.read()!=-1)throw new IOException("Trailing snapshot data");
            }
            if(!MessageDigest.isEqual(HexFormat.of().parseHex(expected),digest.digest()))throw new IOException("Snapshot checksum mismatch");
        }
    }
    private static final class LimitedInputStream extends FilterInputStream {
        private long bytes;
        LimitedInputStream(InputStream in){super(in);}
        private void count(long n)throws IOException{bytes+=n;if(bytes>MAX_BYTES)throw new IOException("Snapshot exceeds 20 GiB restore limit");}
        @Override public int read()throws IOException{int value=in.read();if(value!=-1)count(1);return value;}
        @Override public int read(byte[] buffer,int offset,int length)throws IOException{int size=in.read(buffer,offset,length);if(size>0)count(size);return size;}
    }
    private static final class Relationships {
        final Map<Object,Object> stages=new HashMap<>(),entries=new HashMap<>();final Map<Object,Integer> photos=new HashMap<>();
        void check(Table table,Map<String,Object> row)throws IOException {
            if(row.get("version") instanceof Long version&&version<0)throw new IOException("Negative snapshot version");
            switch(table.name()) {
                case "stages"->stages.put(row.get("id"),row.get("owner"));
                case "entries"->{if(row.get("stage_id")!=null&&!Objects.equals(stages.get(row.get("stage_id")),row.get("owner")))throw new IOException("Invalid stage owner");entries.put(row.get("id"),row.get("owner"));}
                case "reflections"->{Object stage=row.get("stage_id"),entry=row.get("entry_id");if((stage==null)==(entry==null)||!Objects.equals((stage!=null?stages:entries).get(stage!=null?stage:entry),row.get("owner")))throw new IOException("Invalid reflection target");}
                case "photos"->{if(!entries.containsKey(row.get("entry_id"))||!Set.of("image/png","image/jpeg").contains(row.get("content_type"))||photos.merge(row.get("entry_id"),1,Integer::sum)>6)throw new IOException("Invalid photo relation");}
                case "submission_lock"->{if(!Integer.valueOf(1).equals(row.get("id")))throw new IOException("Invalid submission lock");}
                default->{}
            }
        }
    }
}
