package com.jianzhang.journal;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ApiContractTest {
    @Autowired WebApplicationContext context;
    @Autowired ArchiveService archive;
    private MockMvc mvc() { return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test void registeredApiOperationsMatchTheApprovedContract() throws Exception {
        var operations = new TreeSet<String>();
        context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class)
            .getHandlerMethods().keySet().forEach(mapping -> {
                for (String path : mapping.getPatternValues()) if (path.startsWith("/api/"))
                    for (var method : mapping.getMethodsCondition().getMethods())
                        operations.add(method.name() + " " + path);
            });
        try (var resource = getClass().getResourceAsStream("/contracts/api-routes.json")) {
            assertThat(resource).isNotNull();
            String[] expected = new JsonMapper().readValue(new String(resource.readAllBytes(), StandardCharsets.UTF_8), String[].class);
            assertThat(operations).hasSize(50).containsExactly(expected);
        }
    }

    @Test void nativeClientExamplesMatchAuthenticatedResponses() throws Exception {
        var json=new JsonMapper();
        var owner="example-"+UUID.randomUUID();
        var client=mvc();
        try(var stream=getClass().getResourceAsStream("/contracts/mobile-sync.json")){
            var cases=json.readTree(Objects.requireNonNull(stream)).get("cases");
            var entry=cases.get("home").get("response").get("recentEntries").get(0);
            var form=new Forms.EntryForm();
            form.setTitle(entry.get("title").asString());
            form.setBody(entry.get("body").asString());
            form.setFeelings(entry.get("feelings").asString());
            form.setPlace(entry.get("place").asString());
            form.setOccurredOn(LocalDate.parse(entry.get("occurredOn").asString()));
            form.setPrecision("DAY");
            String id=archive.saveEntry(owner,null,form,List.of());
            String sample=entry.get("id").asString();
            for(String name:List.of("home","search","folio","capacity","cards","highlight")){
                var example=cases.get(name);
                var path=java.net.URI.create(example.get("path").asString().replace(sample,id));
                var request=example.has("body")
                    ?post(path).header("X-Archive-Account",owner).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(example.get("body").toString())
                    :get(path);
                var response=client.perform(request.with(user(owner)))
                    .andExpect(status().is(example.get("status").asInt()))
                    .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
                var expected=json.readTree(example.get("response").toString().replace(sample,id));
                var actual=json.readTree(response.getContentAsByteArray());
                if(name.equals("home")){
                    // The running server uses its own calendar, unlike the fixed fixture.
                    assertThat(actual.get("recentEntries")).isEqualTo(expected.get("recentEntries"));
                    assertThat(actual.get("anniversaries").isArray()).isTrue();
                }else assertThat(actual).as(name).isEqualTo(expected);
            }
            var path="/api/entries/"+id+"/highlight";
            client.perform(post(path).with(user(owner)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
            client.perform(post(path).with(user(owner)).with(csrf()).header("X-Archive-Account","changed")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_CHANGED"));
        }
    }

    @Test void sharedPngOriginalsRoundTripWithoutAssumingOrder() throws Exception {
        var json = new JsonMapper();
        var owner = "contract-" + UUID.randomUUID();
        var client = mvc();
        try (var resource = getClass().getResourceAsStream("/contracts/photo-roundtrip.json")) {
            var sample = json.readTree(Objects.requireNonNull(resource));
            var upload = multipart("/api/entries");
            var originals = new ArrayList<String>();
            for (var encoded : sample.get("originalsBase64")) {
                originals.add(encoded.asString());
                upload.file(new MockMultipartFile(sample.get("multipartField").asString(), "test.png",
                    sample.get("mime").asString(), Base64.getDecoder().decode(encoded.asString())));
            }
            assertThat(originals).hasSize(sample.get("expectedCount").asInt()).hasSizeGreaterThanOrEqualTo(2);
            var response = client.perform(upload.param("precision", "UNKNOWN").param("body", sample.get("fragmentBody").asString())
                .param("submissionKey", UUID.randomUUID().toString()).with(user(owner))
                .header("X-Archive-Account", owner).with(csrf())).andExpect(status().isOk()).andReturn().getResponse();
            var returned = new ArrayList<String>();
            for (var photo : json.readTree(response.getContentAsByteArray()).get("photos")) {
                var media = client.perform(get("/media/{id}", photo.get("id").asString())
                    .param("download","true").with(user(owner))).andExpect(status().isOk())
                    .andExpect(content().contentType(sample.get("mime").asString())).andReturn().getResponse();
                returned.add(Base64.getEncoder().encodeToString(media.getContentAsByteArray()));
            }
            assertThat(returned).containsExactlyInAnyOrderElementsOf(originals);
        }
    }

    @Test void ownerScopedProjectionKeepsFieldsAndDateOnlyReflections() throws Exception {
        String owner = "contract-" + UUID.randomUUID();
        var form = new Forms.EntryForm();
        form.setTitle("A private entry"); form.setBody("Body"); form.setFeelings("Quiet");
        form.setOccurredOn(LocalDate.of(2026, 3, 1)); form.setPrecision("MONTH");
        String id = archive.saveEntry(owner, null, form, List.of());
        archive.reflect(owner, null, id, "Later reflection", UUID.randomUUID().toString());
        mvc().perform(get("/api/entries/" + id).with(user(owner)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$.entry.*", hasSize(17)))
            .andExpect(jsonPath("$.entry.id", is(id))).andExpect(jsonPath("$.entry.occurredOn", is("2026-03-01")))
            .andExpect(jsonPath("$.entry.precision", is("MONTH"))).andExpect(jsonPath("$.entry.version", is(0)))
            .andExpect(jsonPath("$.entry.dateLabel", is("2026 年 3 月")))
            .andExpect(jsonPath("$.reflections[0].createdAt", matchesPattern("\\d{4}-\\d{2}-\\d{2}")))
            .andExpect(jsonPath("$.entry.owner").doesNotExist());
        mvc().perform(get("/api/entries/" + id).with(user("other-" + owner))).andExpect(status().isNotFound());
    }

    @Test void writesStillRequireCsrfAndTheConfirmedAccount() throws Exception {
        String owner = "contract-" + UUID.randomUUID();
        String body = "{\"title\":\"Chapter\",\"summary\":\"\",\"ongoing\":false,\"submissionKey\":\"" + UUID.randomUUID() + "\"}";
        mvc().perform(post("/api/stages").with(user(owner)).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden());
        mvc().perform(post("/api/stages").with(user(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("EXPECTED_ACCOUNT_REQUIRED")));
        mvc().perform(post("/api/stages").with(user(owner)).with(csrf()).header("X-Archive-Account", "other")
            .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code", is("SESSION_CHANGED")));
        mvc().perform(post("/api/stages").with(user(owner)).with(csrf()).header("X-Archive-Account", owner)
            .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stage.title", is("Chapter")));
    }
}
