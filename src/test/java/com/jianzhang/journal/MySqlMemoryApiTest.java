package com.jianzhang.journal;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Run the complete memory API contract against the actual production database. */
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL", matches="jdbc:mysql:.*")
class MySqlMemoryApiTest extends MemoryApiTest {
    @Test void tenThousandFragmentsNeedOnlyOneDeltaRequest() throws Exception {
        String insert="INSERT INTO fragments(id,owner,body,date_precision,submission_key) VALUES "+
            String.join(",",Collections.nCopies(100,"(?,?,?,'UNKNOWN',?)"));
        for(int batch=0;batch<100;batch++){
            List<String> args=new ArrayList<>();
            for(int i=0;i<100;i++)Collections.addAll(args,key(),owner,"合成经历 "+batch+" "+i,key());
            db.update(insert,args.toArray());
        }
        String url="/api/fragments/changes";
        long start=System.nanoTime();
        var initial=mvc.perform(get(url).with(user(owner))).andExpect(status().isOk()).andReturn();
        long cold=System.nanoTime()-start;
        var first=node(initial);
        assertThat(first.path("added").size()).isEqualTo(10000);
        start=System.nanoTime();
        var repeat=mvc.perform(get(url).param("since",first.path("cursor").asString()).with(user(owner)))
            .andExpect(status().isOk()).andReturn();
        long warm=System.nanoTime()-start;
        assertThat(node(repeat).path("added").size()).isZero();
        assertThat(node(repeat).path("reset").asBoolean()).isFalse();
        System.out.printf("Synthetic 10k MockMvc cold %d ms / %d bytes, unchanged %d ms / %d bytes%n",
            cold/1000000,initial.getResponse().getContentAsByteArray().length,warm/1000000,repeat.getResponse().getContentAsByteArray().length);
    }

    @DynamicPropertySource static void mysql(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> System.getenv("MYSQL_TEST_URL"));
        p.add("spring.datasource.username", () -> System.getenv("MYSQL_TEST_USERNAME"));
        p.add("spring.datasource.password", () -> System.getenv("MYSQL_TEST_PASSWORD"));
        p.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        p.add("spring.flyway.locations", () -> "classpath:db/mysql");
        p.add("spring.datasource.hikari.data-source-properties.connectionTimeZone", () -> "UTC");
        p.add("spring.datasource.hikari.data-source-properties.forceConnectionTimeZoneToSession", () -> "true");
    }
}
