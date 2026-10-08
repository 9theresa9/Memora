package com.jianzhang.journal;

import static com.jianzhang.journal.MemoryModels.*;
import static org.assertj.core.api.Assertions.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.sql.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.h2.api.Trigger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

/** Inject database failure after child writes to verify real transaction rollback. */
@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:memory_atomicity;DB_CLOSE_DELAY=-1")
class MemoryAtomicityTest {
    @Autowired MemoryService memory;
    @Autowired ArchiveService archive;
    @Autowired JdbcTemplate db;
    @Test void conversionFailureAfterCopiedPhotoRollsBackEntryPhotoAndSourceTogether() throws Exception {
        String owner=owner();var stage=new Forms.StageForm();stage.setTitle("阶段");String stageId=archive.saveStage(owner,null,stage);
        var form=new FragmentRequest();form.setBody("保留的原文");form.setSubmissionKey(UUID.randomUUID().toString());
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(4,4,BufferedImage.TYPE_INT_RGB),"png",bytes);
        String fragment=memory.saveFragment(owner,null,form,List.of(new MockMultipartFile("files","photo.png","image/png",bytes.toByteArray())));
        String originalPhoto=memory.fragmentDetail(owner,fragment,false).photos().getFirst().id();
        long entries=db.queryForObject("SELECT COUNT(*) FROM entries",Long.class),photos=db.queryForObject("SELECT COUNT(*) FROM photos",Long.class);
        db.execute("CREATE TRIGGER reject_memory_conversion BEFORE UPDATE ON fragments FOR EACH ROW CALL '"+RejectWrite.class.getName()+"'");
        try {
            assertThatThrownBy(()->memory.convert(owner,fragment,new ConversionRequest(0L,UUID.randomUUID().toString(),stageId,"经历","感受")))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        } finally { db.execute("DROP TRIGGER reject_memory_conversion"); }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM entries",Long.class)).isEqualTo(entries);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM photos",Long.class)).isEqualTo(photos);
        var source=memory.fragmentDetail(owner,fragment,false);
        assertThat(source.fragment().version()).isZero();assertThat(source.fragment().convertedEntryId()).isNull();
        assertThat(source.fragment().body()).isEqualTo("保留的原文");assertThat(source.photos().getFirst().id()).isEqualTo(originalPhoto);
    }
    @Test void topicReorderFailureAfterFirstReferenceRestoresOriginalOrderAndVersion() {
        String owner=owner();String one=entry(owner),two=entry(owner);
        String topic=memory.saveTopic(owner,null,new TopicRequest("原题","原描述",List.of(one,two),null,UUID.randomUUID().toString()));
        db.execute("CREATE TRIGGER reject_memory_order BEFORE INSERT ON topic_entries FOR EACH ROW CALL '"+RejectSecondReference.class.getName()+"'");
        try {
            assertThatThrownBy(()->memory.saveTopic(owner,topic,new TopicRequest("新题","新描述",List.of(two,one),0L,null)))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        } finally {db.execute("DROP TRIGGER reject_memory_order");}
        var restored=memory.topicDetail(owner,topic);
        assertThat(restored.topic().title()).isEqualTo("原题");assertThat(restored.topic().description()).isEqualTo("原描述");
        assertThat(restored.topic().version()).isZero();assertThat(restored.entries()).extracting(TopicEntry::entryId).containsExactly(one,two);
    }
    public static final class RejectWrite implements Trigger {
        @Override public void fire(Connection connection,Object[] oldRow,Object[] newRow)throws SQLException {throw new SQLException("Synthetic failure after copied entry and photo","45000");}
    }
    public static final class RejectSecondReference implements Trigger {
        @Override public void fire(Connection connection,Object[] oldRow,Object[] newRow)throws SQLException {
            if(((Number)newRow[4]).intValue()==1)throw new SQLException("Synthetic failure after first reordered reference","45000");
        }
    }
    private String owner(){String owner="atomic-"+UUID.randomUUID();db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",owner,"synthetic-hash");return owner;}
    private String entry(String owner){var form=new Forms.EntryForm();form.setBody("原经历");form.setPrecision("UNKNOWN");return archive.saveEntry(owner,null,form,List.of());}
}
