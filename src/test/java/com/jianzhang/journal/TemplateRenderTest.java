package com.jianzhang.journal;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class TemplateRenderTest {
    @Autowired WebApplicationContext context;
    @Test void allEmptyScreensRenderWithoutTemplateErrors()throws Exception{
        MockMvc mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();Path directory=Path.of("target/rendered-pages");Files.createDirectories(directory);
        Map<String,String> pages=Map.of("home","/","login","/login?basic=1","entry-form","/entries/new","stage-form","/stages/new","timeline","/entries","trash","/trash","review","/review?year=2031","settings","/settings");
        for(var page:pages.entrySet()){
            String html=mvc.perform(get(page.getValue()).with(user("empty-synthetic-owner"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();Files.writeString(directory.resolve(page.getKey()+".html"),html);
        }
    }
}
