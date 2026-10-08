# Vue + Spring Boot integration verification

Implementation date: 2026-10-08. This record covers the production Vue interface at `/app/`, not the public synthetic Sites preview. No deployment, production credentials or real private records are part of this integration stage. The user subsequently chose MySQL for formal production; that migration is being implemented separately. H2 evidence here is explicitly the migration-before-change baseline, not MySQL acceptance.

## Architecture verified by source and regression tests

- Production entry imports ProductionApp and the typed same-origin ApiClient. Explicit `--mode demo` selects the separate in-memory preview; no API failure falls back to demo.
- The JAR packages only frontend/dist under static/app. ProductionBundleTest and scripts/verify-production-build.mjs reject an absent/demo bundle. Docker and CI build Node assets before Maven; runtime remains Java-only.
- `/app/` and known app pages receive the public empty shell. Unknown app resources/routes remain 404. Existing Thymeleaf routes remain intact.
- API controllers derive owner exclusively from authenticated Principal and reuse ArchiveService/ExportService. There is no new DB schema, authentication controller, JWT, browser-persistent token or draft store.
- Authentication continues through Spring Security `/login` and `/logout`. JSON-aware handlers preserve the legacy redirect behavior and login throttling. API writes remain CSRF protected; clients explicitly refresh tokens after authentication changes.
- Create/append requests retain caller-supplied stable submission keys, and edits/removal/trash/restore submit read versions. Invalid input or conflict stays visible without silently overwriting records.

## Automated evidence

Final integrated-tree checks (all passed):

- `npm ci --offline` with a writable pre-populated npm cache: 45 locked packages installed.
- `npm run check`: 47 frontend tests, Vue/TypeScript checks, production build and explicit demo build.
- `node scripts/verify-production-build.mjs`: production marker, same-origin `/app/` assets, and no synthetic archive records in production JavaScript.
- Fresh Java output directory followed by `mvn -o -B -ntp verify`: 69 tests, no failures/errors/skips; executable JAR built. The offline cache lacked maven-clean-plugin, so generated target/ was removed before this complete verify run. Normal networked builds use `mvn clean verify` through build.sh/CI.
- `node --test src/test/js/*.test.cjs`: 10 legacy browser-behavior tests passed.
- `git diff --check`: passed.

Red → green evidence includes 2 initially missing SPA route tests; 2 explicit build-mode checks; production packaging gate rejecting the old demo bundle; 10 initially missing API integration behaviors plus null-version and real oversized-upload regressions; adapter and production state tests preceding their implementations. An independent backend/adapter review found no actionable correctness/security regression, with fresh API, real-container upload, legacy security/media/render and adapter tests.

## Actual HTTP and file persistence

`scripts/http-smoke.py` uses a uniquely generated synthetic account created through the actual interactive JAR command, a private temporary file database and a copied immutable JAR. It never writes credentials to the repository. The prior JAR correctly failed the new smoke at the API boundary (HTML login redirect instead of JSON 401), establishing that the check does not mistake the previous UI for the new production integration.

The real HTTP run passed production shell, login/session rotation, CSRF, stable-key creation retries, multipart photo data, date precision, feelings and append-only reflections, filters, stale edit conflicts, trash/restore, private media, photo removal, year review, streamed ZIP, logout and JVM restart persistence.

## Browser and deployment limits

Actual cloud-browser acceptance has been handed a frozen, uniquely named copy of the verified JAR plus an isolated synthetic fixture outside the repository. Desktop/narrow-screen findings will be recorded after they run. Pure state tests, HTTP checks and static CSS inspection are not browser acceptance.

Docker is unavailable in this environment, so the updated Dockerfile has not been built here. Eventual-host systemd, Nginx, TLS, resource limits and backup storage still require deployment verification. The pre-existing Flyway/H2 compatibility warning remains visible; tested migrations and backups are not a broad database certification.

## Uncertain-write retry correction

Independent review reproduced a data-loss edge: a create/append committed, its response was lost, the user revised the retained draft, and a stable-key retry returned the original saved content while the UI discarded the newer draft. The fix associates each idempotency key with an immutable attempted payload (and original photo objects), locks editing while the result is unknown, and allows an exact explicit retry. Normal validation failures remain editable. If later state nevertheless changes, the confirmed original is retained and later changes remain unsaved for review; confirmed photos are not uploaded twice. Session reauthentication retains the original retry state only for the same account. Cancellation warns that the original may already have been saved.

The added tests execute the actual ProductionApp script setup with substituted network/browser boundaries. The first red run reproduced 16 failures and 2 passing control cases; subsequent verification includes entry/chapter creates, both reflection targets, network/500/502/503 uncertainty, immutable photo replay, repeated-click protection, validation recovery and same-account reauthentication.

Final retry-fix verification: 67 frontend tests passed, including 20 actual-SFC write regressions; type checks, production/demo builds and production-bundle isolation passed. Two additional red→green regressions verify retained changes remain attached to the now-confirmed record’s edit route across session expiry and actual signIn/loadRoute, preserving text and photo counts rather than reopening an empty create form.

## Cross-window session identity correction

Independent review reproduced a second data-mixing edge: both browser windows remained visible, another window switched the shared cookie from Alice to Bob, and a lazy fresh-CSRF read could otherwise submit Alice's retained draft into Bob's account. Private API POSTs and JSON logout now require `X-Archive-Account` as a precondition matching the authenticated principal. Missing headers return 400 `EXPECTED_ACCOUNT_REQUIRED`; mismatches return 401 `SESSION_CHANGED`. The header never determines ownership, CSRF runs first, and a mismatched logout does not invalidate the other account's session. Legacy HTML routes and the login request remain compatible.

The adapter captures the already-confirmed account before any CSRF await, preserves explicit error codes, rejects stale token responses, and never automatically retries a mutation as a different account. The UI synchronously gates writes/reading while checking focus or a non-sensitive BroadcastChannel `recheck` signal. A known account change clears the former account's private view and drafts. Temporary focus checks use HTML hidden/inert attributes on the still-mounted editor, retaining file-input node identity, selected File objects and already-started uploads. Actual expiry/logout/account changes clear the private view. No authentication information or private content is broadcast or persisted in browser storage.

Regression coverage includes real-session cookie switching with valid CSRF, forged/missing preconditions, unchanged CSRF/legacy behavior, rejected logout retaining Bob's session, delayed-CSRF identity capture, simultaneous-visible-window checks, stale response generations, queued-write refusal, transport failure versus SESSION_CHANGED, and compiled-template editor/file-input retention. Full native file-dialog interaction still needs browser confirmation.

Actual cloud-browser evidence to date covers an incorrect-password attempt followed by correct login into an empty synthetic non-demo account, then synthetic chapter creation. Photo submission and the remaining interactive/mobile checks are pending; they are not counted as browser acceptance passes.

Final identity-fix aggregate run passed 84 frontend tests, 74 Java tests and 10 legacy JavaScript tests, both frontend builds, production-bundle isolation and the packaged-JAR real HTTP/JVM-restart persistence smoke. These Java/file-database results remain the explicitly labeled pre-MySQL baseline; the MySQL branch must rerun its real-database checks after merging this guard.
