-- CASE avoids H2 2.4.240 retaining the closed migration session in constant-set IN checks.
CREATE TABLE security_events (
 id VARCHAR(36) PRIMARY KEY,
 owner VARCHAR(80) NOT NULL,
 event_type VARCHAR(32) NOT NULL,
 result VARCHAR(10) NOT NULL,
 occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT security_event_type CHECK (CASE event_type WHEN 'LOGIN' THEN 1 WHEN 'LOGIN_THROTTLED' THEN 1 WHEN 'LOGOUT' THEN 1 WHEN 'SESSION_REVOKED' THEN 1 WHEN 'OTHER_SESSIONS_REVOKED' THEN 1 WHEN 'EXPORT_GENERATED' THEN 1 ELSE 0 END = 1),
 CONSTRAINT security_event_result CHECK (CASE result WHEN 'SUCCESS' THEN 1 WHEN 'FAILURE' THEN 1 ELSE 0 END = 1)
);
CREATE INDEX security_event_owner_time ON security_events(owner,occurred_at,id);
