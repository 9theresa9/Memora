# MySQL migration verification

Verification uses synthetic data only. No real server, account, archive or public database port was modified. MySQL 8.4.11 Community Server runs natively in a private disposable directory, bound only to 127.0.0.1:33306, with TLS required and its generated CA verified by Connector/J.

## Verified (2026-10-08, final identity-guard integration)

- Original legacy Java baseline: 54 tests passed.
- MySQL implementation before Vue merge: complete Java suite, 67 tests passed with no skips, including actual MySQL tests.
- Real MySQL migrations and JDBC: Unicode/emoji, case-sensitive owner isolation, date/day/month/year/unknown precision and filtering, null-date ordering, dates from year 1 to 9999, DATETIME(6) microseconds beyond 2038, sanitized photo persistence, idempotent concurrent create and optimistic concurrent edit conflict.
- Full MySQL backup/restore and explicit H2→MySQL transfer: all application columns compared, including hashes, trash, versions, tokens, timestamps and byte-exact 8 MiB photo data. No overwrites; default dry-run leaves application data empty.
- Snapshot failure cases: corruption/checksum, manifest count mismatch, occupied target and SQL insertion failure with complete rollback. Final snapshot mode 0600; temporary directory mode 0700.
- Independent reviewer additionally exercised concurrent same-path publication, six 8 MiB photos with byte-exact restore, cleanup and rejection of a seven-photo invalid source.
- Export streaming regression reproduced real Connector/J buffered row behavior, then passed after selecting MySQL streaming. The test asserts actual dynamic result rows and every byte of six photos in the resulting ZIP.

## Combined build and HTTP acceptance

After integrating the Vue retry fix and cross-window account-identity guard, all of the following passed in one sequence:

- Frontend: 84 tests, no failures/skips; TypeScript check; production and demo builds; production bundle isolation.
- Legacy progressive-enhancement JavaScript: 10 tests, no failures/skips.
- `mvn clean verify`: **93 tests, 0 failures, 0 errors, 0 skipped**. The opt-in MySQL tests ran against genuine MySQL 8.4.11, alongside the explicit H2 compatibility suite. Five additional genuine-MySQL tests cover the full account-identity/CSRF contract, including swapped authenticated sessions, forged owner headers and protected logout.
- Real HTTP acceptance against MySQL: interactive synthetic owner setup, login/session rotation, CSRF rejection, missing/mismatched account-identity rejection, protected logout, production Vue shell, create retry, partial dates, feelings/reflections, multipart sanitized photo, search/filtering, stale edit conflict, trash/restore and media isolation, removal, annual review, private content ZIP, logout, complete JVM stop/start and persisted data.
- The same HTTP acceptance passed again with the explicit `dev,legacy-h2` profile.
- Packaged CLI migration passed independently: an explicit read-only H2 copy was exported without changing its SHA-256; the ZIP was mode 0600; default MySQL restore dry-run left the target empty; explicit apply preserved owner, text, reflection and exact photo bytes.
- `git diff --check`, shell syntax and Python compilation checks passed. H2 V1/V2 SQL files remain byte-for-byte unchanged; the Vue Maven resource packaging remains preserved.

Built JAR SHA-256 for this baseline: `6d97c24b1354f67d03f3ab5561679aa0378dfe2aa9951df147aeabd7513b7b89`.

The final account guard requires `X-Archive-Account` on protected API POST requests and JSON logout. It validates the confirmed account against the authenticated principal; the header never supplies record ownership. Legacy HTML forms and login retain their existing contract.

## Boundaries

Docker is unavailable in this executor. Native MySQL runtime verifies the actual database engine and JDBC behavior; Docker/Compose files and the Docker CI launcher have not been executed here. Shell/Python syntax checks and Compose/workflow YAML parsing passed. The official [mysql:8.4.11 tag](https://hub.docker.com/v2/repositories/library/mysql/tags/8.4.11) was independently confirmed active for amd64/arm64, but these checks are separate from a real Docker run. Hosted GitHub Actions have not run for these local, unpushed commits. No deployment or migration of real historical data has been performed. H2 tests remain explicitly labeled compatibility tests.
