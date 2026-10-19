# Owner-scoped archive read port - 2026-10-19

Base1647b524, backend branch. ArchiveReadRepository defines five owner-scoped stage/entry queries with immutable EntrySearch and Optional single-row results. JdbcArchiveReadRepository contains the original SELECT statements and row mappings. ArchiveService retains the original search/year/category/stage validation order and resolves missing rows to the same ArchiveProblem404. The same JdbcTemplate participates in the existing surrounding transactions; no new transaction or read-only policy is added.

Changed production files: ArchiveService.java, archive/port/ArchiveReadRepository.java and archive/adapter/jdbc/JdbcArchiveReadRepository.java. The few direct constructors in EntryListQueryTest/MySqlPhotoRecoveryTest now explicitly supply the real adapter. No mutation SQL, submission lock, CAS, photo publication, draft conversion, snapshot or CLI code changes. Association/reflection/review queries and mutation ports remain to be extracted.

Validation uses existing Java21/Maven with the workspace cache:

- RED: ArchiveReadRepositoryTest fails compilation because the new port is missing.
- Initial context regression exposes final JdbcArchiveReadRepository incompatibility with Spring's configured CGLIB exception-translation proxy. Removing final fixes the actual bean-creation cause; no proxy/exception configuration is disabled.
- `mvn -o -B -ntp -Dmaven.repo.local=<workspace>/tools/m2 -Dtest=ArchiveReadRepositoryTest,ArchitectureBoundaryTest,ApiContractTest,EntryListQueryTest,ArchiveTest test`:25/25 pass,0skipped. Includes3 new real-H2 adapter/application tests,4 compiled architecture tests,3 API contracts,9 bounded list/metadata queries and6 original archive regressions.
- Covers foreign ownership/missing/trashed entries; live stage joins; exact LIKE escaping for percent/underscore/exclamation; validation; twenty-plus-one paging, negative/large bounds; original idempotency, stale edits/reflections/year filters; registered44 API routes, CSRF/account headers and HTTP JSON/date projection.
- The pure archive port has a compiled JDK/domain-only dependency gate. Existing permanent JDBC negative fixtures still exercise the same restrictive policy.

Logs are `.superpowers/sdd/2026-10-19-archive-read-port/{red,green,final}.log`; green.log is intentionally retained as the initial CGLIB failure, final.log is the passing run. These are real H2/Spring MockMvc tests, not actual MySQL or browser execution. Known86 MySQL skips and POSIX/loopback platform failures from the full baseline remain outstanding; the known failing whole set was not pointlessly rerun. No API/HTML contract, business rule, credentials/configuration, remote ref, production DB, deployment or main merge changes.
