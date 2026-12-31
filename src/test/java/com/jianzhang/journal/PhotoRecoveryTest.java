package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.archive.application.MemoryModels;
import com.jianzhang.journal.archive.application.MemoryService;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.port.PhotoStorage;
import com.jianzhang.journal.media.port.PhotoUpload;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class PhotoRecoveryTest {
    @Autowired ArchiveService archive;@Autowired MemoryService memory;@Autowired JdbcTemplate db;@Autowired PhotoStorage storage;
    @Autowired WebApplicationContext context;@Autowired PlatformTransactionManager transactions;MockMvc mvc;String owner;
    @BeforeEach void setup(){owner="photo-"+UUID.randomUUID();db.update("INSERT INTO users(username,password_hash) VALUES(?,?)",owner,"fixture");mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    byte[] original()throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(800,400,BufferedImage.TYPE_INT_ARGB),"png",out);out.write("EXIF-private-original".getBytes());return out.toByteArray();}
    MultipartPhotoUpload image()throws Exception{return new MultipartPhotoUpload(new MockMultipartFile("files","photo.png","image/png",original()));}
    String entry(List<PhotoUpload> files){var form=new Forms.EntryForm();form.setBody("Synthetic photo story");form.setPrecision("UNKNOWN");return archive.saveEntry(owner,null,form,files);}
    String fragment()throws Exception{var form=new MemoryModels.FragmentRequest();form.setSubmissionKey(UUID.randomUUID().toString());form.setBody("Synthetic fragment");form.setPrecision("UNKNOWN");return memory.saveFragment(owner,null,form,List.of(image()));}
    @Test void originalLivesOnDiskAndThumbnailAndOwnershipAreVerified()throws Exception{
        String id=entry(List.of(image())),photo=archive.photos(owner,id).getFirst().id();
        assertThat(db.queryForObject("SELECT image_data FROM photos WHERE id=?",byte[].class,photo)).isNull();
        assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE id=?",String.class,photo)).isNotBlank();
        byte[] bytes=mvc.perform(get("/media/"+photo).with(user(owner))).andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray();assertThat(bytes).isEqualTo(original());
        byte[] thumb=mvc.perform(get("/media/"+photo).param("thumbnail","true").with(user(owner))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();assertThat(ImageIO.read(new ByteArrayInputStream(thumb)).getWidth()).isEqualTo(480);
        mvc.perform(get("/media/"+photo).with(user("foreign"))).andExpect(status().isNotFound());
    }
    @Test void entryRemoveRetainsBytesAndRestoresWithExactVersion()throws Exception{
        String id=entry(List.of(image())),photo=archive.photos(owner,id).getFirst().id();
        mvc.perform(post("/api/entries/"+id+"/photos/"+photo+"/remove").with(user(owner)).with(csrf()).header("X-Archive-Account",owner).contentType("application/json").content("{\"version\":0}")).andExpect(status().isNoContent());
        assertThat(archive.photos(owner,id)).isEmpty();assertThat(db.queryForObject("SELECT COUNT(*) FROM photos WHERE id=?",Integer.class,photo)).isEqualTo(1);
        mvc.perform(get("/api/entries/"+id).with(user(owner))).andExpect(jsonPath("$.removedPhotos[0].id").value(photo));
        mvc.perform(get("/media/"+photo).with(user(owner))).andExpect(status().isNotFound());
        mvc.perform(post("/api/entries/"+id+"/photos/"+photo+"/restore").with(user(owner)).with(csrf()).header("X-Archive-Account",owner).contentType("application/json").content("{\"version\":0}")).andExpect(status().isConflict());
        mvc.perform(post("/api/entries/"+id+"/photos/"+photo+"/restore").with(user("foreign")).with(csrf()).header("X-Archive-Account","foreign").contentType("application/json").content("{\"version\":1}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/entries/"+id+"/photos/"+photo+"/restore").with(user(owner)).contentType("application/json").content("{\"version\":1}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/entries/"+id+"/photos/"+photo+"/restore").with(user(owner)).with(csrf()).header("X-Archive-Account",owner).contentType("application/json").content("{\"version\":1}")).andExpect(status().isNoContent());
        assertThat(archive.photo(owner,photo).bytes()).isEqualTo(original());assertThat(archive.entry(owner,id,false).version()).isEqualTo(2);
    }
    @Test void fragmentRemoveRetainsBytesAndRestoreRouteWorks()throws Exception{
        String id=fragment(),photo=memory.fragmentDetail(owner,id,false).photos().getFirst().id();memory.removePhoto(owner,id,photo,0);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM fragment_photos WHERE id=?",Integer.class,photo)).isEqualTo(1);
        mvc.perform(get("/api/fragments/"+id).with(user(owner))).andExpect(jsonPath("$.removedPhotos[0].id").value(photo));
        mvc.perform(get("/api/fragments/photos/"+photo).with(user(owner))).andExpect(status().isNotFound());
        mvc.perform(post("/api/fragments/"+id+"/photos/"+photo+"/restore").with(user(owner)).with(csrf()).header("X-Archive-Account",owner).contentType("application/json").content("{\"version\":1}")).andExpect(status().isNoContent());
        assertThat(memory.photo(owner,photo).bytes()).isEqualTo(original());
    }
    @Test void legacyBlobAndFileAssetsCoexistWithoutReencodingLegacyOriginal()throws Exception{
        String id=entry(List.of(image())),legacy=UUID.randomUUID().toString();db.update("INSERT INTO photos(id,entry_id,content_type,image_data) VALUES(?,?,?,?)",legacy,id,"image/png",original());
        assertThat(archive.photos(owner,id)).hasSize(2);assertThat(archive.photo(owner,legacy).bytes()).isEqualTo(original());
    }
    @Test void restoreRespectsSixActivePhotosAndDoesNotAdvanceVersionOnFailure()throws Exception{
        String id=entry(List.of(image())),photo=archive.photos(owner,id).getFirst().id();archive.removePhoto(owner,id,photo,0);
        for(int i=0;i<6;i++)db.update("INSERT INTO photos(id,entry_id,content_type,image_data) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id,"image/png",original());
        assertThatThrownBy(()->archive.restorePhoto(owner,id,photo,1)).isInstanceOf(ArchiveProblem.class).hasMessageContaining("6");
        assertThat(archive.entry(owner,id,false).version()).isEqualTo(1);assertThat(archive.removedPhotos(owner,id)).hasSize(1);assertThat(archive.photos(owner,id)).hasSize(6);
        String fid=fragment(),fp=memory.fragmentDetail(owner,fid,false).photos().getFirst().id();memory.removePhoto(owner,fid,fp,0);
        for(int i=0;i<6;i++)db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,image_data) VALUES(?,?,?,?)",UUID.randomUUID().toString(),fid,"image/png",original());
        assertThatThrownBy(()->memory.restorePhoto(owner,fid,fp,1)).isInstanceOf(ArchiveProblem.class).hasMessageContaining("6");assertThat(memory.fragmentDetail(owner,fid,false).fragment().version()).isEqualTo(1);
    }
    @Test void convertingMixedPhotosSharesDiskAssetAndCopiesOnlyActiveLegacyAssociations()throws Exception{
        String fid=fragment(),fp=memory.fragmentDetail(owner,fid,false).photos().getFirst().id();String legacy=UUID.randomUUID().toString(),removed=UUID.randomUUID().toString();
        db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,image_data) VALUES(?,?,?,?)",legacy,fid,"image/png",original());
        db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,image_data,deleted_at) VALUES(?,?,?,?,CURRENT_TIMESTAMP)",removed,fid,"image/png",original());
        var stage=new Forms.StageForm();stage.setTitle("Fixture stage");String sid=archive.saveStage(owner,null,stage);
        long assets=db.queryForObject("SELECT COUNT(*) FROM photo_assets",Long.class);
        String eid=memory.convert(owner,fid,new MemoryModels.ConversionRequest(0L,UUID.randomUUID().toString(),sid,"Converted",""));
        assertThat(archive.photos(owner,eid)).hasSize(2);assertThat(db.queryForObject("SELECT COUNT(*) FROM photo_assets",Long.class)).isEqualTo(assets);
        assertThat(db.queryForObject("SELECT asset_id FROM photos WHERE entry_id=? AND asset_id IS NOT NULL",String.class,eid)).isEqualTo(db.queryForObject("SELECT asset_id FROM fragment_photos WHERE id=?",String.class,fp));
        for(var p:archive.photos(owner,eid))assertThat(archive.photo(owner,p.id()).bytes()).isEqualTo(original());
    }
    @Test void rollbackLeavesPublishedFilesButNoDanglingDatabaseAsset()throws Exception{
        String key=UUID.randomUUID().toString();var form=new Forms.EntryForm();form.setBody("rolled back");form.setPrecision("UNKNOWN");form.setSubmissionKey(key);var image=image();
        long before=db.queryForObject("SELECT COUNT(*) FROM photo_assets",Long.class);
        assertThatThrownBy(()->new TransactionTemplate(transactions).execute(status->{archive.saveEntry(owner,null,form,List.of(image));throw new IllegalStateException("simulate after publication");})).isInstanceOf(IllegalStateException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM entries WHERE submission_key=?",Integer.class,key)).isZero();assertThat(db.queryForObject("SELECT COUNT(*) FROM photo_assets",Long.class)).isEqualTo(before);
        assertThat(storage.isEmpty()).isFalse();
    }
}
