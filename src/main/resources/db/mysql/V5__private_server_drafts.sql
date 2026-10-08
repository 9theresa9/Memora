-- MySQL 8.4 LTS; all DATETIME(6) values are stored in UTC.
CREATE TABLE server_drafts (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, kind VARCHAR(10) NOT NULL,
 target_id VARCHAR(36), target_version BIGINT, submission_key VARCHAR(36) NOT NULL,
 revision BIGINT NOT NULL, payload_json MEDIUMTEXT NOT NULL,
 created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL, expires_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_draft_owner FOREIGN KEY(owner) REFERENCES users(username),
 CONSTRAINT ck_draft_kind CHECK (kind IN ('entry','fragment','topic')),
 CONSTRAINT ck_draft_revision CHECK (revision>=1),
 CONSTRAINT ck_draft_target CHECK ((target_id IS NULL AND target_version IS NULL) OR (target_id IS NOT NULL AND target_version IS NOT NULL AND target_version>=0)),
 CONSTRAINT ck_draft_expiry CHECK (expires_at>updated_at AND updated_at>=created_at),
 INDEX draft_owner_expiry(owner,expires_at,updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE draft_write_limits (
 owner VARCHAR(80) PRIMARY KEY, window_started_at DATETIME(6) NOT NULL, write_count INT NOT NULL,
 CONSTRAINT fk_draft_limit_owner FOREIGN KEY(owner) REFERENCES users(username),
 CONSTRAINT ck_draft_write_count CHECK (write_count>=0 AND write_count<=60)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE draft_tombstones (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, expires_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_draft_tombstone_owner FOREIGN KEY(owner) REFERENCES users(username),
 INDEX draft_tombstone_owner_expiry(owner,expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
