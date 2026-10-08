# Stability harness foundation verification

Date: 2026-10-08 UTC. Scope: test-only tooling and documentation, with no production Java/Vue changes. The starting application source is local `d61f5bb06fa01b8b25b218a598b920407dbf3ed8`; source/tree publication details remain in the [release plan](stability-release-plan.md). This record is not application qualification or a stable-release decision.

## Checks actually run

| Check | Command | Result |
| --- | --- | --- |
| Harness unit/safety/contract tests | `python3 -m unittest discover -s scripts/stability/tests -v` | 37 passed, zero failures/errors; about 6.5 seconds in the final run |
| Default/example preflight | `python3 scripts/stability/run.py dry-run --profile scripts/stability/profile.example.json` | Exit 2, `BLOCKED`, `network_started=false`; no service or output directory created |
| Finite owned fake-HTTP self-test | `python3 scripts/stability/run.py smoke --execute --duration-seconds 3 --output target/stability-harness-self-test-20261008-final` | Exit 0 for the harness self-test; one acknowledged fictional write and one verified read, duplicate submission reused the existing ledger outcome |
| Evidence revalidation | `python3 scripts/stability/report.py target/stability-harness-self-test-20261008-final` | Exit 2, identical regenerated report, `BLOCKED`, `release_ready=false`, `proven_continuity_seconds=0` |
| Java regressions without MySQL | `env -u MYSQL_TEST_URL -u MYSQL_RESTORE_URL -u MYSQL_MIGRATION_TEST_URL -u MYSQL_TEST_USERNAME -u MYSQL_TEST_PASSWORD "$MAVEN" -B -ntp test` | Build success; 288 discovered, **218 executed and 70 MySQL tests skipped**, zero failures/errors |
| Frontend regressions/types/builds | `cd frontend && npm run check` | 159 tests passed; TypeScript, production build and demo build passed |
| Legacy JavaScript | `node --test src/test/js/*.test.cjs` | 10 passed, zero failures/skips |
| Production isolation | `node scripts/verify-production-build.mjs` | Passed after final frontend build: same-origin `/app/` assets and no synthetic archive bundle |
| Python syntax and whitespace | `python3 -m compileall -q scripts/stability`; `git diff --check` | Passed |

`$MAVEN` above was the already-provisioned task-local Maven wrapper, `/workspace/scratch/254197c9dd08/java-tools/mvn.sh`, using the existing isolated JDK 21 and Maven cache. The wrapper did not install or change host software. Node was 24.19.0. Existing non-failing Flyway/H2 compatibility and npm proxy-configuration warnings were present; no software upgrade was performed.

The real-MySQL, packaged HTTP and encrypted administrator CLI lanes were not rerun in this tooling task. Their earlier exact-source/CI evidence is described separately in the [release plan](stability-release-plan.md). No shared DB, actual deployment or production credentials were used. Do not interpret the skipped MySQL lanes here as passed.

## Fail-closed cases exercised

- Wrong, non-allowlisted, public, credential-bearing and ambiguous URLs; wrong HTTP/run-ownership marker; redirects; path escape; oversized responses; candidate/config/fixture hash changes; unknown/unsafe profile bounds; symlink/non-regular artifact and evidence paths.
- One in-flight operation and zero queue, global request-start spacing, bounded attempts/backoff/total requests, deadline expiry both before and after candidate validation, and an absolute fake-service connection deadline for dripped headers and bodies.
- Commit followed by lost HTTP reply reconciles the original stable key/hash without a second mutation. Unresolved writes remain uncertain; repeating an operation never manufactures another acknowledged record or hides a changed payload.
- Intent/outcome schemas, missing hashes, invalid IDs, unknown outcomes, redaction of secret keys and registered secret values, private modes and no overwrite/resume.
- Altered/truncated/duplicated/deleted evidence, changed manifest, missing end/seal, missing heartbeat, recorder gaps, clock discontinuities, app/DB restart, reused PID, host/driver changes, unresolved intent and multiple segments.
- A generated 259,200-second timestamp sequence with asserted pass flags still returns **BLOCKED**. This unit test uses synthetic timestamps and completes in seconds; it is **not 72 hours of observed runtime**.
- Missing JVM/pool/DB/observer measurements are unavailable, not zero or implicitly passing. Recovery execution raises an unsupported error rather than running a fault.

Independent read-only review found and reproduced three issues: slowly dripped requests could hold fake-service shutdown, candidate validation could consume the remaining request budget, and missing ledger hashes could match `None`. Each received a failing regression first and a verified fix. The reviewer then reran 35 tests and approved the documented non-live foundation scope. Two later focused artifact/evidence read guards brought the final passing suite to 37. A fresh-checkout parent-directory instruction was also added. Hosted CI for the new short-only workflow has not run because this work has not been pushed.

