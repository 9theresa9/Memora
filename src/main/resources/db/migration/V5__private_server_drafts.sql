CREATE TABLE server_drafts (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, kind VARCHAR(10) NOT NULL,
 target_id VARCHAR(36), target_version BIGINT, submission_key VARCHAR(36) NOT NULL,
 revision BIGINT NOT NULL, payload_json CLOB NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT fk_draft_owner FOREIGN KEY(owner) REFERENCES users(username),
 -- CASE avoids H2 retaining the closed migration session in constant-set IN checks.
 CONSTRAINT ck_draft_kind CHECK (CASE kind WHEN 'entry' THEN 1 WHEN 'fragment' THEN 1 WHEN 'topic' THEN 1 ELSE 0 END = 1),
 CONSTRAINT ck_draft_revision CHECK (revision>=1),
 CONSTRAINT ck_draft_target CHECK ((target_id IS NULL AND target_version IS NULL) OR (target_id IS NOT NULL AND target_version IS NOT NULL AND target_version>=0)),
 CONSTRAINT ck_draft_expiry CHECK (expires_at>updated_at AND updated_at>=created_at)
);
CREATE INDEX draft_owner_expiry ON server_drafts(owner,expires_at,updated_at);
CREATE TABLE draft_write_limits (
 owner VARCHAR(80) PRIMARY KEY, window_started_at TIMESTAMP WITH TIME ZONE NOT NULL, write_count INT NOT NULL,
 CONSTRAINT fk_draft_limit_owner FOREIGN KEY(owner) REFERENCES users(username),
 CONSTRAINT ck_draft_write_count CHECK (write_count>=0 AND write_count<=60)
);
CREATE TABLE draft_tombstones (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT fk_draft_tombstone_owner FOREIGN KEY(owner) REFERENCES users(username)
);
CREATE INDEX draft_tombstone_owner_expiry ON draft_tombstones(owner,expires_at);
