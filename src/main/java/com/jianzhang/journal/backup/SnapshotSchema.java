package com.jianzhang.journal.backup;

import com.jianzhang.journal.draft.DraftPayload;

import java.util.List;

/** Fixed, versioned application schema. Archive contents never supply executable SQL. */
final class SnapshotSchema {
    private SnapshotSchema() {}
    enum Kind { TEXT, INTEGER, LONG, BOOLEAN, DATE, INSTANT, BYTES }
    record Column(String name, Kind kind, boolean nullable, int maxBytes) {}
    record Table(String name, List<Column> columns) {
        String names() { return String.join(",",columns.stream().map(Column::name).toList()); }
        String select() { return "SELECT "+names()+" FROM "+name+" ORDER BY "+columns.getFirst().name(); }
        String insert() { return "INSERT INTO "+name+"("+names()+") VALUES("+String.join(",", java.util.Collections.nCopies(columns.size(),"?"))+")"; }
    }
    static Column text(String name,int bytes) { return new Column(name,Kind.TEXT,false,bytes); }
    static Column nullableText(String name,int bytes) { return new Column(name,Kind.TEXT,true,bytes); }
    static Column col(String name,Kind kind,boolean nullable) { return new Column(name,kind,nullable,64); }
    // Immutable layout of snapshots emitted before memory features. Never append columns here.
    static final List<Table> V1_TABLES=List.of(
        new Table("users",List.of(text("username",320),text("password_hash",400),col("created_at",Kind.INSTANT,false))),
        new Table("stages",List.of(text("id",144),text("owner",320),text("title",320),text("summary",40000),col("start_year",Kind.INTEGER,true),col("end_year",Kind.INTEGER,true),col("ongoing",Kind.BOOLEAN,false),col("version",Kind.LONG,false),text("submission_key",144),col("created_at",Kind.INSTANT,false))),
        new Table("entries",List.of(text("id",144),text("owner",320),nullableText("stage_id",144),text("title",480),text("body",400000),text("feelings",120000),col("occurred_on",Kind.DATE,true),text("date_precision",40),text("category",80),text("mood",240),text("place",640),text("tags",1200),col("highlight",Kind.BOOLEAN,false),col("version",Kind.LONG,false),text("submission_key",144),col("deleted_at",Kind.INSTANT,true),col("created_at",Kind.INSTANT,false),col("updated_at",Kind.INSTANT,false))),
        new Table("reflections",List.of(text("id",144),text("owner",320),nullableText("stage_id",144),nullableText("entry_id",144),text("body",200000),text("submission_key",144),col("created_at",Kind.INSTANT,false))),
        new Table("photos",List.of(text("id",144),text("entry_id",144),text("content_type",120),new Column("image_data",Kind.BYTES,false,8*1024*1024),col("created_at",Kind.INSTANT,false))),
        new Table("submission_lock",List.of(col("id",Kind.INTEGER,false)))
    );
    static final List<Table> MEMORY_TABLES=List.of(
        new Table("fragments",List.of(text("id",144),text("owner",320),text("body",40000),col("occurred_on",Kind.DATE,true),text("date_precision",40),col("version",Kind.LONG,false),text("submission_key",144),nullableText("converted_entry_id",144),nullableText("conversion_key",144),col("deleted_at",Kind.INSTANT,true),col("created_at",Kind.INSTANT,false),col("updated_at",Kind.INSTANT,false))),
        new Table("fragment_photos",List.of(text("id",144),text("fragment_id",144),text("content_type",120),new Column("image_data",Kind.BYTES,false,8*1024*1024),col("created_at",Kind.INSTANT,false))),
        new Table("topics",List.of(text("id",144),text("owner",320),text("title",480),text("description",40000),col("version",Kind.LONG,false),text("submission_key",144),col("created_at",Kind.INSTANT,false),col("updated_at",Kind.INSTANT,false))),
        new Table("topic_entries",List.of(text("id",144),text("owner",320),text("topic_id",144),text("entry_id",144),col("position_index",Kind.INTEGER,false)))
    );
    // Immutable layout of v2 snapshots, before safety and recovery metadata.
    static final List<Table> V2_TABLES=java.util.stream.Stream.concat(V1_TABLES.stream(),MEMORY_TABLES.stream()).toList();
    static final List<Table> SAFETY_TABLES=List.of(
        new Table("security_events",List.of(text("id",144),text("owner",320),text("event_type",128),text("result",40),col("occurred_at",Kind.INSTANT,false))),
        new Table("server_drafts",List.of(text("id",144),text("owner",320),text("kind",40),nullableText("target_id",144),col("target_version",Kind.LONG,true),text("submission_key",144),col("revision",Kind.LONG,false),text("payload_json",DraftPayload.MAX_BYTES),col("created_at",Kind.INSTANT,false),col("updated_at",Kind.INSTANT,false),col("expires_at",Kind.INSTANT,false))),
        new Table("draft_tombstones",List.of(text("id",144),text("owner",320),col("expires_at",Kind.INSTANT,false))),
        new Table("export_generations",List.of(text("id",144),text("owner",320),col("generated_at",Kind.INSTANT,false),col("byte_count",Kind.LONG,false)))
    );
    // Live sessions, cookies, CSRF values and draft_write_limits are deliberately excluded.
    static final List<Table> V3_TABLES=java.util.stream.Stream.concat(V2_TABLES.stream(),SAFETY_TABLES.stream()).toList();
    static final Table ASSET_METADATA=new Table("photo_assets",List.of(text("id",144),text("content_type",120),col("byte_length",Kind.LONG,false),text("sha256",64),col("thumbnail_length",Kind.LONG,false),text("thumbnail_sha256",64),col("created_at",Kind.INSTANT,false)));
    // These final two fields exist only in the portable format, never in executable SQL.
    static final Table ASSET_ARCHIVE=new Table("photo_assets",java.util.stream.Stream.concat(ASSET_METADATA.columns().stream(),java.util.stream.Stream.of(new Column("original_data",Kind.BYTES,false,8*1024*1024),new Column("thumbnail_data",Kind.BYTES,false,8*1024*1024))).toList());
    static final List<Table> TABLES=latest();
    private static List<Table> latest() {
        var result=new java.util.ArrayList<Table>();
        for(Table table:V3_TABLES) {
            if(table.name().equals("photos"))result.add(ASSET_ARCHIVE);
            if(table.name().equals("photos")||table.name().equals("fragment_photos")) {
                var columns=new java.util.ArrayList<Column>();
                for(Column column:table.columns())columns.add(column.name().equals("image_data")?new Column(column.name(),Kind.BYTES,true,column.maxBytes()):column);
                columns.add(nullableText("asset_id",144));columns.add(col("deleted_at",Kind.INSTANT,true));
                result.add(new Table(table.name(),List.copyOf(columns)));
            } else result.add(table);
        }
        return List.copyOf(result);
    }
    static Table databaseTable(Table table){return table.name().equals("photo_assets")?ASSET_METADATA:table;}
}
