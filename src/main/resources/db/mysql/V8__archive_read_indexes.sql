-- Cover the latest entries and reflection preview. Existing Flyway checksums stay intact.
ALTER TABLE entries
    ADD INDEX entry_timeline (owner, deleted_at, occurred_on DESC, created_at DESC, id),
    DROP INDEX entry_owner_date;
CREATE INDEX reflection_latest ON reflections(owner, created_at DESC, id DESC);
