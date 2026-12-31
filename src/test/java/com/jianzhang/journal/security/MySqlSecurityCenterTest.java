package com.jianzhang.journal.security;

import com.jianzhang.journal.MySqlIntegrationTest;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Execute the same session isolation and event retention contract against real MySQL. */
@SpringBootTest
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL", matches="jdbc:mysql:.*")
public class MySqlSecurityCenterTest extends SecurityCenterTest {
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry registry) {
        MySqlIntegrationTest.mysql(registry);
    }
}
