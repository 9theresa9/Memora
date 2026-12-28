# Photo backup and export format 4

Use an offline maintenance process after stopping the application. Configure `JOURNAL_PHOTO_DIR` (or `journal.photos.directory`) to the same private persistent asset root used by the application. The database alone does not contain new photo originals.

## Portable and encrypted backups

`portable-backup` and `backup-encrypted` include database records, legacy BLOBs, retained/removed photo associations, every `photo_assets` record, and its original and thumbnail bytes. The `backup` command also uses the portable format on a V7 database, including H2; older H2 databases keep their pre-existing native database-backup behavior. Do not use H2's native restore tool for a format-4 portable ZIP.

Database snapshot versions 1, 2, and 3 keep their original exact layouts and remain restorable into an empty current schema. Format 4 introduces `photo_assets`, nullable legacy image bytes, association asset references, and association removal timestamps. The new `original_data` and `thumbnail_data` fields exist in the archive only, not as database columns. An asset shared by an entry and its converted fragment appears once in the full backup. Unreferenced asset records are retained as well.

Each asset includes byte lengths and SHA-256 checksums for both files. Before restore writes, both files must decode within the image safety bounds. The original type must match metadata (JPEG/PNG/HEIC/HEIF); derived HEIF previews must be JPEG, while JPEG/PNG preview types remain unchanged; legacy BLOB decoding rules remain unchanged. A migration may preserve both the BLOB and the asset reference; the retained BLOB must match the verified asset original. The normal six-photo cap applies only to active associations; retained removed associations are still backed up.

The encrypted envelope remains `JZENC001` with its existing authentication and encryption settings. The new version is inside the authenticated envelope. Verification checks the entire archive but is not a restore drill or proof of an off-site copy. Preserve the passphrase separately; do not put it in arguments, environment variables, or deployment configuration.

HEIC/HEIF assets require the native decoder on the maintenance machine for authenticated content verification and restore; the original bytes are never converted or overwritten. A pre-HEIF application cannot restore a format-4 snapshot containing HEIF assets; keep the upgraded decoder and application when restoring such a backup.

## Restore and failure recovery

1. Prepare an initialized, empty database and a separate empty private photo root. Existing content, retained files, and operational database rows block restore, even during a dry run and even for legacy snapshot versions.
2. Run `restore` or `restore-encrypted` without `--journal.restore-apply=true`. The complete immutable source copy is authenticated where applicable, then checked for archive checksums, row types/counts, asset checksums, and relationships before content writes are allowed.
3. Apply only after the dry run passes and the disk capacity and backup destination have been reviewed. Dry run validates the source and emptiness; it does not publish files or prove a future filesystem write/commit will succeed.
4. Run a genuine isolated restore drill and verify photo/media access before relying on the backup operationally.

Filesystem publication and database commit do not share a transaction. If a disk write or later database operation fails, the command fails rather than reporting completion. Published immutable files are deliberately retained, and the failure reports that files may remain and the commit is unconfirmed. Keep those files, inspect database state, preserve the failed target for investigation, and use a fresh empty database/root for another restore. Do not delete files automatically or retry into a nonempty target.

## Repeatable acceptance drill

The genuine MySQL 8.4 CI harness provisions two additional disposable loopback-only schemas, `journal_backup_source` and `journal_backup_target`. It invokes `scripts/encrypted-photo-restore-smoke.py` with the built application JAR. The drill signs in with a randomly generated synthetic owner, creates a chapter, an entry and a synthetic JPEG through the HTTP API, and checks exact original and thumbnail bytes across a source JVM restart. It stops the source before creating and authenticating the complete encrypted archive. It verifies dry-run emptiness, applies into the separate previously empty target database and media root, signs in using the restored owner, and checks the entry and both files again across a target restart. When the existing Playwright acceptance is enabled, the drill additionally logs into the restarted restored site with a fresh browser session, reads the actual production entry, verifies the photo decodes and compares authenticated original/thumbnail bytes. It saves no browser screenshots or credentials. It finally reopens the source and compares the unchanged archive and media checksums.

For a local isolated compatibility check without MySQL, run the same script with `--database legacy-h2`. That is intentionally labeled H2 and is not evidence of a genuine MySQL restore. The MySQL path refuses non-loopback or other schema names and requires explicit fixture credentials and TLS. Never substitute production database credentials or actual archive content. The drill does not establish off-host backup storage or prove a restore onto the intended production disk; those must be checked separately before relying on the deployment.

## Owner content export

Content export version 4 remains owner-scoped and excludes credentials. Both active and removed associations are included under `photos/` and `fragment_photos/`. Each image has a sibling JSON file with `removed`, `deleted_at`, `asset_id`, `source`, and `original_file`. The linked image contains exact uploaded original bytes for disk assets, or unchanged available BLOB bytes for legacy records. Converted associations may each link their own copy in the readable export. Original uploads can contain private EXIF location/device data; keep exports private.

A failed asset read, checksum check, output write, or output close does not create successful export generation history. A download interrupted after bytes have left the server can still leave a partial client file; discard that file and request a new export. Content export is readable archival material, not an automatic database restore format.

No scheduled backup, production migration, deletion, deployment, or off-host protection is established by these code changes.

