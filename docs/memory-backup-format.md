# Memory features: private backup and readable export

This document specifies the preserved v2 layout. Current databases and owner-content exports use v4, adding private original assets and recoverable photo associations as described in [photo backup format](photo-backup-format.md). V3 safety/recovery records are described in [safety and recovery verification](safety-recovery-verification.md). V1/v2/v3 decoding remains unchanged.

The fragment inbox and manually curated topics add four application tables. This document supplements `docs/mysql.md`; the administrator commands, separate empty target, stopped writers, private storage and rollback precautions there still apply.

## Administrator snapshot version 2

A pre-safety database with all four memory tables writes **format version 2 / schema 2**. The ZIP still contains only `snapshot.bin` and `manifest.properties`. The binary header, manifest version, fixed table/column layout, per-table counts and SHA-256 must agree. The fixed version-1 layout is retained unchanged. Unknown versions and partly upgraded memory schemas fail closed.

In addition to the previous users, stages, entries, reflections, photos and submission lock, version 2 preserves every column of:

- `fragments`: original body and approximate/unknown date, optimistic version, submission key, linked converted experience and conversion key, recoverable deletion and UTC timestamps.
- `fragment_photos`: source photo identifiers, parent, JPEG/PNG type, sanitized image bytes and timestamp.
- `topics`: title, description, version, submission key and UTC timestamps.
- `topic_entries`: owner and the ordered experience references, including references to experiences currently in trash.

Conversion never changes the fragment's original body, date or photos. An experience may subsequently be edited or trashed; backups retain both its current record and the independent source fragment. Restoration does not convert the fragment again.

A legacy database containing none of the four memory tables still writes the exact version-1 format. This preserves the explicitly opened, read-only H2 schema-V2 → MySQL migration workflow in `docs/mysql.md`. No migration or schema write is performed on that legacy source. A version-1 snapshot can restore into a fully initialized, empty current schema; new memory tables remain empty. A version-2 snapshot requires the current schema.

## Validation and recovery boundaries

The entire archive is validated from a mode-0600 private copy before any application rows are inserted. Temporary directories are mode 0700; snapshot files are mode 0600 and never replace an existing destination. Validation also runs while writing before the new snapshot is published. Checks include:

- Existing field byte/type limits, valid UTF-8, exact table and column definitions, checksums and manifest row counts.
- At most 1,000,000 rows per table and 20 GiB uncompressed binary payload; the input ZIP copy is bounded at 20 GiB as well.
- Nonnegative optimistic versions and canonical UUID identifiers/submission keys for new aggregates.
- New aggregate owners must have an account; linked experiences, fragments and topic references must have matching owners.
- A conversion target and conversion key must appear together; one owner cannot reuse a conversion key or converted experience for multiple fragments. A converted experience in trash remains a valid source link.
- Fragment body ≤10,000 characters; supported date precision (`DAY`, `MONTH`, `YEAR`, `UNKNOWN`) and normalized date. Unknown dates are null, month dates use day 1, year dates use January 1.
- At most six JPEG/PNG photos per fragment, each ≤8 MiB.
- Topic title ≤120 characters and description ≤10,000 characters; at most 200 unique references per topic, with unique, contiguous zero-based positions.

All application tables are checked for emptiness, including memory tables when importing version 1. The initialized submission lock is the sole permitted application row. A dry-run imports no content. Database apply is one transaction; insertion failure rolls back users, original archive records and memory records together. Current photo-file publication is outside that transaction and retains uncertain files on failure; see the v4 recovery guide. Restore never truncates, deletes or overwrites existing data. There is no public HTTP endpoint for administrator snapshots.

These limits do not make an untrusted snapshot safe to accept blindly. SHA-256 detects corruption but does not authenticate the source. Backups contain account password hashes and private material, are not encrypted and must stay in encrypted private storage. Retain the matching application release and protect deployment credentials separately.

## Readable per-owner content export version 2

The memory-only authenticated content ZIP declared version 2, and the safety/recovery schema used version 3; current-schema exports declare version 4 with original-file links and removal metadata. It remains a readable export, not a database backup or import format. It includes this owner's trash so recoverable memories are not lost.

Existing paths (`stages/`, `entries/`, `reflections/`, `photos/`) remain. Added paths are:

- `fragments/<fragment-id>.json` and `.md`: preserved source text, date, converted experience reference and deletion/timestamps.
- `fragment_photos/<fragment-id>/<photo-id>.png` or `.jpg`: original sanitized fragment photos, including converted and trashed sources.
- `topics/<topic-id>.json` and `.md`: manually written topic title and description.
- `topic_entries/<topic-id>/<reference-id>.json`: ordered reference (`position_index` starts at zero), experience ID and availability. An owned trashed experience is marked unavailable and is still present under `entries/` as part of the explicit trash-inclusive export.

Queries enforce the requested owner at every reference boundary, including both the topic and experience side of a topic reference. A fragment export does not disclose a foreign owner's linked experience identifier. The export excludes users, password hashes, database credentials and internal submission/conversion keys. Keep downloaded content ZIPs private too.

## Verification

`MemoryBackupTest` covers H2 version-2 round trips, exact version-1 compatibility, checksum-valid malicious references/owners/order/limits, occupied targets, transaction rollback and per-owner export isolation. `MySqlMemorySnapshotTest` is opt-in and requires the disposable `journal_restore` and `journal_migration_test` schemas plus the environment variables documented in `docs/mysql.md`. It checks genuine MySQL 8.4, an 8 MiB fragment photo, atomic rollback and read-only legacy H2 transfer. Skipped MySQL tests are not MySQL verification.
