package com.jianzhang.journal;

import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="JOURNAL_HEIF_TEST_FILE",matches=".+")
class HeifApiTest {
    @Autowired WebApplicationContext context;

    @Test void heicUploadAndMediaHeadersKeepOwnerGuardAndExactBytes()throws Exception {
        var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var json=new JsonMapper();String owner="heif-fixture-"+UUID.randomUUID();
        byte[] original=Files.readAllBytes(Path.of(System.getenv("JOURNAL_HEIF_TEST_FILE")));
        for(String type:new String[]{"application/octet-stream",null}){
            var response=mvc.perform(multipart("/api/entries").file(new MockMultipartFile("files","phone.heic",type,original))
                .param("body","Synthetic HEIF test").param("submissionKey",UUID.randomUUID().toString()).param("category","DAILY").param("precision","UNKNOWN")
                .with(user(owner)).header("X-Archive-Account",owner).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.photos[0].contentType").value("image/heic")).andReturn();
            var node=json.readTree(response.getResponse().getContentAsByteArray());
            String pid=node.path("photos").get(0).path("id").asString();
            String entry=node.path("entry").path("id").asString();
            mvc.perform(get("/api/entries/"+entry).with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.photos[0].contentType").value("image/heic"));
            var download=mvc.perform(get("/media/"+pid).param("download","true").with(user(owner)))
                .andExpect(status().isOk()).andExpect(content().contentType("image/heic"))
                .andExpect(header().string("Content-Disposition","attachment; filename=photo.heic"))
                .andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andReturn();
            assertThat(download.getResponse().getContentAsByteArray()).containsExactly(original);
            var thumb=mvc.perform(get("/media/"+pid).param("thumbnail","true").with(user(owner)))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(header().string("Content-Disposition","inline; filename=photo.jpg")).andReturn();
            HeifPhotoTest.assertPreview(thumb.getResponse().getContentAsByteArray());
            mvc.perform(get("/media/"+pid).param("download","true").with(user("foreign-"+owner))).andExpect(status().isNotFound());
        }
        mvc.perform(multipart("/api/entries").file(new MockMultipartFile("files","fake.heic","image/heic",new byte[]{1,2,3}))
                .param("body","Synthetic invalid").param("submissionKey",UUID.randomUUID().toString()).param("category","DAILY").param("precision","UNKNOWN")
                .with(user(owner)).header("X-Archive-Account",owner).with(csrf())).andExpect(status().isBadRequest());
    }
}
