# Safety and recovery verification

Verified locally on 2026-10-08, using synthetic accounts and content only. This is source/build acceptance, not evidence that a real server has been deployed or that real offsite backups exist.

## Delivered scope

- Existing settings page: owner-scoped live sessions, real selected/other-session invalidation and fixed-code security history. Public handles are unrelated to servlet cookie values.
- Owner-only readable export generation history. A generated ZIP is not proof of browser delivery, offsite storage or a successful full-system restore.
- Trusted offline administrator encryption: AES-256-GCM, authenticated bounded header, PBKDF2-HMAC-SHA256 with 600,000 iterations and interactive passphrases. No web full-database endpoint or persistent user encryption key.
- Typed server text drafts for experiences, fragments and topics: explicit recovery/discard, seven-day availability, optimistic revisions, stable final submission keys, bounded autosave and target conflict checks. Photos/authentication fields are excluded.
- Logical snapshot v3: security events, typed drafts with original expiry, content-free discard tombstones and export-generation history, alongside existing content. V1/V2 layouts remain unchanged and can restore into an empty current database. Active sessions and operational rate-limit rows are excluded; an occupied target is never overwritten.

## Final automated results

- Java `clean verify`: **288 tests passed**, zero failures, errors or skips.
- This total includes **70 genuine MySQL tests**, run against the official MySQL **8.4.11** binary over loopback TLS; no H2 substitution.
- Frontend `npm run check`: **159 tests passed**, TypeScript checking, production build and separate demo build passed.
- `node --test src/test/js/*.test.cjs`: **10 tests passed**.
- `node scripts/verify-production-build.mjs`: production `/app/` assets are same-origin and contain no synthetic archive bundle.
- `scripts/http-smoke.py`: passed separately on **MySQL and explicit legacy H2**, using an immutable production JAR.
- `scripts/encrypted-cli-smoke.py`: **12 packaged interactive CLI checks passed** using real PTY prompts. No synthetic secret was echoed or saved; its private databases, driver copy and encrypted fixture were removed.
- Diff whitespace checks and Python compilation passed.

The local Java toolchain was Corretto 21 and Maven 3.9.16. The JVM ran in a non-UTC timezone (+08); actual MySQL draft creation/update times were checked against absolute UTC instants, not merely against each other.

The immutable HTTP/CLI acceptance JAR had SHA-256 `2560adf8abf0ed27b4e74eeea6508dc16557201409fc114e6b8f42669fc6cf58`. The final clean rebuild has identical archive entry names and byte contents; only ZIP packaging metadata differs.

## CI connection-cap correction

The first hosted Java run for the published safety/recovery tree exposed a test-resource limit that the earlier local run had masked. CI's disposable MySQL server used the checked-in 30-connection cap; the restored local test runtime had allowed 40. Seven distinct Spring MySQL test contexts retained five-connection pools in the context cache. The hosted run therefore reported 18 initialization errors from exhausted connections, rather than failed application assertions.

The correction is test-only: each of the seven MySQL Spring test classes now closes its context after that class. The application pool remains five connections, the checked-in MySQL configuration is unchanged, and all concurrency tests remain enabled. Seven new lifecycle regressions use real Spring cache metadata/listeners and a real Hikari/H2 pool to verify context eviction and pool shutdown; all seven failed before the annotations and passed afterward.

The complete local lane was rerun with MySQL explicitly limited to **30 connections**, matching CI. It passed **288 tests, including all 70 genuine-MySQL tests, with zero failures, errors or skips**. MySQL reported **Max_used_connections=7**; after the Java process finished, **Threads_connected=1**, representing the status query itself. The temporary test-cap override did not change any real server or persisted runtime configuration. Independent review found no blocker in the fix.

The correction changes no shipped application classes or resources. The new clean-built JAR has exactly the same archive entry names and contents as the immutable HTTP/CLI-tested JAR described above. Hosted CI for the correction must still be checked separately after publication.

## Important exercised paths

