package com.jianzhang.journal;

import java.nio.file.*;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class DatabaseConfigurationTest {
    @Test void productionDefaultsToMysqlAndLegacyH2IsExplicit() throws Exception {
        Properties production = new Properties();
        try(var input = Files.newInputStream(Path.of("src/main/resources/application.properties"))) { production.load(input); }
        assertThat(production.getProperty("spring.datasource.url")).startsWith("${JOURNAL_DB_URL:jdbc:mysql:");
        assertThat(production.getProperty("spring.datasource.driver-class-name")).isEqualTo("com.mysql.cj.jdbc.Driver");
        assertThat(production.getProperty("spring.flyway.locations")).isEqualTo("classpath:db/mysql");
        assertThat(production.getProperty("spring.datasource.hikari.data-source-properties.connectionTimeZone")).isEqualTo("UTC");
        assertThat(Files.readString(Path.of("src/main/resources/application-legacy-h2.properties"))).contains("classpath:db/migration", "org.h2.Driver");
    }
}
