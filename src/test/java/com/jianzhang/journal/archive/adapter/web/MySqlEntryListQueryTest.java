package com.jianzhang.journal.archive.adapter.web;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL", matches="jdbc:mysql:.*")
class MySqlEntryListQueryTest extends EntryListQueryTest {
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