- Actual independent servlet cookies; opaque current/other-session listing; owner isolation; revoking another session denies its backend requests while preserving current CSRF; self-revocation logs out. Data survives a JVM restart while old sessions do not.
- Fixed event schema and redaction; 90-day history visibility, 1,000-row owner cap and 20-row pages; concurrent updates; exact login username normalization; throttled bursts aggregate to one event per account/window instead of flooding the database or evicting history.
- Encrypted round-trip, independent random salt/nonce, malformed authenticated headers, hostile KDF work, wrong passphrases, ciphertext corruption/truncation, authenticated inner checksum failure, atomic destination races, no overwrite and private permissions. Verification on an occupied source does not apply a restore, even when an apply flag is supplied.
- Full snapshot v1/v2/v3 compatibility, partial schemas, private draft relationship validation, repeated final submission keys across independent drafts, tombstones, out-of-range times and transaction rollback after a late insert failure. Genuine MySQL encrypted round-trip includes all v3 durable records.
- Owner-scoped active draft export, no account hashes/other-owner data, malformed draft rejection, truthful byte counts/history and concurrent exports without nested-transaction connection starvation.
- Draft expiry, exact retry, changed stale revision, concurrent writers, capacity/rate bounds, converted/deleted/missing/submitted targets and content-free tombstones preventing delayed initial-save resurrection.
- Recovery across refresh and same-account reauthentication, cross-account clearing, immutable uncertain attempts, durable pre-submit checkpoints and lost-photo provenance. A recovered photo attempt cannot silently become a text-only retry after reauthentication or rebasing.
- Stale discard cannot delete an unseen newer draft. Recovery/discard does not erase text or files entered after confirmation; interrupted discard reopens safely.

Independent review completed without remaining blocking findings on the frozen production source. The final complete MySQL suite and both packaged HTTP lanes ran after the fixes.

## Repeating the checks

Build both frontend modes with `npm run check` in `frontend/`. Then use `scripts/mysql-ci.sh` for a disposable Docker-backed MySQL lane, or provide the documented explicit disposable MySQL test variables and run `mvn -B -ntp clean verify`. Test databases must never contain real data.

Run `python3 scripts/http-smoke.py target/personal-journal-2.0.0.jar --database legacy-h2`. For MySQL HTTP acceptance, use only the script's explicitly guarded disposable loopback `journal_restore` schema.

Run `python3 scripts/encrypted-cli-smoke.py --jar target/personal-journal-2.0.0.jar --java /path/to/java --report /private/test-report.json`. It creates only isolated temporary H2 fixtures and refuses on any failed assertion. Java CI includes this check and retains its separate real-MySQL and legacy HTTP lanes.

## Remaining operational limits

- No real server, HTTPS/firewall/database access setting, backup schedule, cloud storage or user backup passphrase was configured by this work. Deployment and real restore rehearsal require separate operator review and authorization.
- Sessions are process-local and already-running requests may finish; restart requires login. Multiple application instances need a separate shared-session design.
- Security/export histories are pruned on owner use; expired drafts are hidden immediately and their physical rows are cleaned on later writes. No periodic cleanup job is configured. Snapshot copies retain their historical contents until the operator deletes them.
- Server drafts are text only. Chapters and new reflections remain page-memory drafts. Refresh loses unuploaded photo files; uncertain photo submissions require explicit result/photo reconciliation. Same-account reauthentication may leave an additional recovery copy, bounded by the owner quota.
- Encrypted tooling is POSIX-only, needs temporary disk space (roughly three inner-ZIP sizes for backup; two plaintext copies plus source during restore), and makes no fsync/power-loss durability or secure-erasure claim. A forced crash can leave private temporary files. Forgotten passphrases cannot be recovered by the website.
- H2 2.4.240 emits Flyway's upstream compatibility warning. New H2 enum checks use equivalent CASE allowlists to avoid its closed migration-session constant-set issue; migrate/reopen and full HTTP/restart regressions pass. MySQL checks remain unchanged.
- Full manual browser/mobile/photo-picker acceptance of the new UI and hosted CI for the new commit are not claimed by these local results. Docker itself was not used locally; the genuine MySQL binary lane was run directly.
