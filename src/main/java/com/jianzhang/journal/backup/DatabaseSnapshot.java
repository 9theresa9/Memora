package com.jianzhang.journal.backup;

import com.jianzhang.journal.draft.DraftPayload;
import com.jianzhang.journal.media.adapter.storage.DiskPhotoStorage;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.application.PhotoTypes;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.security.SecurityEvents;
import com.jianzhang.journal.shared.ArchiveProblem;
import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import static com.jianzhang.journal.backup.SnapshotSchema.*;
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
public final class DatabaseSnapshot {
    private static final String FORMAT="jianzhang-database-snapshot";
    private static final long MAX_BYTES=20L*1024*1024*1024;
    private static final long MAX_ROWS=1_000_000;
    private final JdbcTemplate db;
    private final PhotoStorage storage;
    public DatabaseSnapshot(JdbcTemplate db) { this(db,DiskPhotoStorage.defaults()); }
    public DatabaseSnapshot(JdbcTemplate db,PhotoStorage storage) { this.db=db;this.storage=Objects.requireNonNull(storage); }
    private static Calendar utc() { return Calendar.getInstance(TimeZone.getTimeZone("UTC")); }

    public void write(Path destination) throws Exception {
        Path target=destination.toAbsolutePath().normalize();
        if(!target.toString().endsWith(".zip")||Files.exists(target,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Backup must be a new .zip path; existing files are never overwritten");
        Path directory=privateDirectory(target.getParent());
        Path temporary=Files.createTempFile(directory,"snapshot-",".zip",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            try(Connection connection=Objects.requireNonNull(db.getDataSource()).getConnection()) {
                connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                connection.setReadOnly(true);connection.setAutoCommit(false);
                int version=databaseVersion(connection);List<Table> tables=tables(version);
                try(var zip=new ZipOutputStream(Files.newOutputStream(temporary))) {
                    Properties manifest=new Properties();manifest.setProperty("format",FORMAT);manifest.setProperty("version",Integer.toString(version));manifest.setProperty("schema",Integer.toString(version));
                    manifest.setProperty("createdAt",Instant.now().toString());manifest.setProperty("database",connection.getMetaData().getDatabaseProductName());
                    MessageDigest digest=MessageDigest.getInstance("SHA-256");
                    zip.putNextEntry(new ZipEntry("snapshot.bin"));
                    var data=new DataOutputStream(new DigestOutputStream(zip,digest));
                    data.writeUTF(FORMAT);data.writeInt(version);data.writeInt(tables.size());
                    for(Table table:tables) {
                        data.writeUTF(table.name());data.writeInt(table.columns().size());
                        for(Column column:table.columns()) { data.writeUTF(column.name());data.writeUTF(column.kind().name()); }
                        long count;try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table.name())) {rows.next();count=rows.getLong(1);}
                        if(count>MAX_ROWS)throw new IOException("Snapshot row limit exceeded");
                        data.writeLong(count);manifest.setProperty("rows."+table.name(),Long.toString(count));
                        try(var statement=connection.prepareStatement(databaseTable(table).select(),ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY)) {
                            statement.setFetchSize(connection.getMetaData().getDatabaseProductName().equals("MySQL")?Integer.MIN_VALUE:100);
                            try(var rows=statement.executeQuery()) {
                                long written=0;while(rows.next()) {
                                    for(int i=0;i<databaseTable(table).columns().size();i++)writeValue(data,table.columns().get(i),rows,i+1);
                                    if(table.name().equals("photo_assets")) {
                                        PhotoStorage.Asset asset=asset(rows);
                                        try {data.writeBoolean(true);bytes(data,storage.read(asset,false),8*1024*1024);data.writeBoolean(true);bytes(data,storage.read(asset,true),8*1024*1024);}
                                        catch(RuntimeException error){throw new IOException("Cannot back up a missing or damaged photo asset",error);}
                                    }
                                    written++;
                                }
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

    /** Complete file authentication/structure verification; does not assert a restore drill or an empty target. */
    public void verify(Path source) throws Exception {
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)||Files.size(source)>MAX_BYTES)
            throw new IllegalArgumentException("Verification requires a regular snapshot file within the 20 GiB limit");
        inspect(source,null);
    }

    public void restore(Path source,boolean dryRun) throws Exception {
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Restore requires a regular snapshot .zip file");
        // Work on a private immutable copy so a changed input cannot bypass validation between passes.
        Path directory=privateDirectory(Path.of(System.getProperty("java.io.tmpdir")));
        Path copy=Files.createTempFile(directory,"restore-",".zip",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            try(var input=Files.newInputStream(source);var output=Files.newOutputStream(copy)) {
                byte[] buffer=new byte[65536];long total=0;int size;
                while((size=input.read(buffer))!=-1) {total+=size;if(total>MAX_BYTES)throw new IOException("Snapshot exceeds 20 GiB restore limit");output.write(buffer,0,size);}
            }
            int sourceVersion=inspect(copy,null); // All structure, row counts, types, relationships and checksum checked before writes.
            try(Connection connection=Objects.requireNonNull(db.getDataSource()).getConnection()) {
                connection.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);connection.setAutoCommit(false);
                try {
                    try(var statement=connection.createStatement();var lock=statement.executeQuery("SELECT id FROM submission_lock WHERE id=1 FOR UPDATE")) {
                        if(!lock.next())throw new IllegalStateException("Target schema is not initialized");
                    }
                    int targetVersion=databaseVersion(connection);
                    if(sourceVersion>targetVersion)throw new IOException("Target schema cannot hold this snapshot version");
                    for(Table table:tables(targetVersion)) {
                        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT COUNT(*) FROM "+table.name())) {
                            rows.next();if(rows.getLong(1)!=(table.name().equals("submission_lock")?1:0))throw new IllegalStateException("Restore requires an empty target database; existing data is never overwritten");
                        }
                    }
                    if(targetVersion>=3) {
                        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT COUNT(*) FROM draft_write_limits")) {
                            rows.next();if(rows.getLong(1)!=0)throw new IllegalStateException("Restore requires an empty target database; existing data is never overwritten");
                        }
                    }
                    if(!storage.isEmpty())throw new IllegalStateException("Restore requires an empty photo asset directory; existing files are never overwritten");
                    RestoreState state=new RestoreState();
                    try {
                        if(!dryRun)inspect(copy,connection,state);
                        connection.commit();
                    } catch(Exception error) {
                        if(state.assetsAttempted)throw new IOException("Restore failed; immutable photo files may remain in "+storage.description()+". Database commit is not confirmed. Keep these files, inspect the database, and use a fresh empty target for a new restore.",error);
                        throw error;
                    }
                } catch(Exception error) {try{connection.rollback();}catch(Exception rollback){error.addSuppressed(rollback);}throw error;}
            }
        } finally {Files.deleteIfExists(copy);Files.deleteIfExists(directory);}
    }

    private static List<Table> tables(int version)throws IOException {
        return switch(version){case 1->V1_TABLES;case 2->V2_TABLES;case 3->V3_TABLES;case 4->TABLES;default->throw new IOException("Unsupported snapshot format or schema");};
    }
    public static int databaseVersion(Connection connection)throws SQLException,IOException {
        Set<String> names=new HashSet<>();
        try(var rows=connection.getMetaData().getTables(connection.getCatalog(),connection.getSchema(),null,null)) {
            while(rows.next())names.add(rows.getString("TABLE_NAME").toLowerCase(Locale.ROOT));
        }
        long present=MEMORY_TABLES.stream().filter(table->names.contains(table.name())).count();
        long safety=SAFETY_TABLES.stream().filter(table->names.contains(table.name())).count();
        boolean photoHints=names.contains("photo_assets");
        for(String table:List.of("photos","fragment_photos"))if(names.contains(table)) {
            Set<String> columns=columnNames(connection,table);
            photoHints|=columns.contains("asset_id")||columns.contains("deleted_at");
        }
        if(photoHints&&(present!=MEMORY_TABLES.size()||safety!=SAFETY_TABLES.size()||!names.contains("draft_write_limits")))throw new IOException("Incomplete photo asset schema; refusing a partial snapshot");
        if(present==0) {
            if(safety>0||names.contains("draft_write_limits"))throw new IOException("Incomplete safety schema; refusing a partial snapshot");
            return 1;
        }
        if(present!=MEMORY_TABLES.size())throw new IOException("Incomplete memory schema; refusing a partial snapshot");
        if(safety==0&&!names.contains("draft_write_limits"))return 2;
        if(safety!=SAFETY_TABLES.size()||!names.contains("draft_write_limits"))throw new IOException("Incomplete safety schema; refusing a partial snapshot");
        boolean disk=names.contains("photo_assets");
        for(String table:List.of("photos","fragment_photos")) {
            Set<String> columns=columnNames(connection,table);
            boolean changed=columns.contains("asset_id")||columns.contains("deleted_at");
            if(changed!=disk||(disk&&(!columns.contains("asset_id")||!columns.contains("deleted_at"))))throw new IOException("Incomplete photo asset schema; refusing a partial snapshot");
        }
        if(disk&&!columnNames(connection,"photo_assets").containsAll(ASSET_METADATA.columns().stream().map(Column::name).toList()))throw new IOException("Incomplete photo asset schema; refusing a partial snapshot");
        return disk?4:3;
    }
    private static Set<String> columnNames(Connection connection,String table)throws SQLException {
        Set<String> result=new HashSet<>();
        try(var statement=connection.prepareStatement("SELECT * FROM "+table+" WHERE 1=0");var rows=statement.executeQuery()) {
            for(int n=1;n<=rows.getMetaData().getColumnCount();n++)result.add(rows.getMetaData().getColumnName(n).toLowerCase(Locale.ROOT));
        }
        return result;
    }
    private static PhotoStorage.Asset asset(ResultSet row)throws SQLException {
        return new PhotoStorage.Asset(row.getString("id"),row.getString("content_type"),row.getLong("byte_length"),row.getString("sha256"),row.getLong("thumbnail_length"),row.getString("thumbnail_sha256"));
    }
    private static PhotoStorage.Asset asset(Map<String,Object> row) {
        return new PhotoStorage.Asset((String)row.get("id"),(String)row.get("content_type"),(Long)row.get("byte_length"),(String)row.get("sha256"),(Long)row.get("thumbnail_length"),(String)row.get("thumbnail_sha256"));
    }
    private static final class RestoreState {boolean assetsAttempted;}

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
                case INSTANT->{
                    Instant value=Instant.parse(decode(readBytes(in,64)));
                    int year=value.atOffset(ZoneOffset.UTC).getYear();
                    if(year<1||year>9999)throw new DateTimeException("Unsupported timestamp year");
                    yield value;
                }
            };
        } catch(java.time.DateTimeException error) {throw new IOException("Invalid snapshot timestamp",error);}
    }
    private static byte[] readBytes(DataInputStream in,int maximum)throws IOException {
        int length=in.readInt();if(length<0||length>maximum)throw new IOException("Invalid field length");byte[] bytes=in.readNBytes(length);if(bytes.length!=length)throw new EOFException("Truncated snapshot");return bytes;
    }
    private static String decode(byte[] bytes)throws IOException {return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}

    private int inspect(Path path,Connection destination)throws Exception {return inspect(path,destination,new RestoreState());}
    private int inspect(Path path,Connection destination,RestoreState state)throws Exception {
        try(var zip=new ZipFile(path.toFile())) {
            var entries=Collections.list(zip.entries());
            if(entries.size()!=2||entries.stream().map(ZipEntry::getName).distinct().count()!=2||zip.getEntry("manifest.properties")==null||zip.getEntry("snapshot.bin")==null)throw new IOException("Unexpected snapshot entries");
            Properties manifest=new Properties();
            try(var stream=zip.getInputStream(zip.getEntry("manifest.properties"))) {byte[] bytes=stream.readNBytes(16385);if(bytes.length>16384)throw new IOException("Manifest too large");manifest.load(new ByteArrayInputStream(bytes));}
            String declaredVersion=manifest.getProperty("version");
            if(!FORMAT.equals(manifest.getProperty("format"))||!Set.of("1","2","3","4").contains(Objects.toString(declaredVersion,""))||!declaredVersion.equals(manifest.getProperty("schema")))throw new IOException("Unsupported snapshot format or schema");
            int version=Integer.parseInt(declaredVersion);List<Table> tables=tables(version);
            if(destination!=null&&databaseVersion(destination)<version)throw new IOException("Target schema cannot hold this snapshot version");
            String expected=manifest.getProperty("sha256","");if(!expected.matches("[0-9a-f]{64}"))throw new IOException("Missing snapshot checksum");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            var validation=new Relationships(version);
            try(var raw=zip.getInputStream(zip.getEntry("snapshot.bin"));var input=new DataInputStream(new DigestInputStream(new LimitedInputStream(raw),digest))) {
                if(!FORMAT.equals(input.readUTF())||input.readInt()!=version||input.readInt()!=tables.size())throw new IOException("Invalid snapshot header");
                for(Table table:tables) {
                    if(!table.name().equals(input.readUTF())||input.readInt()!=table.columns().size())throw new IOException("Unexpected snapshot table");
                    for(Column column:table.columns())if(!column.name().equals(input.readUTF())||!column.kind().name().equals(input.readUTF()))throw new IOException("Unexpected snapshot columns");
                    long count=input.readLong();if(count<0||count>MAX_ROWS||!Long.toString(count).equals(manifest.getProperty("rows."+table.name())))throw new IOException("Invalid snapshot row count");
                    Set<Object> keys=new HashSet<>();Set<List<Object>> submissions=new HashSet<>();
                    try(PreparedStatement statement=destination==null||table.name().equals("submission_lock")?null:destination.prepareStatement(databaseTable(table).insert())) {
                        for(long n=0;n<count;n++) {
                            Map<String,Object> values=new LinkedHashMap<>();for(Column column:table.columns())values.put(column.name(),readValue(input,column));
                            if(!keys.add(values.values().iterator().next()))throw new IOException("Duplicate snapshot primary key");
                            if(!table.name().equals("server_drafts")&&values.containsKey("submission_key")&&!submissions.add(List.of(values.get("owner"),values.get("submission_key"))))throw new IOException("Duplicate submission key");
                            validation.check(table,values);
                            if(statement!=null) {
                                if(table.name().equals("photo_assets")) {
                                    state.assetsAttempted=true;
                                    storage.restore(asset(values),(byte[])values.get("original_data"),(byte[])values.get("thumbnail_data"));
                                }
                                int index=1;for(Column column:databaseTable(table).columns()) {Object value=values.get(column.name());if(value instanceof Instant instant)statement.setObject(index,destination.getMetaData().getDatabaseProductName().equals("MySQL")?LocalDateTime.ofInstant(instant,ZoneOffset.UTC):instant.atOffset(ZoneOffset.UTC));else statement.setObject(index,value);index++;}statement.executeUpdate();
                            }
                        }
                    }
                    if(table.name().equals("submission_lock")&&count!=1)throw new IOException("Invalid submission lock");
                }
                validation.finish();
                if(input.read()!=-1)throw new IOException("Trailing snapshot data");
            }
            if(!MessageDigest.isEqual(HexFormat.of().parseHex(expected),digest.digest()))throw new IOException("Snapshot checksum mismatch");
            return version;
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
        private static final PhotoSanitizer IMAGES=new PhotoSanitizer();
        final Set<Object> users=new HashSet<>();
        final Map<Object,Object> stages=new HashMap<>(),entries=new HashMap<>(),fragments=new HashMap<>(),topics=new HashMap<>();
        final Map<Object,Integer> photos=new HashMap<>(),fragmentPhotos=new HashMap<>();
        final Set<List<Object>> conversions=new HashSet<>(),conversionTargets=new HashSet<>(),topicReferences=new HashSet<>();
        final Map<Object,Set<Integer>> topicPositions=new HashMap<>();
        final Set<Object> draftIds=new HashSet<>();
        final Map<Object,Integer> activeDraftCounts=new HashMap<>();
        final Instant inspectedAt=Instant.now();
        final int version;
        final Map<Object,PhotoStorage.Asset> assets=new HashMap<>();
        final Map<Object,Object> assetOwners=new HashMap<>();
        Relationships(int version){this.version=version;}

        void finish()throws IOException {
            for(Set<Integer> positions:topicPositions.values())
                for(int index=0;index<positions.size();index++)
                    if(!positions.contains(index))throw new IOException("Non-contiguous topic ordering");
        }
        void check(Table table,Map<String,Object> row)throws IOException {
            if(row.get("version") instanceof Long version&&version<0)throw new IOException("Negative snapshot version");
            if(Set.of("fragments","fragment_photos","topics","topic_entries").contains(table.name())) {
                uuid(row.get("id"));
                if(row.containsKey("submission_key"))uuid(row.get("submission_key"));
                if(row.containsKey("owner")&&!users.contains(row.get("owner")))throw new IOException("Unknown memory owner");
            }
            if(SAFETY_TABLES.stream().anyMatch(t->t.name().equals(table.name()))) {
                uuid(row.get("id"));
                if(!users.contains(row.get("owner")))throw new IOException("Unknown safety record owner");
            }
            switch(table.name()) {
                case "users"->users.add(row.get("username"));
                case "stages"->{if(version>=4&&!users.contains(row.get("owner")))throw new IOException("Unknown stage owner");stages.put(row.get("id"),row.get("owner"));}
                case "entries"->{if(version>=4&&!users.contains(row.get("owner")))throw new IOException("Unknown entry owner");if(row.get("stage_id")!=null&&!Objects.equals(stages.get(row.get("stage_id")),row.get("owner")))throw new IOException("Invalid stage owner");entries.put(row.get("id"),row.get("owner"));}
                case "reflections"->{Object stage=row.get("stage_id"),entry=row.get("entry_id");if((stage==null)==(entry==null)||!Objects.equals((stage!=null?stages:entries).get(stage!=null?stage:entry),row.get("owner")))throw new IOException("Invalid reflection target");}
                case "photo_assets"->{
                    uuid(row.get("id"));PhotoStorage.Asset asset=asset(row);
                    if(!PhotoTypes.supported(asset.contentType()))throw new IOException("Invalid asset content type");
                    validateAssetBytes((byte[])row.get("original_data"),asset.byteLength(),asset.sha256());
                    validateAssetBytes((byte[])row.get("thumbnail_data"),asset.thumbnailLength(),asset.thumbnailSha256());
                    validateImage((byte[])row.get("original_data"),asset.contentType());
                    validateImage((byte[])row.get("thumbnail_data"),PhotoTypes.thumbnail(asset.contentType()));
                    assets.put(asset.id(),asset);
                }
                case "photos"->photo(row,"entry_id",entries,photos);
                case "submission_lock"->{if(!Integer.valueOf(1).equals(row.get("id")))throw new IOException("Invalid submission lock");}
                case "fragments"->{
                    textLength(row,"body",10000,true);fragmentDate(row);
                    Object target=row.get("converted_entry_id"),key=row.get("conversion_key"),owner=row.get("owner");
                    if((target==null)!=(key==null))throw new IOException("Unpaired fragment conversion linkage");
                    if(target!=null) {
                        uuid(key);
                        if(!Objects.equals(entries.get(target),owner))throw new IOException("Invalid fragment conversion owner");
                        if(!conversions.add(List.of(owner,key))||!conversionTargets.add(List.of(owner,target)))throw new IOException("Duplicate fragment conversion linkage");
                    }
                    fragments.put(row.get("id"),owner);
                }
                case "fragment_photos"->photo(row,"fragment_id",fragments,fragmentPhotos);
                case "topics"->{textLength(row,"title",120,true);textLength(row,"description",10000,false);topics.put(row.get("id"),row.get("owner"));}
                case "topic_entries"->{
                    Object topic=row.get("topic_id"),entry=row.get("entry_id"),owner=row.get("owner");
                    if(!Objects.equals(topics.get(topic),owner)||!Objects.equals(entries.get(entry),owner))throw new IOException("Invalid topic entry owner");
                    int position=(Integer)row.get("position_index");
                    Set<Integer> positions=topicPositions.computeIfAbsent(topic,unused->new HashSet<>());
                    if(position<0||position>=200||!positions.add(position)||positions.size()>200||!topicReferences.add(List.of(topic,entry)))throw new IOException("Invalid topic ordering or duplicate reference");
                }
                case "security_events"->{
                    try {SecurityEvents.Type.valueOf((String)row.get("event_type"));SecurityEvents.Result.valueOf((String)row.get("result"));}
                    catch(IllegalArgumentException invalid){throw new IOException("Invalid security event metadata",invalid);}
                }
                case "export_generations"->{if((Long)row.get("byte_count")<0)throw new IOException("Invalid export byte count");}
                case "draft_tombstones"->{if(draftIds.contains(row.get("id")))throw new IOException("Draft cannot be active and discarded");}
                case "server_drafts"->draft(row);
                default->{}
            }
        }
        private void photo(Map<String,Object> row,String parent,Map<Object,Object> parents,Map<Object,Integer> counts)throws IOException {
            if(!parents.containsKey(row.get(parent))||!PhotoTypes.supported((String)row.get("content_type")))throw new IOException("Invalid photo relation");
            if(row.get("deleted_at")==null&&counts.merge(row.get(parent),1,Integer::sum)>6)throw new IOException("Too many active photos");
            Object reference=row.get("asset_id");byte[] blob=(byte[])row.get("image_data");
            if(PhotoTypes.heif((String)row.get("content_type"))&&(version<4||reference==null||blob!=null))throw new IOException("HEIF photos require immutable assets");
            if(version>=4) {
                if(reference==null&&blob==null)throw new IOException("Photo has no byte source");
                if(reference!=null) {
                    PhotoStorage.Asset asset=assets.get(reference);Object owner=parents.get(row.get(parent));
                    if(asset==null||!asset.contentType().equals(row.get("content_type")))throw new IOException("Unknown or mismatched photo asset");
                    // Offline migration keeps the old BLOB for a verified rollback path.
                    if(blob!=null)validateAssetBytes(blob,asset.byteLength(),asset.sha256());
                    Object prior=assetOwners.putIfAbsent(reference,owner);
                    if(prior!=null&&!prior.equals(owner))throw new IOException("Photo asset cannot be shared across owners");
                }
            }
            if(blob!=null&&blob.length==0&&(version>=4||parent.equals("fragment_id")))throw new IOException("Empty photo bytes");
        }
        private static void validateImage(byte[] bytes,String contentType)throws IOException {
            try {if(!contentType.equals(IMAGES.prepareThumbnail(bytes).originalContentType()))throw new IOException("Photo image type disagrees with asset metadata");}
            catch(ArchiveProblem invalid){throw new IOException("Invalid photo asset image",invalid);}
        }
        private static void validateAssetBytes(byte[] bytes,long length,String expected)throws IOException {
            if(length<1||length>8*1024*1024||bytes.length!=length||!expected.matches("[0-9a-f]{64}"))throw new IOException("Invalid photo asset length or checksum");
            try {if(!MessageDigest.isEqual(HexFormat.of().parseHex(expected),MessageDigest.getInstance("SHA-256").digest(bytes)))throw new IOException("Photo asset checksum mismatch");}
            catch(java.security.NoSuchAlgorithmException error){throw new IOException(error);}
        }
        private void draft(Map<String,Object> row)throws IOException {
            if((Long)row.get("revision")<1)throw new IOException("Invalid draft revision");
            String kind=(String)row.get("kind"),target=(String)row.get("target_id"),owner=(String)row.get("owner");
            tools.jackson.databind.JsonNode payload;
            try {payload=DraftPayload.validateStored(kind,target,(Long)row.get("target_version"),(String)row.get("submission_key"),(String)row.get("payload_json"));}
            catch(IllegalArgumentException invalid){throw new IOException("Invalid draft payload",invalid);}
            Instant created=(Instant)row.get("created_at"),updated=(Instant)row.get("updated_at"),expires=(Instant)row.get("expires_at");
            if(updated.isBefore(created)||!expires.equals(updated.plus(Duration.ofDays(7))))throw new IOException("Invalid draft retention timestamps");
            if(expires.isAfter(inspectedAt)&&activeDraftCounts.merge(owner,1,Integer::sum)>50)throw new IOException("Too many active drafts");
            Map<Object,Object> targets=switch(kind){case "entry"->entries;case "fragment"->fragments;case "topic"->topics;case "recall"->Map.of();default->throw new IOException("Invalid draft kind");};
            reference(targets,target,owner);draftReferences(payload.path("form"),owner);
            if(!payload.path("attempt").isNull())draftReferences(payload.path("attempt").path("form"),owner);
            draftIds.add(row.get("id"));
        }
        private void draftReferences(tools.jackson.databind.JsonNode form,String owner)throws IOException {
            for(var row:form.path("rows"))draftReferences(row,owner);
            var stage=form.get("stageId");if(stage!=null&&!stage.isNull()&&!stage.asString().isEmpty())reference(stages,stage.asString(),owner);
            var refs=form.get("entryIds");if(refs!=null)for(var entry:refs)reference(entries,entry.asString(),owner);
        }
        private static void reference(Map<Object,Object> targets,Object id,String owner)throws IOException {
            // Missing targets can be legitimate stale drafts; a currently foreign target never is.
            if(id!=null&&targets.containsKey(id)&&!Objects.equals(targets.get(id),owner))throw new IOException("Invalid draft reference owner");
        }
        private static void uuid(Object value)throws IOException {
            if(!(value instanceof String text))throw new IOException("Invalid memory identifier or submission key");
            try {if(!UUID.fromString(text).toString().equals(text))throw new IllegalArgumentException();}
            catch(IllegalArgumentException error){throw new IOException("Invalid memory identifier or submission key",error);}
        }
        private static void textLength(Map<String,Object> row,String field,int maximum,boolean required)throws IOException {
            String text=(String)row.get(field);
            if(text.length()>maximum||(required&&text.isBlank()))throw new IOException("Invalid memory text length");
        }
        private static void fragmentDate(Map<String,Object> row)throws IOException {
            String precision=(String)row.get("date_precision");LocalDate date=(LocalDate)row.get("occurred_on");
            if(!Set.of("DAY","MONTH","YEAR","UNKNOWN").contains(precision)||("UNKNOWN".equals(precision)!=(date==null)))throw new IOException("Invalid fragment date precision");
            if(date!=null&&(("MONTH".equals(precision)&&date.getDayOfMonth()!=1)||("YEAR".equals(precision)&&date.getDayOfYear()!=1)))throw new IOException("Unnormalized fragment date");
        }
    }
}
