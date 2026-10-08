# Stability harness foundation

This is test-only Python tooling for the [reviewed stability/release plan](../../docs/stability-release-plan.md). Application runtime remains Java. **No live application workload, long-duration qualification, recovery execution or release certification is implemented or started.** No production code is changed.

The default command only validates local non-secret configuration. The one executable mode is a finite self-test that starts its **own loopback-only, in-memory fake HTTP service**, creates a random short-lived fake-service authentication value in memory, and closes that service before returning. It cannot accept an external target or application artifact. This is not journal authentication or a Java/MySQL integration test.

## Quick checks

Python 3.10+ and Linux are the supported harness environment; the local resource collector reads `/proc`. No third-party Python dependency is required. Run from the repository root:

```sh
# Local checks only, no network, no output directory. Defaults to duration zero.
python3 scripts/stability/run.py
python3 scripts/stability/run.py dry-run --profile scripts/stability/profile.example.json

# Unit, safety, failure-contract and real fake-HTTP tests. About a few seconds.
python3 -m unittest discover -s scripts/stability/tests -v

# Prepare the ignored parent directory on a fresh checkout.
mkdir -p target

# Only if you intentionally want the tiny self-test. Use a NEW output directory.
# The three seconds are a hard scheduling budget, not an observation-duration claim.
python3 scripts/stability/run.py smoke --execute --duration-seconds 3 \
  --output target/stability-smoke-001

# Re-validate its evidence. BLOCKED/exit 2 is the expected release decision.
python3 scripts/stability/report.py target/stability-smoke-001

# Optional: generate a new local private fictional corpus, with no DB/network writes.
python3 scripts/stability/fixtures.py --seed 23 --output target/stability-fixtures-001

# Read-only local sample. Defaults to this short-lived sampler's PID.
python3 scripts/stability/sample.py --disk-path target

# Planning only. No execution switches are supported.
python3 scripts/stability/recovery.py
```

`run.py smoke` without `--execute` does nothing and returns `BLOCKED`. The execute mode additionally requires a duration budget from 1 to 30 seconds and a new output path. Durations above 30, external profiles/targets, existing directories and symlinks are refused. There is no 72-hour mode, background process, systemd/tmux installer, scheduling integration, live service control, network-setting change or cleanup command.

Exit codes:

- `run.py` dry-run, `report.py` and `recovery.py`: `2` while required evidence or implementation is missing. The example deliberately has placeholder hashes and missing local artifacts.
- `run.py smoke --execute ...`: `0` means only the finite harness self-test passed. Its nested report still has `release_ready: false` and `state: BLOCKED`.
- Unit tests and fixture generation: `0` on successful completion. A failed/partial generation is retained, never silently replaced.

## What exists

