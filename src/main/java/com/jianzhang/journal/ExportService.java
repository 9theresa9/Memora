package com.jianzhang.journal;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.zip.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ExportService {
    private final JdbcTemplate db;private final JsonMapper json=new JsonMapper();
    public ExportService(JdbcTemplate db){this.db=db;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public void write(String owner,OutputStream output)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(output,StandardCharsets.UTF_8)){
            put(zip,"manifest.json",json.writeValueAsBytes(Map.of("format","jianzhang-life-archive","version",2,"exportedAt",Instant.now().toString(),"includesTrash",true,"description","Private content export; excludes account credentials. Database backup is a separate operation.")));
            put(zip,"README.txt",("简章内容导出\n包含你的阶段、经历、历次感悟、片段、主题与照片，也包含回收站记录（deleted_at 非空）。\n这是可读内容导出，不是整站数据库备份。请保存在私人位置；网站暂不提供自动导入。\n阶段 stages/；经历 entries/；感悟 reflections/；照片 photos/；原始片段 fragments/；片段照片 fragment_photos/；主题 topics/；有序主题引用 topic_entries/。主题引用的 entry_available=false 表示经历在回收站。JSON 为结构化原文，Markdown 便于阅读。\n").getBytes(StandardCharsets.UTF_8));
            rows("SELECT id,title,summary,start_year,end_year,ongoing,created_at FROM stages WHERE owner=? ORDER BY CASE WHEN start_year IS NULL THEN 1 ELSE 0 END,start_year,created_at",owner,r->{Map<String,Object> row=map(r);String id=r.getString("id");put(zip,"stages/"+id+".json",json.writeValueAsBytes(row));put(zip,"stages/"+id+".md",("# "+r.getString("title")+"\n\n"+r.getString("summary")).getBytes(StandardCharsets.UTF_8));});
            rows("SELECT id,stage_id,title,body,feelings,occurred_on,date_precision,category,mood,place,tags,highlight,deleted_at,created_at,updated_at FROM entries WHERE owner=? ORDER BY created_at",owner,r->{Map<String,Object> row=map(r);String id=r.getString("id");put(zip,"entries/"+id+".json",json.writeValueAsBytes(row));put(zip,"entries/"+id+".md",("# "+r.getString("title")+"\n\n"+r.getString("body")+"\n\n## 当时的感受\n\n"+r.getString("feelings")).getBytes(StandardCharsets.UTF_8));});
            rows("SELECT id,stage_id,entry_id,body,created_at FROM reflections WHERE owner=? ORDER BY created_at",owner,r->put(zip,"reflections/"+r.getString("id")+".json",json.writeValueAsBytes(map(r))));
            rows("SELECT p.id,p.entry_id,p.content_type,p.image_data FROM photos p JOIN entries e ON e.id=p.entry_id WHERE e.owner=? ORDER BY p.id",owner,r->{String extension=r.getString("content_type").equals("image/png")?".png":".jpg";zip.putNextEntry(new ZipEntry("photos/"+r.getString("entry_id")+"/"+r.getString("id")+extension));try(InputStream image=r.getBinaryStream("image_data")){image.transferTo(zip);}zip.closeEntry();});
            rows("SELECT f.id,f.body,f.occurred_on,f.date_precision,CASE WHEN e.id IS NULL THEN NULL ELSE f.converted_entry_id END AS converted_entry_id,f.deleted_at,f.created_at,f.updated_at FROM fragments f LEFT JOIN entries e ON e.id=f.converted_entry_id AND e.owner=f.owner WHERE f.owner=? ORDER BY f.created_at,f.id",owner,r->{String id=r.getString("id");put(zip,"fragments/"+id+".json",json.writeValueAsBytes(map(r)));put(zip,"fragments/"+id+".md",("# 原始片段\n\n"+r.getString("body")).getBytes(StandardCharsets.UTF_8));});
            rows("SELECT p.id,p.fragment_id,p.content_type,p.image_data FROM fragment_photos p JOIN fragments f ON f.id=p.fragment_id WHERE f.owner=? ORDER BY p.id",owner,r->{String extension=r.getString("content_type").equals("image/png")?".png":".jpg";zip.putNextEntry(new ZipEntry("fragment_photos/"+r.getString("fragment_id")+"/"+r.getString("id")+extension));try(InputStream image=r.getBinaryStream("image_data")){image.transferTo(zip);}zip.closeEntry();});
            rows("SELECT id,title,description,created_at,updated_at FROM topics WHERE owner=? ORDER BY created_at,id",owner,r->{String id=r.getString("id");put(zip,"topics/"+id+".json",json.writeValueAsBytes(map(r)));put(zip,"topics/"+id+".md",("# "+r.getString("title")+"\n\n"+r.getString("description")).getBytes(StandardCharsets.UTF_8));});
            rows("SELECT te.id,te.topic_id,te.entry_id,te.position_index,CASE WHEN e.deleted_at IS NULL THEN TRUE ELSE FALSE END AS entry_available FROM topic_entries te JOIN topics t ON t.id=te.topic_id AND t.owner=te.owner JOIN entries e ON e.id=te.entry_id AND e.owner=te.owner WHERE te.owner=? ORDER BY te.topic_id,te.position_index,te.id",owner,r->{Map<String,Object> row=map(r);row.put("entry_available",r.getBoolean("entry_available"));put(zip,"topic_entries/"+r.getString("topic_id")+"/"+r.getString("id")+".json",json.writeValueAsBytes(row));});
            zip.finish();
        }catch(UncheckedIOException e){throw e.getCause();}
    }
    private interface RowAction {void accept(ResultSet r)throws SQLException,IOException;}
    private void rows(String sql,String owner,RowAction action){
        db.query(c->{PreparedStatement statement=c.prepareStatement(sql,ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY);statement.setString(1,owner);// Connector/J only streams rows with this sentinel unless server cursors are enabled.
            statement.setFetchSize(c.getMetaData().getDatabaseProductName().equals("MySQL")?Integer.MIN_VALUE:20);return statement;},(RowCallbackHandler)r->{try{action.accept(r);}catch(IOException e){throw new UncheckedIOException(e);}});
    }
    private Map<String,Object> map(ResultSet r)throws SQLException{Map<String,Object> result=new LinkedHashMap<>();ResultSetMetaData meta=r.getMetaData();for(int i=1;i<=meta.getColumnCount();i++){String name=meta.getColumnLabel(i).toLowerCase(Locale.ROOT);Object value=r.getObject(i);if(value!=null&&(meta.getColumnType(i)==Types.TIMESTAMP||meta.getColumnType(i)==Types.TIMESTAMP_WITH_TIMEZONE))value=DatabaseTime.instant(r,i).toString();else if(value instanceof Clob)value=r.getString(i);else if(value instanceof java.time.temporal.TemporalAccessor||value instanceof java.util.Date)value=value.toString();result.put(name,value);}return result;}
    private void put(ZipOutputStream zip,String name,byte[] content)throws IOException{zip.putNextEntry(new ZipEntry(name));zip.write(content);zip.closeEntry();}
}
