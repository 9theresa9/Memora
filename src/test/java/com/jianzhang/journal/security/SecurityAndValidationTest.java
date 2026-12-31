package com.jianzhang.journal.security;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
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
class SecurityAndValidationTest {
    @Autowired WebApplicationContext context;@Autowired JdbcTemplate jdbc;@Autowired PasswordEncoder encoder;@Autowired ArchiveService service;
    MockMvc mvc;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    @Test void realPasswordAuthenticationAndLogoutRequireCsrf()throws Exception{
        String username="login-"+UUID.randomUUID();jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)",username,encoder.encode("synthetic-password-only"));
        mvc.perform(post("/login").servletPath("/login").param("username",username).param("password","synthetic-password-only")).andExpect(status().isForbidden());
        MvcResult logged=mvc.perform(post("/login").servletPath("/login").with(csrf()).param("username",username).param("password","synthetic-password-only")).andExpect(status().is3xxRedirection()).andReturn();
        var session=(org.springframework.mock.web.MockHttpSession)logged.getRequest().getSession(false);assertThat(session).isNotNull();
        mvc.perform(get("/api/session").session(session)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(session.isInvalid()).isTrue();
    }
    @Test void accountAndIpLoginAttemptsAreBounded(){
        var throttle=new SecurityConfiguration.LoginThrottle(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"),ZoneOffset.UTC));
        for(int i=0;i<8;i++)assertThat(throttle.allow("u:synthetic")).isTrue();assertThat(throttle.allow("u:synthetic")).isFalse();
    }
    @Test void staticAssetsAndHealthArePublicButSignupDoesNotExist()throws Exception{
        mvc.perform(get("/healthz")).andExpect(content().string("ok"));
        mvc.perform(get("/signup").with(user("synthetic-owner"))).andExpect(status().isNotFound());
        mvc.perform(get("/login")).andExpect(header().string("Content-Security-Policy",containsString("frame-ancestors 'none'"))).andExpect(header().string("X-Content-Type-Options","nosniff"));
    }
    @Test void legacyLoginEntryRedirectsToTheBookCover()throws Exception{
        mvc.perform(get("/login")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/"));
        mvc.perform(get("/login").param("error","")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/?login=error"));
        mvc.perform(get("/login").param("logout","")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/?login=logout"));
    }
    @Test void onlyTheVueEntryPointIsServed()throws Exception{
        for(String url:List.of("/","/login?basic=1"))
            mvc.perform(get(url)).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/"));
        for(String url:List.of("/journal.css","/journal.js","/entries/new","/stages/new"))
            mvc.perform(get(url).with(user("owner"))).andExpect(status().isNotFound());
        mvc.perform(post("/login").servletPath("/login").with(csrf()).param("basic","1")
            .param("username","unknown-"+UUID.randomUUID()).param("password","synthetic-password-only"))
            .andExpect(redirectedUrl("/login?error"));
    }
    @Test void entryCannotBeAssignedToAnotherOwnersStage()throws Exception{
        Forms.StageForm form=new Forms.StageForm();form.setTitle("Private synthetic stage");
        String id=service.saveStage("stage-owner-other",null,form);
        mvc.perform(multipart("/api/entries").with(user("attacker")).header("X-Archive-Account","attacker")
            .with(csrf()).param("body","Fictional only").param("stageId",id).param("precision","UNKNOWN")
            .param("category","DAILY").param("submissionKey",UUID.randomUUID().toString()))
            .andExpect(status().isNotFound());
    }
}
