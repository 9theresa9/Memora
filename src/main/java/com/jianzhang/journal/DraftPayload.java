package com.jianzhang.journal;

import java.nio.charset.StandardCharsets;
import java.util.*;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Strict textual draft boundary shared by HTTP, durable reads, and trusted snapshot validation. */
public final class DraftPayload {
    public static final int MAX_BYTES=1_200_000;
    private static final JsonMapper JSON=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final Set<String> ENVELOPE=Set.of("kind","revision","targetId","targetVersion","submissionKey","form","attempt");
    private static final Set<String> ATTEMPT=Set.of("submissionKey","targetId","targetVersion","form","uncertain","hadFiles");
    private static final Map<String,Integer> ENTRY=Map.ofEntries(Map.entry("stageId",36),Map.entry("title",120),Map.entry("body",100000),
        Map.entry("feelings",30000),Map.entry("occurredOn",10),Map.entry("precision",10),Map.entry("category",20),Map.entry("mood",60),
        Map.entry("place",160),Map.entry("tags",300),Map.entry("date",10));
    private static final Map<String,Integer> FRAGMENT=Map.of("body",10000,"occurredOn",10,"precision",10,"date",10);
    private static final Map<String,Integer> TOPIC=Map.of("title",120,"description",10000);
    private DraftPayload() {}

    public record Save(String kind,long revision,String targetId,Long targetVersion,String submissionKey,JsonNode form,JsonNode attempt,String json) {}

    static Save parse(byte[] bytes) {
        JsonNode root=read(bytes);object(root,ENVELOPE);
        String kind=text(root.get("kind"),10,false);kind(kind);
        long revision=integer(root.get("revision"));
        String target=nullableUuid(root.get("targetId"));Long targetVersion=nullableInteger(root.get("targetVersion"));
        String key=uuid(text(root.get("submissionKey"),36,false));identity(target,targetVersion);
        ObjectNode payload=payload(kind,target,targetVersion,key,root.get("form"),root.get("attempt"));
        return new Save(kind,revision,target,targetVersion,key,payload.get("form"),payload.get("attempt"),JSON.writeValueAsString(payload));
    }

    static long revision(byte[] bytes) { JsonNode root=read(bytes);object(root,Set.of("revision"));return integer(root.get("revision")); }

    /** Throws IllegalArgumentException; no SQL, owner lookup, normalization, or credential material is involved. */
    public static void validateStored(String kind,String targetId,Long targetVersion,String submissionKey,String payloadJson) {
        stored(kind,targetId,targetVersion,submissionKey,payloadJson);
    }
    static JsonNode stored(String kind,String targetId,Long targetVersion,String submissionKey,String payloadJson) {
        kind(kind);if(targetId!=null)uuid(targetId);identity(targetId,targetVersion);uuid(submissionKey);
        if(payloadJson==null)throw invalid();
        JsonNode root=read(payloadJson.getBytes(StandardCharsets.UTF_8));object(root,Set.of("form","attempt"));
        return payload(kind,targetId,targetVersion,submissionKey,root.get("form"),root.get("attempt"));
    }
    static JsonNode read(byte[] bytes) {
        if(bytes.length>MAX_BYTES)throw invalid();
        try{return JSON.readTree(bytes);}catch(RuntimeException e){throw invalid();}
    }
    private static ObjectNode payload(String kind,String target,Long version,String key,JsonNode form,JsonNode attempt) {
        if(kind.equals("recall")&&(target!=null||!absent(attempt)))throw invalid();
        ObjectNode result=JSON.createObjectNode();result.set("form",form(kind,form));
        if(absent(attempt))result.putNull("attempt");
        else {
            object(attempt,ATTEMPT);
            String attemptedKey=uuid(text(attempt.get("submissionKey"),36,false));
            String attemptedTarget=nullableUuid(attempt.get("targetId"));Long attemptedVersion=nullableInteger(attempt.get("targetVersion"));
            identity(attemptedTarget,attemptedVersion);
            if(!Objects.equals(key,attemptedKey)||!Objects.equals(target,attemptedTarget)||!Objects.equals(version,attemptedVersion))throw invalid();
            ObjectNode clean=JSON.createObjectNode();clean.put("submissionKey",attemptedKey);
            if(target==null)clean.putNull("targetId");else clean.put("targetId",target);
            if(version==null)clean.putNull("targetVersion");else clean.put("targetVersion",version);
            clean.set("form",form(kind,attempt.get("form")));
            clean.put("uncertain",bool(attempt.get("uncertain")));clean.put("hadFiles",bool(attempt.get("hadFiles")));
            result.set("attempt",clean);
        }
        if(JSON.writeValueAsBytes(result).length>MAX_BYTES)throw invalid();
        return result;
    }
    private static final Set<String> ROW=Set.of("body","original","speaker","date","title","stageId","selected");
    private static ObjectNode recall(JsonNode form) {
        object(form,Set.of("text","answer","question","rows"));
        text(form.get("text"),1000000,false);
        text(form.get("answer"),1000000,false);
        if(integer(form.get("question"))>Integer.MAX_VALUE)throw invalid();
        JsonNode rows=form.path("rows");
        if(!rows.isArray()||rows.size()>2000)throw invalid();
        for(JsonNode row:rows){
            object(row,ROW);
            text(row.get("body"),10000,false);
            text(row.get("original"),20000,false);
            text(row.get("speaker"),48,false);
            text(row.get("date"),10,false);
            text(row.get("title"),120,false);
            if(!row.has("stageId"))throw invalid();
            nullableUuid(row.get("stageId"));
            bool(row.get("selected"));
        }
        return (ObjectNode)form;
    }

