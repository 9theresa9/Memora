package com.jianzhang.journal;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class MediaExportTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    MockMultipartFile image() throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(12,12,BufferedImage.TYPE_INT_RGB),"png",out);
        return new MockMultipartFile("files","../../secret.png","image/png",out.toByteArray());
    }
    @Test void photosAreSanitizedAndOwnerPrivate() throws Exception {
        var result=mvc.perform(multipart("/api/entries").file(image()).with(user("media-test-owner")).header("X-Archive-Account","media-test-owner").with(csrf()).param("title","Synthetic media test").param("body","Fictional fixture").param("precision","UNKNOWN").param("category","DAILY").param("submissionKey",UUID.randomUUID().toString())).andExpect(status().isOk()).andReturn();
        String id=new tools.jackson.databind.json.JsonMapper().readTree(result.getResponse().getContentAsString()).at("/entry/id").asString();
        String photo=jdbc.queryForObject("select id from photos where entry_id=?",String.class,id);
        byte[] bytes=mvc.perform(get("/media/"+photo).with(user("media-test-owner"))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray();
        assertThat(ImageIO.read(new ByteArrayInputStream(bytes)).getWidth()).isEqualTo(12);
        mvc.perform(get("/media/"+photo).with(user("other-media-owner"))).andExpect(status().isNotFound());
        mvc.perform(get("/media/"+photo).with(user("other-media-owner")).accept("image/*"))
            .andExpect(status().isNotFound()).andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/media/"+photo)).andExpect(status().is3xxRedirection());
    }
    @Test void invalidImageDoesNotEchoPrivateTextOrCreateEntry() throws Exception {
        String token=UUID.randomUUID().toString();
        mvc.perform(multipart("/api/entries").file(new MockMultipartFile("files","fake.png","image/png","not an image".getBytes())).with(user("media-test-owner")).header("X-Archive-Account","media-test-owner").with(csrf()).param("title","Saved in form only").param("body","Preserve my words").param("precision","UNKNOWN").param("category","DAILY").param("submissionKey",token)).andExpect(status().isBadRequest()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Preserve my words"))));
        assertThat(jdbc.queryForObject("select count(*) from entries where submission_key=?",Integer.class,token)).isZero();
    }
    @Test void zipExportContainsOnlyOwnerDataAndNoPasswordHashes() throws Exception {
        mvc.perform(multipart("/api/entries").with(user("export-test-owner")).header("X-Archive-Account","export-test-owner").with(csrf()).param("title","Only my synthetic data").param("body","Export fixture").param("precision","UNKNOWN").param("category","DAILY").param("submissionKey",UUID.randomUUID().toString())).andExpect(status().isOk());
        MvcResult result=mvc.perform(post("/api/export").with(user("export-test-owner")).header("X-Archive-Account","export-test-owner").with(csrf())).andReturn();
        if(result.getRequest().isAsyncStarted()) result=mvc.perform(asyncDispatch(result)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String,String> files=new HashMap<>();
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))){
            ZipEntry e; while((e=zip.getNextEntry())!=null) if(!e.getName().startsWith("photos/")) files.put(e.getName(),new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
        }
        assertThat(files).containsKey("manifest.json");
        assertThat(String.join("\n",files.values())).contains("Only my synthetic data").doesNotContain("Synthetic chapter","password_hash","{bcrypt}");
    }
}
