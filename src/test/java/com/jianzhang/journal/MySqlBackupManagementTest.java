package com.jianzhang.journal;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL",matches="jdbc:mysql:.*")
class MySqlBackupManagementTest extends BackupManagementTest {
    @DynamicPropertySource static void mysql(DynamicPropertyRegistry registry){MySqlIntegrationTest.mysql(registry);}
}