## Example evidence, not release evidence

The final sample is retained locally under ignored `target/stability-harness-self-test-20261008-final/`; accompanying dry-run/command/revalidation JSON is also under `target/`. These files are private, synthetic, and not committed or uploaded. The sample's candidate is explicitly a short text file saying it is not a Java application. Its resource samples describe the Python harness only. The report leaves every required application/release gate `NOT_VERIFIED`.

A successful self-test only establishes that this foundation's safety and evidence plumbing works for the tested synthetic contracts. It does not establish host durability, actual application uptime, capacity, authentication, database behavior, backup correctness, browser/mobile acceptance or deployment readiness.

## Actual long-run admission remains blocked

The [harness README](../scripts/stability/README.md#still-blocking-an-actual-72-hour-start) records the complete gaps: approved durable isolated host and MySQL 8.4 resources; frozen real candidate/CI/provenance; journal auth/bootstrap/mixed-workload/integrity integration; independent retained observer and evidence copies; essential JVM/Hikari/MySQL/proxy/disk collectors; measured approved baseline and budget evaluator; separate recovery/restore/rollback controllers; required desktop/mobile/accessibility/HTTPS acceptance and release review.

The earlier official-file download blocker was subsequently resolved by the separate deployment task. Its infrastructure check completed at 2026-10-08 11:26 UTC with exit 0: isolated MySQL 8.4.11 is healthy, uses an internal Docker network and persistent volume, exposes no host database port, and passed real SQL/account-scope checks without restarting the existing MySQL or Docker services. See the [updated infrastructure record](stability-release-plan.md#current-evidence-and-blockers). No credential is included here. The website is still undeployed, no 72-hour run has begun, and infrastructure readiness alone does not admit that server as a long-run environment.

No 72-hour run, scheduled service, failure injection, real server stress, network/security change, real credential provisioning, stable tag, push or deployment occurred in this task.


## Follow-up: intermittent short-test timeout

During publication review on 2026-10-08, one fresh 37-test run had a single error: the owned fake-HTTP CLI subprocess exceeded its 15-second test guard. The other 36 tests passed. Its isolated rerun passed in 2.105 seconds. That failure did not retain a stack snapshot, so its exact original cause is **not established** and is not represented as a confirmed application defect.

Investigation used eight bounded, stage-instrumented fake-service subprocesses with faulthandler snapshots. All passed in 0.33–0.47 seconds; observed maxima were about 0.004 seconds per recorder append, 0.009 seconds per local sample, 0.005 seconds per source-hash check and 0.050 seconds for service shutdown. These probes did not reproduce the original stall and are not long-run evidence.

A concrete hidden timeout mechanism was found in Python's standard `HTTPServer.server_bind`: it calls `socket.getfqdn` before the fixture's accepted-connection deadlines exist. A controlled two-second resolver delay blocked fixture construction for 2.011 seconds; the captured stack located `HTTPServer.server_bind → socket.getfqdn`. A new test that forbids resolver calls failed before the fix. The fixture now uses `TCPServer.server_bind` and its already-known literal loopback name/assigned port, eliminating that unnecessary dependency. The test then passed.

The CLI acceptance test now captures thread stack locations after ten seconds and includes them in a timeout failure. It does not dump local variables or authentication values. **The existing 15-second outer timeout, request deadlines, workload limits and fail-closed report behavior are unchanged.** The scheduling budget is still not a claimed whole-process deadline for synchronous OS/filesystem operations.

Three consecutive complete post-fix runs of `python3 -m unittest discover -s scripts/stability/tests -v` passed **38/38** in 14.406, 7.317 and 7.383 seconds. Python compilation and `git diff --check` passed. This narrow fake-service/test/doc fix did not rerun Java, Vue or genuine-MySQL acceptance; their results above remain the earlier explicitly scoped results. No live target, real DB, credentials, long run or server restart was used.


Delta review identified the same inherited resolver call in the separate threaded HTTP contract-test fixture. It received the equivalent literal bind override and a second resolver-forbidden test, observed failing before the fix and passing afterward. The final suite passed **39/39** on three consecutive runs in 8.986, 7.533 and 8.236 seconds, including the real slow-header/body deadline cases. Neither test target accepts a user-supplied remote service. The original single timeout remains unlocalized; the verified resolver hazards are removed and future timeout failures retain diagnostic stack locations instead of being silently retried or given longer deadlines.
