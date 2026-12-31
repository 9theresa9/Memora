package com.jianzhang.journal;

import com.jianzhang.journal.maintenance.Maintenance;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.assertj.core.api.Assertions.*;

class MaintenanceCommandTest {
    @Test void resetPasswordIsARecognizedInteractiveOnlyCommand(){
        var env=new MockEnvironment().withProperty("journal.command","reset-password");
        assertThatThrownBy(()->new Maintenance(env,new JdbcTemplate(),new BCryptPasswordEncoder()).run(new DefaultApplicationArguments())).isInstanceOf(IllegalStateException.class).hasMessageContaining("interactive terminal");
    }
}
