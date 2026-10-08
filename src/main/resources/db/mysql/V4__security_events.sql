-- Security metadata only. Session handles and servlet session IDs are never persisted.
CREATE TABLE security_events (
 id VARCHAR(36) PRIMARY KEY,
 owner VARCHAR(80) NOT NULL,
 event_type VARCHAR(32) NOT NULL,
 result VARCHAR(10) NOT NULL,
 occurred_at DATETIME(6) NOT NULL,
 CONSTRAINT security_event_type CHECK (event_type IN ('LOGIN','LOGIN_THROTTLED','LOGOUT','SESSION_REVOKED','OTHER_SESSIONS_REVOKED','EXPORT_GENERATED')),
 CONSTRAINT security_event_result CHECK (result IN ('SUCCESS','FAILURE')),
 INDEX security_event_owner_time(owner,occurred_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
