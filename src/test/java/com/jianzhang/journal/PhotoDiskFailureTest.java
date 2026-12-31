package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"journal.photos.quota-bytes=10","journal.photos.reserve-bytes=0"})
class PhotoDiskFailureTest {
    @Autowired ArchiveService archive;@Autowired JdbcTemplate db;
    @Test void quotaRejectionRollsBackTextAndDoesNotCreateDanglingAsset()throws Exception{
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB),"png",out);var image=new MockMultipartFile("files","photo.png","image/png",out.toByteArray());
        String owner="disk-"+UUID.randomUUID();var form=new Forms.EntryForm();form.setBody("Must remain in client draft");form.setPrecision("UNKNOWN");
        long assets=db.queryForObject("SELECT COUNT(*) FROM photo_assets",Long.class);
        assertThatThrownBy(()->archive.saveEntry(owner,null,form,MultipartPhotoUpload.from(List.of(image)))).isInstanceOf(ArchiveProblem.class).hasMessageContaining("空间");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=?",Long.class,owner)).isZero();assertThat(db.queryForObject("SELECT COUNT(*) FROM photo_assets",Long.class)).isEqualTo(assets);
    }
}
