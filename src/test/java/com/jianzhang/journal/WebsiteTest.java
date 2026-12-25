package com.jianzhang.journal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

@SpringBootTest
class WebsiteTest {
    @Autowired WebApplicationContext context;
    MockMvc mvc;
    @BeforeEach void setup() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }
    @Test void loginOpensTheBookCoverAndBasicAccessRetainsRealForm() throws Exception {
        mvc.perform(get("/login")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/"));
        mvc.perform(get("/login").param("basic","1")).andExpect(status().isOk())
            .andExpect(content().string(containsString("简章")))
            .andExpect(content().string(containsString("name=\"_csrf\"")))
            .andExpect(content().string(containsString("name=\"password\"")));
    }
    @Test void authenticatedOwnerCanOpenLifeStageForm() throws Exception {
        mvc.perform(get("/stages/new").with(user("synthetic-owner"))).andExpect(status().isOk()).andExpect(content().string(containsString("阶段")));
    }
    @Test void stageMutationsRequireCsrf() throws Exception {
        mvc.perform(post("/stages").with(user("synthetic-owner")).param("title","Synthetic stage")).andExpect(status().isForbidden());
    }
    @Test void anonymousCannotReadNotebook() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection());
    }
}
