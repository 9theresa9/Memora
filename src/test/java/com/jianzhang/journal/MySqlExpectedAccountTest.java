package com.jianzhang.journal;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Repeat the complete cross-window identity/CSRF/owner contract on the real MySQL schema. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL", matches="jdbc:mysql:.*")
class MySqlExpectedAccountTest extends ExpectedAccountTest {
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry registry) {
        MySqlIntegrationTest.mysql(registry);
    }
}
