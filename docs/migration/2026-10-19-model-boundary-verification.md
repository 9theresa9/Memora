# Archive model boundary verification — 2026-10-19

Approved plan: docs/superpowers/plans/2026-10-19-modular-boundaries.md, Task 1.
Base: edd6a57cfb952c7668104e5c7dd5ec814a6779ca. Branch: backend.

The original Models records, constants and label functions are moved unchanged to archive.domain.ArchiveModels. Seven direct Java consumers now import that domain type. No SQL, request validation, transaction, JSON property, route or storage algorithm changes are included. The old Models source is removed.

New ApiContractTest inspects the real Spring request mapping registry for the 44 explicit method/path pairs, exercises actual H2-backed entry/reflection responses and owner isolation, and checks CSRF and X-Archive-Account prerequisites. ArchitectureBoundaryTest uses the required JDK's jdeps to examine actual compiled domain dependencies.

Evidence (Java 21.0.7 / Maven 3.9.10; workspace dependency cache):
- RED: mvn -o -B -ntp -Dtest=ArchitectureBoundaryTest,ApiContractTest test: 4 tests; 3 contract tests pass, architecture fails because ArchiveModels.class is absent.
- GREEN: same command after extraction: 4/4 pass, 0 skipped.
- Dependency mutation: temporarily adding JdbcTemplate.class to the domain makes the gate fail on that exact forbidden dependency. The mutation is removed, then the four targeted tests are rerun.
- Full regression: mvn -o -B -ntp test: 348 total, 143 pass, 16 failures, 103 errors, 86 MySQL skipped.
- Original unchanged baseline: 344 total, 139 pass, 17 failures, 102 errors, 86 skipped. Comparing failure method names removes ProductionBundleTest (frontend now built) and adds only ApiUploadLimitTest context startup: Windows sandbox denies the Java NIO loopback connection. Other failing method names match the baseline POSIX restrictions. This is not an all-green suite.
- ApiUploadLimitTest alone reproduces java.net.SocketException: Permission denied: connect. The requested out-of-sandbox single-test run was NOT executed: automatic approval review could not complete because its selected model was at capacity. This is a review-service failure, not an unsafe-action determination.
- Targeted test output and dependency mutation evidence are retained in this plan's local .superpowers/sdd/2026-10-19-modular-boundaries workspace.

Rulings:
- Git Bash execution helpers fail in the sandbox at MSYS NtCreateDirectoryObject. Native commands preserve the same per-plan ledger and test records; risk: bookkeeping drift, no product behavior change.
- ArchUnit 1.4.1 is unavailable through the existing Maven mirror in this sandbox. Use JDK jdeps without introducing a new dependency or altering network configuration; risk: tests require a full JDK, already a build requirement.

Known outstanding work: POSIX photo/snapshot behavior, genuine MySQL 8.4 (86 skipped tests), real browser/CLI composition, media port, SQL/use-case extraction and the remaining modules. No production access, deployment, main merge, paid model invocation or remote push occurred. Read .github/workflows before commit: these branches run verification and upload synthetic test/build artifacts, not production deployment.
