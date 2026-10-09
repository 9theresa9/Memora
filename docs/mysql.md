# MySQL 8.4 LTS: storage, migration and recovery

MySQL is the production default. H2 remains only for automated compatibility tests and explicit `legacy-h2` rollback. Nothing discovers, deletes, or imports an existing H2 file automatically. Keep the previous JAR and its original database until migration and recovery have been verified on your own installation.

## Connection and database

Use MySQL **8.4 LTS**, InnoDB, utf8mb4, UTC and `max_allowed_packet >= 64 MiB`. `deploy/mysql.cnf` provides the local container configuration. Production tables have binary collation so owner names and submission keys cannot become case-insensitive. Application text uses TEXT/MEDIUMTEXT; legacy photo bytes remain in MEDIUMBLOB; new originals and thumbnails use the private configured disk root with metadata in `photo_assets` (up to 8 MiB per original, six active associations per entry/fragment). All recorded timestamps use UTC DATETIME(6), preserving microseconds without the TIMESTAMP 2038 ceiling.

The administrator must provision a new, private database and an account restricted to that database. The application requires SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX and REFERENCES for Flyway/bootstrap. It does not need server-wide administration or access to other databases. Do not publish port 3306 to the internet. For separate hosts use firewall restrictions and `sslMode=VERIFY_IDENTITY` with your trusted CA; the local Compose network uses encrypted `sslMode=REQUIRED` with MySQL's automatically generated certificate.

Set these outside Git, preferably in a mode-0600 deployment environment file:

- `JOURNAL_DB_URL`: JDBC URL, e.g. `jdbc:mysql://127.0.0.1:3306/journal?sslMode=REQUIRED`
- `JOURNAL_DB_USERNAME`: database account, default `journal`
- `JOURNAL_DB_PASSWORD`: that account's password; no password is bundled

Do not put credentials in the URL or command line. The application sets every pooled JDBC connection to UTC. `dev` changes loopback HTTP/cookie behavior only; **it still uses MySQL**. MySQL schema migrations live in `db/mysql`; unchanged H2 migrations remain in `db/migration`. Do not point one vendor at the other's migration location or edit applied scripts. MySQL DDL is not a multi-statement transaction: if initial provisioning fails, preserve the failure logs and inspect the new schema before retrying. Never use Flyway clean/repair blindly on real data.

For systemd, create `/etc/jianzhang/database.env` readable only by the administrator/service user and set the three values above. `deploy/jianzhang.service` reads this file. The service stays on loopback behind HTTPS. Configure a private writable backup directory separately.

## Docker Compose

1. Prepare a private `.env` (mode 0600, excluded from Git) with distinct `JOURNAL_DB_PASSWORD` and `MYSQL_ROOT_PASSWORD`, chosen locally. Compose refuses to start without them.
2. `docker compose build`
3. `docker compose up -d mysql` and wait for its health check.
4. `docker compose run --rm web --journal.command=create-owner` in an interactive terminal.
5. `docker compose up -d web`, then verify HTTPS, login and persistence.

The application account is separate from the MySQL root account. Database storage uses `mysql-data`, administrator backups can use `journal-backups` mounted at `/data`, and no database host port is mapped. Existing `journal-data` H2 volumes are not mounted or removed by this Compose file. **Never run `docker compose down -v` on an installation you wish to retain.** Changing an environment password after first initialization does not rotate an existing MySQL account's password; manage rotations explicitly with the administrator.

The Compose/Docker files are configuration deliverables. See verification below for whether this environment actually ran Docker.

## Administrator backup (complete application database)

Stop the website before maintenance for an unambiguous recovery point. Retain the matching application version. Use the same protected MySQL connection settings and `JOURNAL_PHOTO_DIR` as the application:

```sh
umask 077
mkdir -p "$HOME/private-journal-backups"
chmod 700 "$HOME/private-journal-backups"
java -jar app.jar --journal.command=backup --journal.backup-path="$HOME/private-journal-backups/journal-2026-10-08.zip"
```

The MySQL backup is a versioned logical ZIP containing every application column and row: users and password hashes, stages, entries including trash, every reflection, retained legacy BLOBs, original/thumbnail assets and removed photo associations, UTC timestamps, optimistic versions, submission tokens and the submission lock marker. It is different from the per-user content ZIP downloaded in the website, which excludes account credentials and cannot be used for database restore. There is no web endpoint for administrator snapshots.

The snapshot uses a repeatable-read transaction, records per-table counts and a SHA-256 checksum, validates before publication, creates temporary directories as 0700 and files as 0600, and never replaces an existing destination. It contains `snapshot.bin` plus `manifest.properties`; it is intentionally not executable SQL. SHA-256 detects corruption; it does not authenticate a file supplied by an adversary. Backups are **not encrypted**: restrict access and use an encrypted private backup destination. They are not uploaded anywhere.

This is a full **application-data** backup, not a MySQL server/physical backup. It excludes server users/grants, configuration, certificates, binary logs and Flyway history. Restore initializes the schema from the matching application's migrations. Preserve deployment configuration and external credentials separately under your own secure operational process. Existing DBA-managed MySQL backups can coexist.

## Validate and restore into a separate empty database

Have your administrator provision a separate database and restricted account, then point `JOURNAL_DB_*` at **that target** and `JOURNAL_PHOTO_DIR` at a separate empty private asset directory. Stop any process that could write to it. Never point this command at the original production database.

