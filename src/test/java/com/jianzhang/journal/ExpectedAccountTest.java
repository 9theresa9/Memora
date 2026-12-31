package com.jianzhang.journal;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ExpectedAccountTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private final JsonMapper json = new JsonMapper();
    MockMvc mvc;
    String alice, bob;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        alice = "alice-" + UUID.randomUUID(); bob = "bob-" + UUID.randomUUID();
    }

    @Test void everyProtectedApiPostRequiresTheExpectedAccountIncludingExport() throws Exception {
        for (String path : List.of("/api/stages", "/api/stages/id", "/api/entries", "/api/entries/id",
            "/api/stages/id/reflections", "/api/entries/id/reflections", "/api/entries/id/trash",
            "/api/entries/id/restore", "/api/entries/id/photos/photo/remove", "/api/export")) {
            mvc.perform(post(path).with(user(alice)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("EXPECTED_ACCOUNT_REQUIRED")))
                .andExpect(header().string("Cache-Control", "no-store"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stages WHERE owner=?", Integer.class, alice)).isZero();
    }

    @Test void switchedCookieAfterIdentityCheckCannotSaveAliceDraftIntoBobAccount() throws Exception {
        MockHttpSession aliceSession = login(alice);
        mvc.perform(get("/api/session").session(aliceSession)).andExpect(jsonPath("$.username", is(alice)));
        MockHttpSession bobSession = login(bob);
        // Another tab replaced the browser cookie. Even a fresh valid CSRF token
        // for that cookie cannot turn Alice's pending draft into Bob's record.
        String token = token(bobSession);
        mvc.perform(post("/api/stages").session(bobSession).header("X-CSRF-TOKEN", token)
            .header("X-Archive-Account", alice).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("title", "Alice private draft", "submissionKey", UUID.randomUUID().toString()))))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code", is("SESSION_CHANGED")));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stages WHERE owner IN (?,?)", Integer.class, alice, bob)).isZero();
        mvc.perform(get("/api/session").session(bobSession)).andExpect(status().isOk()).andExpect(jsonPath("$.username", is(bob)));
    }

    @Test void matchingHeaderAllowsAliceAndForgedHeaderNeverSelectsBobAsOwner() throws Exception {
        String body = json.writeValueAsString(Map.of("title", "Alice fixture", "owner", bob, "submissionKey", UUID.randomUUID().toString()));
        mvc.perform(post("/api/stages").with(user(alice)).with(csrf()).header("X-Archive-Account", bob)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code", is("SESSION_CHANGED")));
        mvc.perform(post("/api/stages").with(user(alice)).with(csrf()).header("X-Archive-Account", alice)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stages WHERE owner=?", Integer.class, alice)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stages WHERE owner=?", Integer.class, bob)).isZero();
    }

    @Test void mismatchedJsonLogoutLeavesBobLoggedInAndMissingHeaderIsRejected() throws Exception {
        MockHttpSession session = login(bob);
        String token = token(session);
        mvc.perform(post("/logout").session(session).accept(MediaType.APPLICATION_JSON).header("X-CSRF-TOKEN", token)
            .header("X-Archive-Account", alice)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code", is("SESSION_CHANGED")));
        assertThat(session.isInvalid()).isFalse();
        mvc.perform(get("/api/session").session(session)).andExpect(jsonPath("$.username", is(bob)));
        mvc.perform(post("/logout").session(session).accept(MediaType.APPLICATION_JSON).header("X-CSRF-TOKEN", token))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("EXPECTED_ACCOUNT_REQUIRED")));
        mvc.perform(post("/logout").session(session).accept(MediaType.APPLICATION_JSON).header("X-CSRF-TOKEN", token)
            .header("X-Archive-Account", bob)).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test void guardDoesNotBypassCsrfChangeUnauthenticatedApiOrBreakLegacyLogout() throws Exception {
        mvc.perform(post("/api/stages").with(user(alice)).header("X-Archive-Account", alice)
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").doesNotExist());
        mvc.perform(post("/api/stages").with(csrf()).header("X-Archive-Account", alice)
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message", not(emptyString())));
        mvc.perform(get("/api/session")).andExpect(status().isUnauthorized());
        MockHttpSession session = login(alice);
        mvc.perform(post("/logout").session(session).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(session.isInvalid()).isTrue();
    }

    private MockHttpSession login(String owner) throws Exception {
        jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)", owner, encoder.encode("synthetic-password-only"));
        MvcResult result = mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", owner).param("password", "synthetic-password-only"))
            .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
    private String token(MockHttpSession session) throws Exception {
        return json.readTree(mvc.perform(get("/api/csrf").session(session)).andReturn().getResponse().getContentAsString())
            .path("token").asString();
    }
}
