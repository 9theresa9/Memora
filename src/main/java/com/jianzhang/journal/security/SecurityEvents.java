package com.jianzhang.journal.security;

import com.jianzhang.journal.shared.adapter.jdbc.DatabaseTime;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Fixed, owner-scoped metadata. This API cannot accept private message or request contents. */
@Service
public class SecurityEvents {
    public enum Type { LOGIN, LOGIN_THROTTLED, LOGOUT, SESSION_REVOKED, OTHER_SESSIONS_REVOKED, EXPORT_GENERATED }
    public enum Result { SUCCESS, FAILURE }
    public record Event(Type type, Result result, Instant occurredAt) {}
    public record Page(List<Event> items, int page, boolean hasNext, int retentionDays, int maxEvents) {}
    public static final int RETENTION_DAYS = 90, MAX_EVENTS = 1000, PAGE_SIZE = 20;
    private final JdbcTemplate db;
    private final Clock clock = Clock.systemUTC();
    private final boolean mysql;

    public SecurityEvents(JdbcTemplate db) {
        this.db = db;
        this.mysql = Boolean.TRUE.equals(db.execute((ConnectionCallback<Boolean>) c -> c.getMetaData().getDatabaseProductName().equals("MySQL")));
    }

    // New transaction is required when recording completion of a read-only content export.
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void record(String owner, Type type, Result result) {
        Objects.requireNonNull(type); Objects.requireNonNull(result);
        if (!lockOwner(owner)) return;
        db.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
            UUID.randomUUID().toString(), owner, type.name(), result.name(), timestamp(clock.instant()));
        prune(owner);
    }

    @Transactional
    public Page page(String owner, int requestedPage) {
        int page = Math.max(0, Math.min(requestedPage, MAX_EVENTS / PAGE_SIZE));
        if (!lockOwner(owner)) return new Page(List.of(), page, false, RETENTION_DAYS, MAX_EVENTS);
        prune(owner);
        List<Event> rows = db.query("SELECT event_type,result,occurred_at FROM security_events WHERE owner=? " +
            "ORDER BY occurred_at DESC,id DESC LIMIT ? OFFSET ?",
            (r,n) -> new Event(Type.valueOf(r.getString(1)), Result.valueOf(r.getString(2)), DatabaseTime.instant(r,3)),
            owner, PAGE_SIZE + 1, page * PAGE_SIZE);
        return new Page(rows.stream().limit(PAGE_SIZE).toList(), page, rows.size() > PAGE_SIZE, RETENTION_DAYS, MAX_EVENTS);
    }

    private boolean lockOwner(String owner) {
        if (owner == null || owner.isBlank() || owner.length() > 80) return false;
        // Serialize writes/pruning per real owner, including requests on separate application processes.
        // Unknown attempted login names must never create durable owner records.
        return !db.query("SELECT username FROM users WHERE username=? FOR UPDATE", (r,n) -> r.getString(1), owner).isEmpty();
    }

    private void prune(String owner) {
        db.update("DELETE FROM security_events WHERE owner=? AND occurred_at<?", owner,
            timestamp(clock.instant().minus(Duration.ofDays(RETENTION_DAYS))));
        List<String> excess = db.query("SELECT id FROM security_events WHERE owner=? ORDER BY occurred_at DESC,id DESC LIMIT 2147483647 OFFSET ?",
            (r,n) -> r.getString(1), owner, MAX_EVENTS);
        for (String id : excess) db.update("DELETE FROM security_events WHERE owner=? AND id=?", owner, id);
    }

    private Object timestamp(Instant instant) {
        return mysql ? LocalDateTime.ofInstant(instant, ZoneOffset.UTC) : instant.atOffset(ZoneOffset.UTC);
    }
}