    private static ObjectNode form(String kind,JsonNode form) {
        if(kind.equals("recall"))return recall(form);
        Map<String,Integer> fields=switch(kind){case "entry"->ENTRY;case "fragment"->FRAGMENT;case "topic"->TOPIC;default->throw invalid();};
        Set<String> allowed=new HashSet<>(fields.keySet());if(kind.equals("entry"))allowed.add("highlight");if(kind.equals("topic"))allowed.add("entryIds");
        object(form,allowed);ObjectNode clean=JSON.createObjectNode();
        form.properties().stream().sorted(Map.Entry.comparingByKey()).forEach(field->{
            String name=field.getKey();JsonNode value=field.getValue();
            if(name.equals("highlight")){clean.put(name,bool(value));return;}
            if(name.equals("entryIds")) {
                if(!value.isArray()||value.size()>200)throw invalid();Set<String> unique=new HashSet<>();
                for(JsonNode id:value)if(!unique.add(uuid(text(id,36,false))))throw invalid();
                clean.set(name,value.deepCopy());return;
            }
            boolean nullable=name.equals("occurredOn")||name.equals("stageId");
            String content=text(value,fields.get(name),nullable);
            if(name.equals("stageId")&&content!=null&&!content.isEmpty())uuid(content);
            if(content==null)clean.putNull(name);else clean.put(name,content);
        });return clean;
    }
    static String uuid(String value) {
        try{if(value==null||!UUID.fromString(value).toString().equals(value))throw invalid();return value;}
        catch(RuntimeException e){throw invalid();}
    }
    static void kind(String value){if(value==null||!Set.of("entry","fragment","topic","recall").contains(value))throw invalid();}
    private static void identity(String id,Long version){if((id==null)!=(version==null)||(version!=null&&version<0))throw invalid();}
    private static String nullableUuid(JsonNode value){return absent(value)?null:uuid(text(value,36,false));}
    private static Long nullableInteger(JsonNode value){return absent(value)?null:integer(value);}
    private static boolean absent(JsonNode value){return value==null||value.isNull();}
    private static String text(JsonNode value,int maximum,boolean nullable) {
        if(absent(value)){if(nullable)return null;throw invalid();}
        if(!value.isString()||value.asString().length()>maximum)throw invalid();return value.asString();
    }
    private static boolean bool(JsonNode value){if(value==null||!value.isBoolean())throw invalid();return value.booleanValue();}
    private static long integer(JsonNode value){if(value==null||!value.isIntegralNumber()||!value.canConvertToLong()||value.longValue()<0)throw invalid();return value.longValue();}
    private static void object(JsonNode value,Set<String> fields){if(value==null||!value.isObject()||value.properties().stream().anyMatch(e->!fields.contains(e.getKey())))throw invalid();}
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("Invalid typed draft payload");}
}
