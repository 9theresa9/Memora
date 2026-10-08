# Memory feature verification

Date: 2026-10-08. This verification uses synthetic accounts and records only. There is no deployment, real-data migration, public database, or change to a user computer.

## Source and review

- Recovered all 137 baseline files and verified tree `0966859d9ce148d5894b3b82be1b1f590202c1a6` and commit `1bde862758562b1fb564f9091f5683a384cbbac5` exactly before editing.
- H2 V1/V2 and MySQL V1 remain byte-for-byte unchanged; all new schema changes are additive V3 migrations.
- Shared light-blue presentation components and explicit synthetic demo come from preview source `306f1f002f8d3e44d817b4f30aa63349b513f88f`. Production imports the shared presentation only; preview adapters have no live API transport.
- Independent review covered owner isolation, transaction boundaries, conversion idempotency, ordered topic references, snapshot compatibility and production privacy/retry flows. Its two recovery findings were corrected and re-reviewed with 34 focused tests and an additional duplicate-photo recovery harness. No material finding remained.

## Final automated results

- Frontend: `npm test` passed **115 tests**, zero failures/skips. Vue/TypeScript checks and production/demo builds passed.
- Production bundle verification passed: same-origin `/app/` assets, explicit production marker, no synthetic archive dataset. Demo safety tests verify no live network transport, login form or browser-persisted drafts.
- Java: `mvn -o -B -ntp clean verify` passed **155 tests**, zero failures/errors/skips, and produced the executable JAR. The run used genuine MySQL Community Server **8.4.11** with TLS verification, alongside explicit H2 compatibility tests. All 25 tests in MySQL-specific classes ran.
- Legacy progressive-enhancement JavaScript: **10 tests passed**.
- `git diff --check`, shell syntax and Python compilation passed.

New coverage includes owned/foreign IDs, CSRF and expected-account guards, version conflicts, exact and different-key conversion retries, concurrent conversion, source/photo preservation, explicit transaction failures after child writes, ordered topic replacement, unavailable trash references, v2 snapshots and readable export, exact v1 compatibility, private permissions, checksum/relationship/limit rejection and non-destructive restore.

The final snapshot suite has 37 focused cases. Genuine-MySQL snapshot tests verify byte-exact 8 MiB fragment photos, all new columns/links, legacy read-only H2 v1 transfer, occupied-target rejection and rollback after a target constraint failure.

## Real HTTP and restart acceptance

`scripts/http-smoke.py` passed independently with both `--database mysql` and `--database legacy-h2` against the final packaged application. It creates only a disposable synthetic account through interactive setup, uses real HTTP sessions, and stops/restarts the JVM.

Verified: login/session rotation; CSRF and expected-account rejection; production shell; entry creation/editing; partial and unknown dates; append-only reflections; sanitized multipart photos; search, highlights and annual review; stale edits; recoverable trash/restore and media denial; fragment photo conversion with preserved source and exact bytes; repeat conversion without duplicates; multiple ordered topics referencing the same experiences; transparent trash references; owner content ZIP v2; logout; and persisted fragments, photos, topic order and reflections after restart.

Final packaged JAR SHA-256: `9de90a69ffb8fae6501fd99f08029ab413ed7887eb6a7f18e3c9757bbcd88e58`.

## Recovery regressions

New and edited fragment/topic requests retain immutable attempted payloads. A lost response to a committed edit no longer traps a stale-version retry: users can read the current server version without writing and explicitly choose how to continue. Original text/order stays in memory. Potentially uploaded files are held separately for per-file decisions, with Save blocked until those decisions are made. If the request never committed and the version is unchanged, files remain attached to the still-valid version. Tests verify both outcomes without duplicate photos.

A conversion whose successful response was lost remains visibly resolvable after same-account login discovers the existing linked experience. It never silently creates a replacement or drops the pending form.

## Environment corrections and boundaries

The first combined run exposed connection exhaustion in the disposable MySQL runtime: test resources shadowed production's five-connection Hikari limit, so three cached test contexts each allocated the library default ten connections. The test configuration now explicitly matches production's limit. The final full run passed without changing a server/global security setting.

After all tests passed, an initial offline packaging attempt lacked several official Maven Central plugin dependencies. They were fetched through the normal Maven workflow, then the complete clean-verify run passed. These were toolchain/test-environment failures, not silently omitted checks.

Headless Chromium could not launch in the restricted executor because its Unix process-singleton socket was denied. No workaround or security relaxation was attempted. That optional experiment is not part of the committed smoke script and is not reported as a browser pass. Supported cloud-browser text-only acceptance uses a separate private fixture; desktop results can be appended once observed. Mobile and browser photo-picker acceptance remain unverified here; responsive CSS and non-browser tests do not replace them.

Docker/Compose and hosted GitHub Actions were not run in this local verification. The Docker CI cleanup now includes the new tables in foreign-key order. Public Sites remains a synthetic preview; the production private API is not connected to it.
