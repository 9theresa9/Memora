package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ApiIntegrationTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ArchiveService service;
    private final JsonMapper json = new JsonMapper();
    private MockMvc mvc;
    private String owner;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = "api-" + UUID.randomUUID();
    }

    @Test void csrfIsPublicAndPrivateEndpointsUseJson401() throws Exception {
        mvc.perform(get("/api/csrf")).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.token", not(emptyString())))
            .andExpect(jsonPath("$.headerName", is("X-CSRF-TOKEN")))
            .andExpect(header().string("Cache-Control", "no-store"));
        for (String path : List.of("/api/session", "/api/home", "/api/entries", "/api/stages", "/api/review", "/api/suggestions")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message", not(emptyString())))
                .andExpect(header().doesNotExist("Location"));
        }
        mvc.perform(get("/api/session").with(user(owner)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username", is(owner)));
    }

    @Test void jsonLoginRotatesSessionAndCsrfAndLogoutInvalidatesSession() throws Exception {
        jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)", owner, encoder.encode("synthetic-password-only"));
        MvcResult before = mvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) before.getRequest().getSession(false);
        String oldId = session.getId(), oldToken = node(before).path("token").asString();
        mvc.perform(post("/login").servletPath("/login").session(session).accept(MediaType.APPLICATION_JSON)
            .param("username", owner).param("password", "synthetic-password-only"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(post("/login").servletPath("/login").session(session).accept(MediaType.APPLICATION_JSON)
            .header("X-CSRF-TOKEN", oldToken).param("username", owner).param("password", "wrong"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(post("/login").servletPath("/login").session(session).accept(MediaType.APPLICATION_JSON)
            .header("X-CSRF-TOKEN", oldToken).param("username", owner).param("password", "synthetic-password-only"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username", is(owner)))
            .andExpect(header().doesNotExist("Location"));
        assertThat(session.getId()).isNotEqualTo(oldId);
        mvc.perform(get("/api/session").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.username", is(owner)));
        mvc.perform(post("/logout").session(session).accept(MediaType.APPLICATION_JSON).header("X-Archive-Account", owner).header("X-CSRF-TOKEN", oldToken))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.message", not(emptyString())));
        String freshToken = node(mvc.perform(get("/api/csrf").session(session)).andReturn()).path("token").asString();
        assertThat(freshToken).isNotEqualTo(oldToken);
        mvc.perform(post("/logout").session(session).accept(MediaType.APPLICATION_JSON).header("X-Archive-Account", owner).header("X-CSRF-TOKEN", freshToken))
            .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/session")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/csrf")).andExpect(status().isOk());
    }

    @Test void jsonLoginThrottleKeepsItsBoundedBehaviorAndSafeError() throws Exception {
        for (int i = 0; i < 8; i++) {
            mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
                .with(request -> { request.setRemoteAddr("192.0.2.85"); return request; })
                .param("username", owner).param("password", "wrong"))
                .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .with(request -> { request.setRemoteAddr("192.0.2.85"); return request; })
            .param("username", owner).param("password", "wrong"))
            .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "900"))
            .andExpect(jsonPath("$.message", not(emptyString())));
    }

    @Test void createsAndUpdatesStagesWithIdempotencyVersionsAndValidation() throws Exception {
        String key = UUID.randomUUID().toString();
        Map<String,Object> body = Map.of("title", "Synthetic chapter", "summary", "Only a fixture", "startYear", 2020,
            "ongoing", true, "submissionKey", key, "owner", "forged-owner");
        JsonNode created = node(mvc.perform(write("/api/stages", body)).andExpect(status().isOk())
            .andExpect(jsonPath("$.stage.title", is("Synthetic chapter")))
            .andExpect(jsonPath("$.entries", hasSize(0))).andExpect(jsonPath("$.reflections", hasSize(0))).andReturn());
        String id = created.path("stage").path("id").asString();
        mvc.perform(write("/api/stages", body)).andExpect(status().isOk()).andExpect(jsonPath("$.stage.id", is(id)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stages WHERE owner=?", Integer.class, owner)).isEqualTo(1);
        mvc.perform(write("/api/stages/" + id, Map.of("title", "Updated", "version", 0)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stage.version", is(1)));
        mvc.perform(write("/api/stages/" + id, Map.of("title", "Stale", "version", 0)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(write("/api/stages/" + id, Map.of("title", "Missing version")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.version", not(emptyString())));
        mvc.perform(write("/api/stages", Map.of("title", "Missing key")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.submissionKey", not(emptyString())));
        mvc.perform(write("/api/stages", Map.of("title", "", "submissionKey", UUID.randomUUID().toString())))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.title", not(emptyString())));
        mvc.perform(write("/api/stages", Map.of("title", "Bad years", "startYear", 2026, "endYear", 2020, "submissionKey", UUID.randomUUID().toString())))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", not(emptyString())));
    }

    @Test void multipartEntryPersistsNormalizedDatesPhotosAndVersions() throws Exception {
        String key = UUID.randomUUID().toString();
        JsonNode created = node(mvc.perform(entryPost("/api/entries", key).file(photo()).param("occurredOn", "2026-05-24")
            .param("precision", "MONTH").param("feelings", "A synthetic feeling").param("highlight", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.entry.occurredOn", is("2026-05-01")))
            .andExpect(jsonPath("$.entry.precision", is("MONTH"))).andExpect(jsonPath("$.photos", hasSize(1))).andReturn());
        String id = created.path("entry").path("id").asString();
        String photo = created.path("photos").get(0).path("id").asString();
        mvc.perform(entryPost("/api/entries", key).file(photo())).andExpect(status().isOk()).andExpect(jsonPath("$.entry.id", is(id)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM entries WHERE owner=?", Integer.class, owner)).isEqualTo(1);
        assertThat(service.photos(owner, id)).hasSize(1);
        mvc.perform(get("/api/entries/" + id).with(user(owner))).andExpect(status().isOk())
            .andExpect(jsonPath("$.entry.feelings", is("A synthetic feeling"))).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(entryPost("/api/entries/" + id, key).param("version", "0").param("precision", "UNKNOWN"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.entry.version", is(1))).andExpect(jsonPath("$.entry.occurredOn").isEmpty());
        mvc.perform(entryPost("/api/entries/" + id, key).param("version", "0").param("precision", "UNKNOWN"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(post("/api/entries/" + id + "/photos/" + photo + "/remove").with(user(owner)).header("X-Archive-Account", owner)
            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(write("/api/entries/" + id + "/photos/" + photo + "/remove", Map.of("version", 0)))
            .andExpect(status().isConflict());
        mvc.perform(write("/api/entries/" + id + "/photos/" + photo + "/remove", Map.of("version", 1)))
            .andExpect(status().isNoContent());
        assertThat(service.entry(owner, id, false).version()).isEqualTo(2);
        assertThat(service.photos(owner, id)).isEmpty();
    }

    @Test void nullStageVersionCannotBecomeAnImplicitZeroVersionEdit() throws Exception {
        Forms.StageForm form = new Forms.StageForm(); form.setTitle("Unchanged fixture");
        String id = service.saveStage(owner, null, form);
        mvc.perform(post("/api/stages/" + id).with(user(owner)).header("X-Archive-Account", owner).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Changed\",\"version\":null}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", not(emptyString())));
        assertThat(service.stage(owner, id).version()).isZero();
        assertThat(service.stage(owner, id).title()).isEqualTo("Unchanged fixture");
    }

    @Test void validationMalformedInputsAndMissingVersionsAreJson() throws Exception {
        mvc.perform(multipart("/api/entries").with(user(owner)).header("X-Archive-Account", owner).with(csrf()).param("body", "")
            .param("submissionKey", UUID.randomUUID().toString())).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fields.body", not(emptyString())));
        mvc.perform(entryPost("/api/entries", UUID.randomUUID().toString()).param("precision", "DAY").param("occurredOn", "not-a-date"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.occurredOn", not(emptyString())));
        mvc.perform(multipart("/api/entries").with(user(owner)).header("X-Archive-Account", owner).with(csrf()).param("body", "Missing key").param("precision", "UNKNOWN"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.submissionKey", not(emptyString())));
        String id = entryFixture(owner);
        mvc.perform(entryPost("/api/entries/" + id, UUID.randomUUID().toString()).param("precision", "UNKNOWN"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.version", not(emptyString())));
        mvc.perform(write("/api/entries/" + id + "/trash", Map.of())).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fields.version", not(emptyString())));
        mvc.perform(post("/api/stages").with(user(owner)).header("X-Archive-Account", owner).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{broken"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(get("/api/entries").with(user(owner)).param("year", "broken"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(get("/api/does-not-exist").with(user(owner))).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message", not(emptyString())));
    }

    @Test void ownerScopeIncludesStagesEntriesReflectionsPhotosAndTrash() throws Exception {
        String other = "other-" + owner;
        Forms.StageForm stage = new Forms.StageForm(); stage.setTitle("Private foreign chapter");
        String stageId = service.saveStage(other, null, stage);
        String entryId = entryFixture(other);
        for (String path : List.of("/api/stages/" + stageId, "/api/entries/" + entryId, "/api/entries/" + entryId + "?trash=true")) {
            mvc.perform(get(path).with(user(owner))).andExpect(status().isNotFound()).andExpect(jsonPath("$.message", not(emptyString())));
        }
        mvc.perform(get("/api/entries").with(user(owner)).param("stageId", stageId)).andExpect(status().isNotFound());
        mvc.perform(write("/api/stages/" + stageId, Map.of("title", "Attempt", "version", 0))).andExpect(status().isNotFound());
        mvc.perform(entryPost("/api/entries/" + entryId, UUID.randomUUID().toString()).param("version", "0").param("precision", "UNKNOWN"))
            .andExpect(status().isNotFound());
        mvc.perform(entryPost("/api/entries", UUID.randomUUID().toString()).param("precision", "UNKNOWN").param("stageId", stageId))
            .andExpect(status().isNotFound());
        for (String suffix : List.of("/trash", "/restore", "/photos/unknown/remove")) {
            mvc.perform(write("/api/entries/" + entryId + suffix, Map.of("version", 0))).andExpect(status().isNotFound());
        }
        for (String path : List.of("/api/stages/" + stageId, "/api/entries/" + entryId)) {
            mvc.perform(write(path + "/reflections", Map.of("body", "Attempt", "submissionKey", UUID.randomUUID().toString())))
                .andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/home").with(user(owner))).andExpect(status().isOk())
            .andExpect(jsonPath("$.stages", hasSize(0))).andExpect(jsonPath("$.recentEntries", hasSize(0)));
    }

    @Test void reflectionsRetryOnceAndTrashRestoreRetainsPrivateRecord() throws Exception {
        String id = entryFixture(owner), key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(write("/api/entries/" + id + "/reflections", Map.of("body", "Synthetic reflection", "submissionKey", key)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reflections", hasSize(1)));
        }
        mvc.perform(get("/api/home").with(user(owner))).andExpect(status().isOk())
            .andExpect(jsonPath("$.latestReflection.body", is("Synthetic reflection")));
        mvc.perform(write("/api/entries/" + id + "/trash", Map.of("version", 0))).andExpect(status().isNoContent());
        mvc.perform(get("/api/entries/" + id).with(user(owner))).andExpect(status().isNotFound());
        mvc.perform(get("/api/entries/" + id).with(user(owner)).param("trash", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.entry.deleted", is(true))).andExpect(jsonPath("$.reflections", hasSize(1)));
        mvc.perform(get("/api/home").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.latestReflection").isEmpty());
        mvc.perform(get("/api/entries").with(user(owner)).param("trash", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(write("/api/entries/" + id + "/restore", Map.of("version", 0))).andExpect(status().isConflict());
        mvc.perform(write("/api/entries/" + id + "/restore", Map.of("version", 1))).andExpect(status().isNoContent());
        assertThat(service.entry(owner, id, false).version()).isEqualTo(2);
        assertThat(service.reflections(owner, null, id)).hasSize(1);
    }

    @Test void stageReflectionsAndBoundedFilteredPagesMatchContract() throws Exception {
        Forms.StageForm form = new Forms.StageForm(); form.setTitle("Synthetic chapter");
        String stage = service.saveStage(owner, null, form);
        for (int i = 0; i < 22; i++) {
            Forms.EntryForm entry = new Forms.EntryForm(); entry.setBody("Fixture searchable " + i); entry.setStageId(stage);
            entry.setOccurredOn(java.time.LocalDate.of(2026, 2, 8)); entry.setHighlight(true); entry.setCategory("GROWTH");
            service.saveEntry(owner, null, entry, null);
        }
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(write("/api/stages/" + stage + "/reflections", Map.of("body", "Stage reflection", "submissionKey", key)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reflections", hasSize(1)))
                .andExpect(jsonPath("$.entries", hasSize(20)));
        }
        mvc.perform(get("/api/entries").with(user(owner)).param("year", "2026").param("category", "GROWTH")
            .param("stageId", stage).param("highlight", "true").param("q", "searchable"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(20)))
            .andExpect(jsonPath("$.items[0].entry.body", startsWith("Fixture")))
            .andExpect(jsonPath("$.page", is(0))).andExpect(jsonPath("$.hasNext", is(true)));
        mvc.perform(get("/api/entries").with(user(owner)).param("page", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.hasNext", is(false)));
        mvc.perform(get("/api/home").with(user(owner))).andExpect(status().isOk())
            .andExpect(jsonPath("$.stages", hasSize(1))).andExpect(jsonPath("$.recentEntries", hasSize(3)));
        mvc.perform(get("/api/stages").with(user(owner))).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/review").with(user(owner)).param("year", "2026")).andExpect(status().isOk())
            .andExpect(jsonPath("$.year", is(2026))).andExpect(jsonPath("$.years", contains(2026)))
            .andExpect(jsonPath("$.total", is(22))).andExpect(jsonPath("$.highlights", is(22)))
            .andExpect(jsonPath("$.stageCount", is(1))).andExpect(jsonPath("$.entries", hasSize(20)))
            .andExpect(jsonPath("$.categoryCounts", hasSize(6)));
    }

    @Test void apiExportIsCsrfProtectedOwnerScopedAndHasNoCredentials() throws Exception {
        String id = entryFixture(owner); entryFixture("foreign-" + owner);
        mvc.perform(post("/api/export").with(user(owner)).header("X-Archive-Account", owner)).andExpect(status().isForbidden()).andExpect(jsonPath("$.message", not(emptyString())));
        MvcResult result = mvc.perform(post("/api/export").with(user(owner)).header("X-Archive-Account", owner).with(csrf())).andReturn();
        if (result.getRequest().isAsyncStarted()) result = mvc.perform(asyncDispatch(result)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).isEqualTo("application/zip");
        List<String> paths = new ArrayList<>(); StringBuilder contents = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                paths.add(entry.getName()); contents.append(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(paths).contains("entries/" + id + ".json");
        assertThat(paths.stream().filter(path -> path.startsWith("entries/") && path.endsWith(".json"))).hasSize(1);
        assertThat(contents.toString()).doesNotContain("password_hash", "synthetic-password-only", "foreign-" + owner);
    }

    private JsonNode node(ResultActions result) throws Exception { return node(result.andReturn()); }
    private JsonNode node(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }
    private MockHttpServletRequestBuilder write(String path, Object body) throws Exception {
        return post(path).with(user(owner)).header("X-Archive-Account", owner).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
    }
    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder entryPost(String path, String key) {
        var request = multipart(path).param("body", "Synthetic API body").param("submissionKey", key).param("category", "DAILY");
        request.with(user(owner)).header("X-Archive-Account", owner).with(csrf()); return request;
    }
    @Test void folioAndShortcutsStayPrivateAndExcludeTrash() throws Exception {
        var date=java.time.LocalDate.now().minusYears(4);
        Forms.EntryForm form=new Forms.EntryForm();
        form.setTitle("Book 100%");
        form.setBody("Private text");
        form.setPrecision("DAY");
        form.setOccurredOn(date);
        form.setHighlight(true);
        String id=service.saveEntry(owner,null,form,null);
        String year=String.valueOf(date.getYear());
        mvc.perform(get("/api/review").param("year",year).param("include","folio").with(user(owner)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.year",is(date.getYear())))
            .andExpect(jsonPath("$.details[0].entry.id",is(id))).andExpect(jsonPath("$.entries[0].id",is(id)));
        mvc.perform(get("/api/home").with(user(owner))).andExpect(jsonPath("$.anniversaries[0].id",is(id)));
        mvc.perform(get("/api/suggestions").param("q","100%").param("day",date.toString()).with(user(owner)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$[0].id",is(id))).andExpect(jsonPath("$[0].body").doesNotExist());
        mvc.perform(get("/api/suggestions").param("q","100%").with(user("other-"+owner))).andExpect(jsonPath("$",hasSize(0)));
        mvc.perform(get("/api/suggestions").param("day",date.plusDays(1).toString()).with(user(owner))).andExpect(jsonPath("$",hasSize(0)));
        service.changeTrash(owner,id,0,true);
        mvc.perform(get("/api/suggestions").param("q","Book").with(user(owner))).andExpect(jsonPath("$",hasSize(0)));
        mvc.perform(get("/api/home").with(user(owner))).andExpect(jsonPath("$.anniversaries",hasSize(0)));
    }
    @Test void highlightRequiresCurrentOwnerAndVersionAndChangesOnlyTheFlag() throws Exception {
        String id=entryFixture(owner);
        String path="/api/entries/"+id+"/highlight";
        var update=Map.of("highlight",true,"version",0);
        mvc.perform(write(path,Map.of("highlight",true))).andExpect(status().isBadRequest());
        mvc.perform(write("/api/entries/"+entryFixture("other-"+owner)+"/highlight",update)).andExpect(status().isNotFound());
        mvc.perform(write(path,update)).andExpect(status().isOk()).andExpect(jsonPath("$.id",is(id)))
            .andExpect(jsonPath("$.highlight",is(true))).andExpect(jsonPath("$.version",is(1)));
        mvc.perform(write(path,update)).andExpect(status().isConflict());
        mvc.perform(get("/api/entries/"+id).with(user(owner))).andExpect(jsonPath("$.entry.body",is("Synthetic fixture")));
        service.changeTrash(owner,id,1,true);
        mvc.perform(write(path,update)).andExpect(status().isNotFound());
        mvc.perform(write(path,Map.of("highlight",false,"version",2))).andExpect(status().isNotFound());
    }
    private String entryFixture(String fixtureOwner) {
        Forms.EntryForm form = new Forms.EntryForm(); form.setBody("Synthetic fixture"); form.setPrecision("UNKNOWN");
        return service.saveEntry(fixtureOwner, null, form, null);
    }
    private MockMultipartFile photo() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("files", "fixture.png", "image/png", bytes.toByteArray());
    }
}
