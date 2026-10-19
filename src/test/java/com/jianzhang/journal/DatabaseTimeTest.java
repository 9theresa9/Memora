package com.jianzhang.journal;

import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class DatabaseTimeTest {
    @Test void offsetAwareLegacyH2AndNaiveMysqlStyleTimestampsKeepTheirDistinctUtcRules()throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:h2:mem:time-"+UUID.randomUUID());var query=connection.createStatement();
            var rows=query.executeQuery("SELECT TIMESTAMP WITH TIME ZONE '2020-01-01 23:30:00-08:00' offset_value, TIMESTAMP '2020-01-01 23:30:00' utc_value, CAST(NULL AS TIMESTAMP) empty_value")) {
            rows.next();
            assertThat(DatabaseTime.instant(rows,1)).isEqualTo(Instant.parse("2020-01-02T07:30:00Z"));
            assertThat(DatabaseTime.date(rows,"offset_value")).isEqualTo("2020-01-02");
            assertThat(DatabaseTime.instant(rows,2)).isEqualTo(Instant.parse("2020-01-01T23:30:00Z"));
            assertThat(DatabaseTime.date(rows,"utc_value")).isEqualTo("2020-01-01");
            assertThat(DatabaseTime.instant(rows,3)).isNull();
        }
    }
}
