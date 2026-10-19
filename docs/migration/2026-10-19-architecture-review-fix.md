# Architecture review follow-up — 2026-10-19

Base: 977f75dd4ea154badd43e2b596c1e5ef811b4f9a, backend branch.

The archive-domain gate previously allowed every java.* dependency, including java.sql. The reviewer identified this as a Minor: current ArchiveModels remained pure, but future standard JDBC dependencies could pass unnoticed. The gate now permits java.lang, java.time, java.util and its own domain package, matching the model's actual needs.

A permanent regression test compiles two synthetic domain classes with the required JDK, referring to java.sql.Connection and javax.sql.DataSource in method bodies. It invokes the same jdeps gate used for production domain classes and checks the exact rejected dependency. No product code or API contract changes.

RED: with the original broad java.* policy, ArchitectureBoundaryTest runs 3 tests and the JDBC regression fails because no error is raised for java.sql.Connection.

GREEN: `mvn -o -B -ntp -Dtest=ArchitectureBoundaryTest,ApiContractTest test`: 6/6 pass, zero skipped. Actual models and media ports pass; both compiled standard JDBC fixtures are rejected; the real Spring/H2 contract tests remain green. Logs: local `.superpowers/sdd/2026-10-19-modular-boundaries/archive-jdbc-{red,green}.log`.

The known POSIX/MySQL/Java loopback environment gates remain pending; no repeated full failing suite is run for this test-only follow-up. The earlier Minor is resolved.
