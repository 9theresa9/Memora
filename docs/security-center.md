# Account security center

The settings security center lists authenticated servlet sessions in the current application process. Each public `handle` contains 192 random bits independent of the cookie/session ID; it is useful only with an authenticated same-owner request. The server keeps references to the actual `HttpSession` objects and invalidates them on revocation. Logout, expiration and session replacement remove their bindings. The registry is not saved in the database or backups and does not claim to discover sessions on another application instance. Restart clears this registry. Requests already executing at revocation may finish.

Session metadata is limited to a public handle, whether it is the current session, login/observation time and the last server-observed request time. These are not device identities. No IP addresses, user-agent strings, cookie IDs, CSRF tokens or journal contents appear in security-center responses or persisted security events.

## HTTP contract

All endpoints require authentication and use `Cache-Control: no-store`. POSTs retain the application's CSRF check and matching `X-Archive-Account` precondition. The authenticated Principal exclusively determines ownership.

- `GET /api/security/sessions` returns `{ "items": [{ "handle": "...", "current": true, "createdAt": "...Z", "lastSeenAt": "...Z" }], "processLocal": true }`.
- `POST /api/security/sessions/{handle}/revoke` returns `{ "revoked": 1, "loggedOut": false }`. Revoking the current session returns `loggedOut: true` and invalidates its authentication. An expired, missing or other-owner handle returns the same 404 response.
- `POST /api/security/sessions/revoke-others` returns `{ "revoked": 2, "loggedOut": false }`. The current session and its CSRF token remain valid. Repeating it without new sessions returns zero.
- `GET /api/security/events?page=0` returns `{ "items": [{ "type": "LOGIN", "result": "SUCCESS", "occurredAt": "...Z" }], "page": 0, "hasNext": false, "retentionDays": 90, "maxEvents": 1000 }`. Pages contain at most 20 newest-first rows; page inputs are bounded to 0–50.

Unauthenticated reads return JSON 401. Missing CSRF returns 403. Missing expected-account header on authenticated POST returns 400 / `EXPECTED_ACCOUNT_REQUIRED`; an account mismatch returns 401 / `SESSION_CHANGED`. Those rejected actions do not revoke any sessions.

## Fixed event data and retention

`security_events` stores only `id`, `owner`, `event_type`, `result`, and `occurred_at`. Event types are `LOGIN`, `LOGIN_THROTTLED`, `LOGOUT`, `SESSION_REVOKED`, `OTHER_SESSIONS_REVOKED`, and `EXPORT_GENERATED`. Results are `SUCCESS` and `FAILURE`. Both the Java writer and SQL checks restrict these codes. Failed/limited login attempts are associated only with an existing account; arbitrary attempted names do not create event histories. Login failures retain no password, IP or error content. Attempted usernames use the same whitespace trimming as authentication, preserving case for attribution. At most one throttle-event attempt is made per normalized account per 15-minute throttle window; repeated 429 responses do not write events or evict earlier history.

History visibility is limited to 90 days and 1,000 events per owner. Recording an event or reading that owner's history physically prunes older and excess rows, while a user-row database lock serializes concurrent writes/pruning for that owner. There is no background retention schedule: dormant owners' expired rows may remain physically stored until their next event/history access. This is lazy retention, not a claim of exact wall-clock deletion. Existing event metadata is durable across application restarts and can be included in the trusted administrator logical snapshot; live sessions never are.

`EXPORT_GENERATED` describes completion of the user's own content-export generation. It does not mean the download was received, copied offsite, or restore-tested. Ordinary HTTP APIs cannot retrieve administrator full-system snapshots.

## Verification

`SecurityCenterTest` exercises real login/logout through the Spring Security chain, owner isolation, opaque metadata, actual session invalidation, current-session CSRF preservation, expiration, fixed event redaction and retention/pagination. `MySqlSecurityCenterTest` inherits these tests when `MYSQL_TEST_URL` and the matching synthetic test database settings are provided. Packaged HTTP acceptance should additionally verify that replaying a revoked real servlet cookie gets 401 and restart requires reauthentication; MockMvc cannot emulate container cookie-to-session resolution.
