package com.jianzhang.journal;

import com.jianzhang.journal.archive.domain.ArchiveModels;

import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.resource.ResourceUrlEncodingFilter;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class HomePrototypeTest {
    @Autowired WebApplicationContext context;
    @Autowired ArchiveService service;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;
    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).addFilters(new ResourceUrlEncodingFilter()).build();
    }
    String stage(String owner) {
        var form=new Forms.StageForm(); form.setTitle("Synthetic chapter"); form.setSummary("Only a test fixture.");
        return service.saveStage(owner,null,form);
    }
    String home(String owner) throws Exception {
        return mvc.perform(get("/").with(user(owner))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
    @Test void homeUsesRealChaptersAndCompactNavigationWithoutDashboardChrome() throws Exception {
        String owner="home-"+UUID.randomUUID(); String id=stage(owner); String html=home(owner);
        assertThat(html).contains("class=\"home-prototype\"", "class=\"archive-topbar\"", "class=\"chapter-list\"", "/stages/"+id);
        assertThat(html).doesNotContain("class=\"sidebar\"", "class=\"home-hero\"", "class=\"stats-strip\"");
        assertThat(html).contains("/entries/new", "/stages/new", "/review", "/settings");
        assertThat(home("empty-"+UUID.randomUUID())).contains("写下第一个章节");
    }
    @Test void homepageReflectionIsEscapedAndBelongsToThisOwner() throws Exception {
        String owner="reflection-home-"+UUID.randomUUID(); String id=stage(owner);
        service.reflect(owner,id,null,"A real saved reflection <script>unsafe()</script>",UUID.randomUUID().toString());
        String stranger="stranger-"+UUID.randomUUID();service.reflect(stranger,stage(stranger),null,"Other owner's private reflection",UUID.randomUUID().toString());
        String html=home(owner);
        assertThat(html).contains("A real saved reflection", "&lt;script&gt;", "/stages/"+id+"#reflections-heading");
        assertThat(html).doesNotContain("<script>unsafe()", "Other owner's private reflection");
    }
    @Test void trashedExperienceReflectionsAreNotPromotedOnHome() throws Exception {
        String owner="trash-home-"+UUID.randomUUID();String id=stage(owner);
        service.reflect(owner,id,null,"Keep this chapter reflection",UUID.randomUUID().toString());
        var entry=new Forms.EntryForm();entry.setTitle("Synthetic entry");entry.setBody("Test only");entry.setPrecision("UNKNOWN");
        String entryId=service.saveEntry(owner,null,entry,null);
        service.reflect(owner,null,entryId,"Do not promote a trashed memory",UUID.randomUUID().toString());
        jdbc.update("UPDATE reflections SET created_at=DATEADD('DAY',1,CURRENT_TIMESTAMP) WHERE entry_id=?",entryId);
        service.changeTrash(owner,entryId,0,true);
        assertThat(home(owner)).contains("Keep this chapter reflection").doesNotContain("Do not promote a trashed memory");
    }
    @Test void everyRenderedStylesheetAndScriptHasAContentHashAndIsPublic() throws Exception {
        String html=mvc.perform(get("/login").param("basic","1")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var assets=Pattern.compile("(?:href|src)=\"(/(?:journal|home)-[a-f0-9]{32}\\.(?:css|js))\"").matcher(html);
        int count=0;
        while(assets.find()) {mvc.perform(get(assets.group(1))).andExpect(status().isOk());count++;}
        assertThat(count).isEqualTo(3);
        assertThat(html).doesNotContain("href=\"/journal.css\"", "src=\"/journal.js\"");
        mvc.perform(get("/journal-00000000000000000000000000000000.css")).andExpect(status().isNotFound());
    }
    @Test void assetVersioningIsSharedByAllExistingMainScreens() throws Exception {
        for(String path:new String[]{"/","/entries","/entries/new","/stages/new","/review","/settings"}) {
            String html=mvc.perform(get(path).with(user("asset-fixture"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(html).containsPattern("href=\"/journal-[a-f0-9]{32}\\.css\"");
            assertThat(html).containsPattern("href=\"/home-[a-f0-9]{32}\\.css\"");
            assertThat(html).containsPattern("src=\"/journal-[a-f0-9]{32}\\.js\"");
        }
    }
    @Test void newestLiveExperienceReflectionHasItsOwnTargetAndBoundedExcerpt() throws Exception {
        String owner="latest-home-"+UUID.randomUUID();String id=stage(owner);
        service.reflect(owner,id,null,"Older chapter reflection",UUID.randomUUID().toString());
        var entry=new Forms.EntryForm();entry.setTitle("A live experience");entry.setBody("Synthetic only");entry.setPrecision("UNKNOWN");
        String entryId=service.saveEntry(owner,null,entry,null);
        service.reflect(owner,null,entryId,"New understanding "+"x".repeat(1000),UUID.randomUUID().toString());
        jdbc.update("UPDATE reflections SET created_at=DATEADD('DAY',1,CURRENT_TIMESTAMP) WHERE entry_id=?",entryId);
        var preview=service.latestReflection(owner).orElseThrow();
        assertThat(preview.body()).startsWith("New understanding").hasSize(360);
        assertThat(preview.targetPath()).isEqualTo("/entries/"+entryId+"#reflections-heading");
        assertThat(preview.targetTitle()).isEqualTo("A live experience");
    }
    @Test void photoBookCoverUsesAnOngoingOwnedChapterAndNativeActions() throws Exception {
        String owner="cover-"+UUID.randomUUID();
        var ongoing=new Forms.StageForm();ongoing.setTitle("My current chapter");ongoing.setStartYear(2020);ongoing.setOngoing(true);
        String currentId=service.saveStage(owner,null,ongoing);
        var completed=new Forms.StageForm();completed.setTitle("A later completed chapter");completed.setStartYear(2025);
        service.saveStage(owner,null,completed);
        var other=new Forms.StageForm();other.setTitle("Another owner's secret chapter");other.setOngoing(true);
        service.saveStage("other-"+owner,null,other);
        var result=mvc.perform(get("/").with(user(owner))).andExpect(status().isOk()).andReturn();
        var selected=(ArchiveModels.Stage)result.getModelAndView().getModel().get("coverStage");
        assertThat(selected).isNotNull();assertThat(selected.id()).isEqualTo(currentId);
        String html=result.getResponse().getContentAsString();
        assertThat(html).contains("class=\"chapter-cover\"", "class=\"reflection-excerpt", "/entries/new?stageId="+currentId);
        assertThat(html).doesNotContain("Another owner's secret chapter", "class=\"archive-columns\"", "class=\"archive-reading\"");
    }
    @Test void decorativeCoverIsDimensionedHashedAndPublicWithoutLeakingUserPhotos() throws Exception {
        String html=home("cover-image-"+UUID.randomUUID());
        var image=Pattern.compile("src=\"(/sky-cover-[a-f0-9]{32}\\.jpg)\"").matcher(html);
        assertThat(image.find()).isTrue();
        mvc.perform(get(image.group(1))).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"));
        assertThat(html).contains("width=\"1672\"", "height=\"941\"", "AI 生成装饰封面", "写下第一个章节");
        assertThat(html).doesNotContain("/media/");
        mvc.perform(get("/sky-cover-00000000000000000000000000000000.jpg")).andExpect(status().isNotFound());
    }
    @Test void photoBookCoverFallsBackToLatestChapterOrAnHonestEmptyState() throws Exception {
        String owner="cover-fallback-"+UUID.randomUUID();
        var earlier=new Forms.StageForm();earlier.setTitle("Earlier");earlier.setStartYear(2010);service.saveStage(owner,null,earlier);
        var later=new Forms.StageForm();later.setTitle("Later");later.setStartYear(2024);String laterId=service.saveStage(owner,null,later);
        var result=mvc.perform(get("/").with(user(owner))).andExpect(status().isOk()).andReturn();
        var selected=(ArchiveModels.Stage)result.getModelAndView().getModel().get("coverStage");
        assertThat(selected).isNotNull();assertThat(selected.id()).isEqualTo(laterId);
        assertThat(home("brand-new-"+UUID.randomUUID())).contains("故事，从这一页开始。").doesNotContain("第 00 章");
    }
}
