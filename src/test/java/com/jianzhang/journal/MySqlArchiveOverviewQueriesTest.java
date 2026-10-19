package com.jianzhang.journal;

import java.time.LocalDateTime;
import java.sql.SQLIntegrityConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Same behavioral assertions on actual MySQL; no H2 substitution. */
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL",matches="jdbc:mysql:.*")
class MySqlArchiveOverviewQueriesTest extends ArchiveOverviewQueriesTest {
    @Override protected void legacyCrossOwnerReflection(String owner,String stage,String entry,String body,LocalDateTime created){
        // MySQL's existing composite owner FK prevents the inconsistent legacy rows H2 permits.
        assertThatThrownBy(()->reflection(owner,stage,entry,body,created)).isInstanceOf(DataIntegrityViolationException.class)
            .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class).hasMessageContaining("fk_reflection_");
    }
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",()->System.getenv("MYSQL_TEST_URL"));
        p.add("spring.datasource.username",()->System.getenv("MYSQL_TEST_USERNAME"));
        p.add("spring.datasource.password",()->System.getenv("MYSQL_TEST_PASSWORD"));
        p.add("spring.datasource.driver-class-name",()->"com.mysql.cj.jdbc.Driver");
        p.add("spring.flyway.locations",()->"classpath:db/mysql");
        p.add("spring.datasource.hikari.data-source-properties.connectionTimeZone",()->"UTC");
        p.add("spring.datasource.hikari.data-source-properties.forceConnectionTimeZoneToSession",()->"true");
    }
}