```sh
# Default is a dry-run: validates the entire snapshot and checks an empty target.
java -jar app.jar --journal.command=restore --journal.restore-path=/private/journal-backup.zip
# Only after reviewing the dry-run and confirming the target:
java -jar app.jar --journal.command=restore --journal.restore-path=/private/journal-backup.zip --journal.restore-apply=true
```

Flyway may create/validate empty schema tables during startup, including the submission lock and migration history; a dry-run writes no application content. The restore validates archive entries, format/schema, declared table and column layout, row counts, field sizes/types, primary/submission uniqueness, owner/target relationships and checksum **before inserting rows**. It copies the input into a private working directory to avoid input changes between verification and import. It refuses a target containing any application records, including just an owner account. Database import is one transaction. Files are immutable publications outside that transaction: failures are reported, database rollback is attempted, and any published files are retained for inspection. An uncertain commit must be inspected before retrying against a fresh empty target. No truncate, delete, schema drop or overwrite is performed by the restore command.

Check login, complete counts, representative text and photos, date precision, trash, reflections and restart persistence on the restored installation before switching traffic. Keep the original database unchanged for rollback. Switching back after accepting new writes on MySQL would omit those new writes from the old H2 copy; reconcile/export them explicitly rather than silently discarding them.

Current databases write portable schema version 4, preserving original/thumbnail assets and soft-removed photo associations alongside the version-3 typed server drafts, security events and owner export-generation history. Live servlet sessions, session secrets and draft rate-limit state are never stored in portable snapshots. Exact version-1, version-2 and version-3 snapshots remain supported for non-destructive restore into an empty current database and photo directory; read-only old H2 databases without the four new tables still export version 1. A partially upgraded schema and newer-version restore into an old schema fail closed. See [photo backup format and failure recovery](photo-backup-format.md) and the preserved [memory backup format](memory-backup-format.md). Limits remain at most 1,000,000 rows per table and a 20 GiB uncompressed payload. These limits fail closed. Restore uses temporary disk space approximately the size of the ZIP and bounded per-row photo memory; allow adequate free disk. Stop writing applications during restore even though the submission lock serializes application inserts.

## Explicit H2 → MySQL migration (separate from routine backup)

1. Stop the legacy website. Keep its previous JAR and original H2 `journal.mv.db` unchanged. Make a private, offline copy into a new directory; never copy an H2 file while a writer is running.
2. The old physical backup command remains available for pre-V7 H2 schemas with `--spring.profiles.active=legacy-h2`; V7 H2 schemas use portable v4 so disk assets are included. H2 physical backups are restored with H2 tooling, **not** MySQL restore. The scripts and checksums of H2 V1/V2 migrations are unchanged.
3. Use the new application against the **copy**, explicitly disabling Flyway and opening the copy read-only to produce a portable migration snapshot:

```sh
java -jar app.jar --spring.profiles.active=legacy-h2 \
  --spring.flyway.enabled=false \
  '--spring.datasource.url=jdbc:h2:file:/private/legacy-copy/journal;ACCESS_MODE_DATA=r;IFEXISTS=TRUE;DB_CLOSE_ON_EXIT=FALSE' \
  --journal.command=portable-backup \
  --journal.backup-path=/private/h2-to-mysql.zip
```

The legacy copy must already be at H2 schema V2. If it is older, use a separate writable copy to run the old application's migration first and verify it; do not alter the retained original.

4. Provision an empty MySQL target, return to normal MySQL configuration (no `legacy-h2` profile), run the restore dry-run, then apply exactly as above. No password reset is required: the existing account hash is preserved.
5. Validate the restored archive thoroughly, keep the portable snapshot and old original, then switch the website. Rollback uses the old JAR and original H2 file. No automatic bidirectional sync exists.

## Verification and repeatability

The MySQL JUnit tests are opt-in and require three disposable schemas named `journal_test`, `journal_restore`, and `journal_migration_test`. **Never use real data for them:** restore tests clear the two explicitly named disposable restore schemas. Set `MYSQL_TEST_URL`, `MYSQL_TEST_USERNAME`, `MYSQL_TEST_PASSWORD`, `MYSQL_RESTORE_URL`, and `MYSQL_MIGRATION_TEST_URL`; URLs must set UTC and appropriate TLS verification. Then run `mvn verify` after building the Vue production bundle. Alternatively, `scripts/mysql-ci.sh` creates its own disposable official MySQL container, random private credentials and isolated schemas, runs the complete suite, and verifies real HTTP/JVM-restart persistence. CI uses this script; it never silently substitutes H2. Without these variables MySQL-only tests are explicitly skipped, and H2 test results are not presented as MySQL verification.

Coverage includes genuine server version, vendor migrations, Unicode/case-sensitive ownership, date precision and filtering, unknown dates last, reflection timestamps, large photo persistence, idempotent concurrent submissions, optimistic edit conflicts, full MySQL round-trip and H2 → MySQL transfer preserving all columns and an 8 MiB photo. Corrupt backups, manifest count mismatches, occupied targets and transactional import failures are tested separately.

Official references: [MySQL datetime types](https://dev.mysql.com/doc/refman/8.4/en/datetime.html), [consistent reads](https://dev.mysql.com/doc/refman/8.4/en/innodb-consistent-read.html), [Connector/J datetime properties](https://dev.mysql.com/doc/connector-j/en/connector-j-connp-props-datetime-types-processing.html), [MySQL atomic DDL limitations](https://dev.mysql.com/doc/refman/8.4/en/atomic-ddl.html).

Encrypted offline snapshots and passphrase handling are documented in [encrypted backups](encrypted-backups.md). Encryption does not enable a schedule, offsite storage, or any real server configuration.
