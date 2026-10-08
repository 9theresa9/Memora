# MySQL Storage Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Run the private archive on genuine MySQL 8.4 with verified persistence, concurrency and recoverable full backups.

**Architecture:** Keep JDBC services and existing security boundaries. Use vendor-specific Flyway scripts, portable SQL, UTC timestamps and a fixed-schema logical snapshot format that restores into empty targets only.

**Tech Stack:** Java 21, Spring Boot 4.1.1, JDBC, Flyway, MySQL 8.4 LTS, legacy H2.

**Spec:** docs/superpowers/specs/2026-10-08-mysql-storage-design.md

## Global Constraints
- MySQL 8.4 LTS is the production default; H2 is explicit legacy/test only.
- Six sanitized photos per entry, 8 MiB per photo.
- No credentials committed, no public DB port, no real-server mutations or automatic legacy migration.
- Keep H2 migration files/checksums and rollback database untouched.

## Review Focus
- Unknown dates must sort last; Unicode/emoji content and owner case must round-trip without cross-owner results.
- Concurrent identical requests must remain idempotent; stale edits must fail rather than overwrite.
- Photos larger than MySQL BLOB's 64 KiB limit must persist and restore byte-exactly.
- A corrupt or mismatched backup, occupied restore target or failed insert must leave target content unchanged.
- Historical UTC timestamps and all date precision modes must survive both MySQL backup/restore and H2-to-MySQL transfer.

### Task 1: MySQL schema and portable persistence
**Files:** pom.xml, application*.properties, db/mysql/V1__life_archive.sql, ArchiveService.java, ExportService.java, MySqlIntegrationTest.java.
**Interfaces:** Preserve all ArchiveService and ExportService public methods. Add production MySQL datasource configuration.
- [x] Write actual MySQL tests for migrations, stage/entry create/edit, date precision/filtering, owner isolation, reflections, large photos, idempotency and stale concurrent edits.
- [x] Run against synthetic MySQL and record expected failure from absent MySQL support/SQL dialect.
- [x] Add driver/Flyway module, vendor schema, UTC settings and portable SQL/read mapping.
- [x] Run actual MySQL tests and existing full H2 suite; both must pass.

### Task 2: Full private logical backup and safe restore
**Files:** DatabaseSnapshot.java, Maintenance.java, LogicalBackupTest.java, MySqlIntegrationTest.java.
**Interfaces:** DatabaseSnapshot.write(Path), restore(Path, boolean dryRun); Maintenance commands backup, portable-backup, restore. Existing backup remains physical for H2, logical for MySQL.
- [x] Write tests for exact full-data round-trip, permissions, no-clobber publication, corrupt backup rejection, occupied-target refusal, dry-run and legacy H2 transfer.
- [x] Run and observe missing snapshot feature fail.
- [x] Implement fixed-schema, versioned, checksum-validated ZIP snapshots with bounded fields and transaction rollback; no arbitrary archive SQL.
- [x] Run unit/full suite and actual MySQL round-trips, asserting exact IDs, hashes, content, versions, timestamps and photo bytes.

### Task 3: Deployment and recovery verification
**Files:** compose.yaml, deploy/mysql.cnf, docs/mysql.md, README.md (minimal pointer), CI workflow (coordinate integration changes).
**Interfaces:** JOURNAL_DB_URL, JOURNAL_DB_USERNAME, JOURNAL_DB_PASSWORD; MYSQL_TEST_URL, MYSQL_TEST_USERNAME, MYSQL_TEST_PASSWORD, MYSQL_RESTORE_URL.
- [x] Add private-network MySQL Compose service, required uncommitted credentials, utf8mb4/UTC/64 MiB packet configuration and health checks.
- [x] Document production bootstrap, backup/restore dry-run, read-only legacy export and empty-target migration, rollback and exact limits.
- [x] Integrate coordinator's frozen Vue commit without losing resources packaging; rerun full build, tests and actual MySQL checks.
- [x] Obtain independent MySQL review, fix confirmed issues and commit locally. Report verification gaps; final parent release review remains required. No push.
