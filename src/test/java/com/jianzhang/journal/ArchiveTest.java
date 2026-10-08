package com.jianzhang.journal;

import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ArchiveTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;
    final String owner="synthetic-owner";
    @BeforeEach void setup() { mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }
    String key(){ return UUID.randomUUID().toString(); }
    String createStage() throws Exception {
        return mvc.perform(post("/stages").with(user(owner)).with(csrf()).param("title","Synthetic chapter").param("summary","A fictional test stage").param("startYear","2018").param("endYear","2020").param("submissionKey",key())).andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    }
    String createEntry(String stage, String token) throws Exception {
        return mvc.perform(multipart("/entries").with(user(owner)).with(csrf()).param("stageId",stage.substring(stage.lastIndexOf('/')+1)).param("title","Synthetic experience").param("body","<script>alert('fiction')</script>").param("feelings","Then I felt curious").param("occurredOn","2019-03-04").param("precision","MONTH").param("category","GROWTH").param("highlight","true").param("submissionKey",token)).andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    }
    @Test void stagesExperiencesAndLaterReflectionsAreLinkedAndEscaped() throws Exception {
        String stage=createStage(); String entry=createEntry(stage,key());
        mvc.perform(post(entry+"/reflections").with(user(owner)).with(csrf()).param("body","Later I understood something else").param("submissionKey",key())).andExpect(status().is3xxRedirection());
        mvc.perform(get(entry).with(user(owner))).andExpect(status().isOk()).andExpect(content().string(containsString("Later I understood"))).andExpect(content().string(containsString("Then I felt curious"))).andExpect(content().string(not(containsString("<script>alert"))));
        mvc.perform(get(stage).with(user(owner))).andExpect(content().string(containsString("Synthetic experience")));
    }
    @Test void repeatedCreateIsIdempotentAndForeignOwnersCannotReadOrWrite() throws Exception {
        String stage=createStage(); String token=key(); String entry=createEntry(stage,token);
        assertThat(createEntry(stage,token)).isEqualTo(entry);
        mvc.perform(get(entry).with(user("other-synthetic-owner"))).andExpect(status().isNotFound());
        mvc.perform(post(entry+"/trash").with(user("other-synthetic-owner")).with(csrf()).param("version","0")).andExpect(status().isNotFound());
        mvc.perform(post(stage+"/reflections").with(user("other-synthetic-owner")).with(csrf()).param("body","No").param("submissionKey",key())).andExpect(status().isNotFound());
    }
    @Test void staleEditsAndTrashedElsewherePreserveDraft() throws Exception {
        String stage=createStage(); String entry=createEntry(stage,key());
        mvc.perform(post(entry+"/trash").with(user(owner)).with(csrf()).param("version","0")).andExpect(status().is3xxRedirection());
        mvc.perform(multipart(entry).with(user(owner)).with(csrf()).param("title","My unsaved draft").param("body","Keep this draft safely").param("precision","UNKNOWN").param("category","DAILY").param("version","0")).andExpect(status().isConflict()).andExpect(content().string(containsString("Keep this draft safely")));
        mvc.perform(get("/trash").with(user(owner))).andExpect(content().string(containsString("Synthetic experience")));
        mvc.perform(post(entry+"/restore").with(user(owner)).with(csrf()).param("version","1")).andExpect(status().is3xxRedirection());
        mvc.perform(get(entry).with(user(owner))).andExpect(status().isOk());
    }
    @Test void reflectionSubmissionIsAppendOnlyAndIdempotent() throws Exception {
        String stage=createStage(); String token=key();
        for(int i=0;i<2;i++) mvc.perform(post(stage+"/reflections").with(user(owner)).with(csrf()).param("body","First understanding").param("submissionKey",token)).andExpect(status().is3xxRedirection());
        mvc.perform(post(stage+"/reflections").with(user(owner)).with(csrf()).param("body","A later understanding").param("submissionKey",key())).andExpect(status().is3xxRedirection());
        String id=stage.substring(stage.lastIndexOf('/')+1);
        assertThat(jdbc.queryForObject("select count(*) from reflections where stage_id=?",Integer.class,id)).isEqualTo(2);
        mvc.perform(get(stage).with(user(owner))).andExpect(content().string(containsString("First understanding"))).andExpect(content().string(containsString("A later understanding")));
    }
    @Test void longStageShowsExplicitPreviewAndEveryExperienceRemainsReachable()throws Exception{
        String path=createStage(),id=path.substring(path.lastIndexOf('/')+1);
        for(int i=0;i<201;i++)jdbc.update("INSERT INTO entries(id,owner,stage_id,title,body,feelings,occurred_on,date_precision,category,mood,place,tags,submission_key) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID().toString(),owner,id,"Synthetic large-stage "+i,"Fixture body","",java.time.LocalDate.of(2020,1,1).plusDays(i),"DAY","DAILY","","","",UUID.randomUUID().toString());
        String html=mvc.perform(get(path).with(user(owner))).andExpect(status().isOk()).andExpect(content().string(containsString("201 段经历"))).andExpect(content().string(containsString("最早的 20 段"))).andExpect(content().string(containsString("/entries?stageId="+id))).andReturn().getResponse().getContentAsString();
        assertThat(html.split("class=\"entry-card\"",-1).length-1).isEqualTo(20);
        mvc.perform(get("/entries").with(user(owner)).param("stageId",id).param("page","10")).andExpect(status().isOk()).andExpect(content().string(containsString("Synthetic large-stage 0")));
    }
    @Test void entryFiltersAndYearReviewAreNeutral() throws Exception {
        String stage=createStage(); createEntry(stage,key());
        mvc.perform(get("/entries").with(user(owner)).param("q","Synthetic experience").param("year","2019").param("category","GROWTH")).andExpect(status().isOk()).andExpect(content().string(containsString("Synthetic experience")));
        mvc.perform(get("/entries").with(user(owner)).param("q","a-nonexistent-phrase")).andExpect(status().isOk()).andExpect(content().string(not(containsString("Synthetic experience"))));
        mvc.perform(get("/review").with(user(owner)).param("year","2019")).andExpect(status().isOk());
    }
}