- `common.py`: exact-schema validation, canonical SHA-256 hashing, conservative literal-loopback target allowlist, run-ownership marker comparison, artifact/config/fixture checks, redaction and exclusive private file creation. Artifact/evidence reads reject symlinks and non-regular files. A preflight match only verifies supplied local bytes; it does not prove deployment, source-to-JAR correspondence, environment isolation or authority to launch.
- `fixtures.py`: versioned seed-23 fictional content, fixed reference date, stable logical IDs/submission keys, 12 stages, 240 experiences, 48 fragments, 8 topics, 80 reflections, 3 draft specifications and 48 artificial 16×16 PNGs. Corpus bytes, each photo and the generator source are hashed. Chinese, emoji, empty/long/escaped text, literal search wildcards and date-precision variants are included. These are **schema-neutral specifications**, not a journal API importer or exhaustive boundary corpus. No accounts, passwords, real photographs or personal journal data are generated.
- `driver.py`: bounded HTTP contract client and sequential scheduler. One in-flight operation and zero queue, a shared minimum request-start interval, at most three read attempts with capped backoff, fixed request/response and ledger bounds, whole-request timeout including slow headers/body, and no proxies/DNS/redirects. Every request/readback/retry is counted by the workload scheduler; the one fake-service identity probe occurs separately before workload scheduling. Each mutation has an intent and one terminal ledger outcome. Writes are **never automatically resubmitted**; uncertain responses require bounded readback using the same stable key and content hash. Unreconciled writes stay `uncertain`, and repeated calls return the stored outcome without another submission. The generic contract is not the journal's idempotency/CSRF/session API.
- `fake_service.py`: an owned synthetic HTTP fixture only. It holds hashes of a maximum of 16 fictional records in memory, requires an ephemeral secret, does not log requests, and exposes no JVM/DB metrics. It is created only by explicit self-test or unit tests. Binding uses the literal loopback name directly and never calls hostname/reverse resolution.
- `evidence.py`: fresh-run-only directory, private files, exclusive creation, fsync, UTC and monotonic-relative timestamps, ordered hash chain bound to the manifest, immutable terminal seal, no resume/repair/segment merging. Interruptions preserve unsealed evidence. Hash chains detect accidental edits/gaps; they are not signatures, off-host durability or protection against a host administrator rewriting every hash.
- `sample.py`: local process PID/start ticks/host boot ID; CPU ticks, RSS/PSS when readable, thread/FD counts, host available/swap memory, OOM count and filesystem available bytes/inodes. These are counters/snapshots, not evaluated leak trends or resource budgets. A missing process, permission, unsupported field or changed identity is explicit unavailable data, never a made-up zero. The self-test samples its own Python process, not a Java app.
- `report.py`: rejects damaged/partial chains, changed manifest/candidate/config/fixture, duplicate/out-of-order records, missing terminal seal/heartbeat, gaps over the frozen limit, UTC/monotonic discontinuity, app/DB restarts, PID reuse, host/driver changes, unresolved intents/writes, duplicate ledger outcomes and multiple segments. It distinguishes observed heartbeat span from proven application continuity. It always reports zero proven qualification duration while required evidence is unavailable. It never emits `QUALIFIED` in this implementation, even for a synthetic 72-hour timestamp sequence or asserted `PASS` flags.
- `recovery.py`: separate, explicit blocked drill checklist only. The execution function refuses every call. No subprocess/signal/SQL/filesystem-destruction action is available.

## Frozen profile and target guard

`profile.example.json` has no secret fields and defaults to dry-run with zero duration. The conservative proposed live starting bounds are a global scheduled request no faster than once per 10 seconds, at most two in flight, no queue, a five-second request timeout, three maximum read attempts and a ten-second backoff cap. The current driver deliberately uses **one** in-flight operation. There is no burst implementation. Decrease the eventual load after representative calibration if needed; do not treat these settings as a performance promise.

The dedicated fake-service smoke uses a separate, clearly labeled `0.1`-second interval, one in-flight request, zero queue, maximum 20 requests, and a 0.5-second HTTP timeout. It normally finishes after a few requests, well before its time budget. This accelerated synthetic self-test is not a proposed live profile, a soak, a baseline or capacity evidence. The scheduling budget is not a whole-process timeout: source reads, fsync and local `/proc` sampling are synchronous OS calls. The CLI acceptance test keeps a separate 15-second process timeout and captures stack locations at 10 seconds for diagnosing a stall; it never turns an interrupted run into success.

Dry-run profile validation requires:

1. A single exact allowlisted `http://127.0.0.1:<unprivileged-port>` origin. No DNS names, userinfo, URL paths/query/fragment, proxy settings, public addresses, alternate loopback forms or redirects. Private HTTPS/live proxy integration is still unsupported.
2. A dedicated `stability_*` schema identifier and matching local ownership marker, including run ID, target, synthetic-only flag and frozen candidate/config/fixture hashes. **A JSON marker alone does not prove the actual DB or service is disposable.** A live adapter must independently verify those resources before any action.
3. Explicit candidate JAR and pre-sanitized effective app-config file paths and matching SHA-256 values, full non-placeholder source commit/tree strings, and the generated fixture manifest hash. Relative paths are relative to the working directory, not the profile file. Source IDs are syntax checked; Git provenance, CI, migration checksums, dependency graphs and the deployed bytes must still be independently verified.
4. No unknown profile keys or unbounded/NaN values. Hashes identify full non-secret configuration and fixture bytes. Do not put real passwords, session cookies, CSRF values, backup passphrases or tokens anywhere in a profile, URL, argv, repository, environment or output.

The self-test freezes and rechecks its synthetic artifact, public configuration, ownership marker and harness source hashes before every scheduled HTTP request. Its fake credentials exist only in that private process context and HTTP header. No real credentials are provisioned or borrowed from browser data. Future real authentication and encrypted backup flows require a reviewed private secret channel; they are not currently implemented. Redaction removes sensitive-key values and explicitly registered secret strings before chain hashing. It is not permission to log arbitrary private bodies or unregistered secrets; current driver events contain only controlled metadata and hashes.

