package com.jianzhang.journal;

import com.jianzhang.journal.security.SecurityEvents;

import java.time.OffsetDateTime;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

/** Legacy/offline tools close Flyway's migration connection before opening a new JDBC connection. */
class SecurityCenterMigrationTest {
    private JdbcTemplate migratedDatabase() {
        String url = "jdbc:h2:mem:security-migration-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        var dataSource = new DriverManagerDataSource(url, "journal", "");
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        // DriverManagerDataSource has no pool: every update below uses and closes a fresh connection.
        return new JdbcTemplate(dataSource);
    }

    @Test void securityEventChecksAcceptFixedCodesAndRejectArbitraryStringsAfterMigrationConnectionCloses() {
        JdbcTemplate db = migratedDatabase();
        OffsetDateTime at = OffsetDateTime.parse("2026-10-08T00:00:00Z");
        for (SecurityEvents.Type type : SecurityEvents.Type.values()) {
            for (SecurityEvents.Result result : SecurityEvents.Result.values()) {
                assertThat(db.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
                    UUID.randomUUID().toString(), "synthetic-owner", type.name(), result.name(), at)).isEqualTo(1);
            }
        }
        for (String bad : List.of("unknown", "login", "Private body")) {
            assertThatThrownBy(() -> db.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
                UUID.randomUUID().toString(), "synthetic-owner", bad, "SUCCESS", at))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("SECURITY_EVENT_TYPE");
            assertThatThrownBy(() -> db.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
                UUID.randomUUID().toString(), "synthetic-owner", "LOGIN", bad, at))
                .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test void draftKindCheckAcceptsAllowedKindsAndRejectsOthersOnFreshConnections() {
        JdbcTemplate db = migratedDatabase();
        db.update("INSERT INTO users(username,password_hash) VALUES('synthetic-owner','synthetic-only')");
        for (String kind : List.of("entry", "fragment", "topic")) assertThat(insertDraft(db, kind)).isEqualTo(1);
        for (String bad : List.of("unknown", "password", "ENTRY"))
            assertThatThrownBy(() -> insertDraft(db, bad)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_DRAFT_KIND");
    }

    private int insertDraft(JdbcTemplate db, String kind) {
        OffsetDateTime at = OffsetDateTime.parse("2026-10-08T00:00:00Z");
        return db.update("INSERT INTO server_drafts(id,owner,kind,submission_key,revision,payload_json,created_at,updated_at,expires_at) " +
            "VALUES(?, 'synthetic-owner', ?, ?, 1, '{}', ?, ?, ?)",
            UUID.randomUUID().toString(), kind, UUID.randomUUID().toString(), at, at, at.plusDays(7));
    }
}
