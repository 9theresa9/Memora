# Safety and Recovery Implementation Plan

> Use test-driven development and independent review for each component. Separate file ownership keeps changes isolated.

**Goal:** Add truthful account safety, private backup management and recoverable server drafts.
**Architecture:** Extend the existing same-origin Vue/Spring session application. Durable owner-scoped records use additive migrations; servlet sessions remain process-local. Administrator encrypted snapshots stay offline.
**Tech Stack:** Vue 3, Spring Boot 4, Java 21, MySQL 8.4, Flyway, JCA.
**Spec:** ../specs/2026-10-08-safety-recovery-design.md

## Global Constraints
- No live deployment, persistent credentials, offsite transmission, real scheduling or public demo changes.
- Derive owner from Principal; preserve CSRF, expected-account checks, private cross-window fences and optimistic/idempotent writes.
- No diary/photo/password/token data in security metadata. No private browser persistence.
- Test failures must be observed before implementation; final review precedes commit/push decisions.

## Review Focus
- A revoked session actually loses backend access; an unrelated owner cannot enumerate or revoke it.
- A delayed async response after account switch cannot reveal prior private data or retarget a save.
- Uncertain creation retains its original immutable submission payload and key, including when text changes later.
- A stale/expired/converted target never receives silent draft overwrite or stale metadata resurrection.
- Backup success follows full authentication/checksum/semantic checks; failed encryption never publishes partial files.

## Task 1: Session security backend
Files: SecurityConfiguration.java, new SecurityCenter*.java/SecurityEvents.java, V4 migrations, SecurityCenterTest/MySqlSecurityCenterTest.
- [x] Add failing session revocation, isolation, expected-account, event redaction/retention tests.
- [x] Implement session registry, authenticated APIs, fixed event persistence and login outcome integration.
- [x] Run focused tests and report exact HTTP contracts and migration schema.

## Task 2: Typed server drafts
Files: new Draft*.java, V5 migrations, Draft*Test/MySqlDraft*Test.
- [x] Add failing save/read/recovery/version/isolation/expiry/concurrency tests.
- [x] Implement typed owner-scoped bounded expiring drafts and explicit discard, target conflict information and rate bounds.
- [x] Run focused tests and report exact payload and schema. No edits to existing snapshot files.

## Task 3: Backup tools and history
Files: Maintenance.java, new EncryptedSnapshot.java/Backup*.java, ExportService.java, V6 migrations, BackupEncryptionTest/BackupManagementTest/MySqlBackupManagementTest.
- [x] Add failing authenticated encryption/wrong-key/truncation/no-overwrite and owner metadata/download isolation tests.
- [x] Implement interactive CLI encrypted snapshot workflows and owner-only export generation history with no system-backup HTTP access.
- [x] Run focused tests and report exact API and schema. No edits to existing snapshot schema/codec.

## Task 4: Production Vue controls
Files: frontend/src and frontend/tests, excluding demo/PreviewApp and demo-specific sources.
- [x] Add failing contracts/state tests for session controls, truthful backup status and per-owner autosave/recovery.
- [x] Implement settings-only security/backup controls and editor draft state under existing account/privacy fences.
- [x] Run all frontend tests, typecheck and both builds.

## Task 5: Integrate durable recovery
Files: SnapshotSchema.java, DatabaseSnapshot.java, logical backup/export tests, scripts, README and docs.
- [x] Add failing snapshot v3 round-trip/compatibility/new-table isolation and packaged restart checks.
- [x] Include new durable owner records but exclude live sessions and credentials beyond existing trusted admin snapshot boundary.
- [x] Run full Java/JS/Vue suites and serial real-MySQL/HTTP restart acceptance.
- [x] Independent source review; fix findings with regression tests; clean local commit and exact verification report. Do not push.
