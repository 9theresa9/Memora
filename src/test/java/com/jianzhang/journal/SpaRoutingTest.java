package com.jianzhang.journal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class SpaRoutingTest {
    @Autowired WebApplicationContext context;
    private MockMvc mvc(){return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    @Test void appRootHasCanonicalTrailingSlash()throws Exception{
        mvc().perform(get("/app").with(user("synthetic-spa"))).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/app/"));
    }
    @Test void onlyKnownSpaPathsForwardToStaticShell()throws Exception{
        for(String path:new String[]{"/app/","/app/timeline","/app/entries","/app/chapters/new","/app/entries/valid-id"})
            mvc().perform(get(path).with(user("synthetic-spa"))).andExpect(status().isOk()).andExpect(forwardedUrl("/app/index.html"));
        for(String path:new String[]{"/app/unknown-route","/app/api/session","/app/assets/missing.js"})
            mvc().perform(get(path).with(user("synthetic-spa"))).andExpect(status().isNotFound());
    }
    @Test void memoryToolsHaveReloadableRoutesWithoutOpeningUnknownPaths()throws Exception{
        for(String path:new String[]{"/app/fragments","/app/topics","/app/topics/valid-id","/app/compare"})
            mvc().perform(get(path).with(user("synthetic-spa"))).andExpect(status().isOk()).andExpect(forwardedUrl("/app/index.html"));
        mvc().perform(get("/app/fragments/unrecognized-action").with(user("synthetic-spa"))).andExpect(status().isNotFound());
    }
}