## Evidence and report semantics

Keep outputs under an ignored `target/` directory or an approved private evidence destination outside Git. A new evidence directory is mode `0700`, files are `0600`, and existing paths are not overwritten. There is no automatic deletion, retention schedule or remote copy. An operator must separately verify storage durability, permissions and approved retention. The current workspace is not a verified durable 72-hour host.

A self-test output contains `manifest.json`, `events.jsonl`, `seal.json`, the explicitly non-application `candidate.synthetic`, `config.json`, `fixture-manifest.json`, `run-marker.json` and `report.json`. The seal covers the manifest and event chain. Rechecking referenced artifacts against frozen hashes occurs during the self-test; an external release bundle/copy checker is not implemented. An interrupted self-test may have only a prefix of these files and must not be resumed or reported complete.

Report states:

- `FAILED`: observed candidate change, app/DB restart, failed workload or invalid duplicate terminal operation.
- `INCONCLUSIVE`: partial/tampered/missing chain or seal, recorder/heartbeat gap, clock/host/driver discontinuity, multiple segments, unresolved write/intent or malformed evidence. A damaged chain takes precedence because its contents cannot be trusted.
- `BLOCKED`: internally consistent short/synthetic evidence with missing required implementation or qualification gates.
- `QUALIFIED`: **not supported**. There is no manual flag, time override or gate assertion that enables it.

The report uses a non-negotiable 259,200-second minimum and a maximum 120-second heartbeat gap. The actual planned sample cadence remains 60 seconds. Even continuous timestamps are insufficient: exact-candidate gates, read/write integrity, independently observed app/DB continuity, available essential metrics, frozen baseline bounds, recovery and manual acceptance must all be verified. The report accepts only one run/segment and never stitches shorter attempts. Unit tests manufacture timestamps to test rejection; no test sleeps or runs an application for 72 hours.

## Still blocking an actual 72-hour start

- A specifically authorized isolated durable host, capacity inventory/resource envelope, MySQL 8.4 isolation and private evidence retention. Preserve the real server's existing MySQL 5.7/Nginx/PHP. No container, DB account, service, credential, firewall or real server change is authorized by this harness.
- Immutable real JAR/assets, complete source/dependency/migration/config provenance, exact-candidate CI and verified deployment identity. No build is automatically reused as a stable release.
- Journal-aware authentication/CSRF/session handling, safe fixture bootstrap into an independently verified disposable target, full mixed workload, readback/version/relation/photo/export integrity, correct expected-negative classification and mutation cadence.
- An independent durable observer that survives driver failure, real application and DB PID/start/boot/uptime/restart identities and periodic verified copies to an approved separate destination.
- Essential JVM heap/post-GC/GC, Hikari, MySQL lock/query/pool, proxy and storage-growth collection through an approved local-only method. The sampler opens no JMX, metrics or database port and never changes privileges. Missing evidence remains a blocker.
- Measured calibration/warm-up/cooldown and approved frozen numeric latency/error/leak/resource/disk-reserve bounds, with a validated report evaluator. There is no fabricated default budget or pass based only on `/healthz`.
- Separately approved/implemented failure, restart, database-loss, quota, full backup/restore and rollback controllers. No drill contributes to uninterrupted duration. No real passphrase handling or restore is implemented here.
- Required Windows Chromium/Edge and real iOS Safari/photo-picker, accessibility, production HTTPS/cookie/privacy and remaining requirements acceptance; zero unresolved blocker/high defects and an explicit release review.

Existing `scripts/http-smoke.py`, `scripts/encrypted-cli-smoke.py`, `scripts/mysql-ci.sh` and application suites remain short-run prerequisites, not this soak. **Do not run `mysql-ci.sh` or fixture-clearing acceptance against a soak DB.** No long run should begin until these gaps are implemented, reviewed, short-piloted and the environment/authority is confirmed. No stable tag, push or deployment follows from a successful harness self-test.

## Verification record

See the [dated checks and limitations](../../docs/stability-harness-verification.md). The separate short-only CI workflow runs the Python contracts; it does not schedule or authorize qualification.
