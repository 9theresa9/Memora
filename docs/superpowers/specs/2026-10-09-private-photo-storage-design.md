# Private original photos and recoverable associations

## Intent and boundaries
Preserve original JPEG/PNG bytes on the server's private disk, store metadata in MySQL, use small oriented thumbnails in lists, and show original bytes in detail. Preserve Vue/Java/MySQL, the light-blue album layout, ownership checks, CSRF, version checks, idempotency, and all existing data. HEIC/RAW are explicitly unsupported. The user authorized autonomous design and implementation in the cloud; no production deployment, data migration, deletion, or local-computer work is included.

## Design
- Add V7 only. A `photo_assets` table stores UUID asset keys, MIME type, original byte length/SHA-256, thumbnail length/SHA-256, and creation time. Existing `photos` and `fragment_photos` gain nullable `asset_id` and `deleted_at`; old `image_data` becomes nullable. Existing BLOBs remain readable and untouched.
- `PhotoStorage` isolates private filesystem operations. Originals and thumbnails live under a configurable persistent root, in UUID-only names. New uploads stream to restricted staging files with byte and SHA-256 checks; only JPEG/PNG within 8 MiB and 20 million pixels pass; decode concurrency remains bounded. Thumbnails are oriented and limited to 480 pixels. No third high-resolution derivative is created. Original EXIF remains intact and the UI explains this.
- Publish immutable files before database commit. Never delete published files in rollback/unknown commit outcomes: an interrupted upload may leave a bounded unreferenced asset, never a database row pointing to a intentionally removed file. No automatic garbage collection. An offline inventory identifies unreferenced files; moving/deleting requires a separate operator decision. Private directory permissions and symlink checks defend filesystem paths; free-space checks and a configurable finite storage quota bound uploads.
- Entry and fragment photo removal changes only association `deleted_at`; restoration is explicit, owner/version checked, and respects the six-active-photo limit. Removed photos are enumerated separately for restore. Conversion copies active associations and shares immutable assets, not file bytes. Old BLOB conversion is compatible.
- All media reads remain authenticated, owner-scoped, no-store and nosniff. Thumbnail reads are separate query variants; old BLOB thumbnails are generated lazily without deleting originals. Removed associations are unavailable on normal media endpoints.
- Content exports and database/encrypted snapshots include all retained associations and assets, with versioned metadata. Snapshots retain support for formats 1–3 and add format 4. Full authentication, checksums, structural validation, and relationship checks precede restore; destination database and asset directory must be empty. Failed restore must report failure, retaining any uncertain published bytes for explicit operator recovery.
- An offline migration command defaults to dry-run, verifies existing BLOB bytes, is repeatable, retains BLOB fallback, and supports a verified BLOB回切 mode. It cannot recover camera-original bytes lost by past re-encoding. Actual migration is outside this task.

## Operations
A server photo directory and finite quota must be explicitly reviewed before deployment. Disk storage is not a backup. An independent backup destination is still unconfigured; no scheduled backup or off-host copy is claimed. No production data or credential changes are made.

## Alternatives considered
Keeping BLOB-only storage fails original disk retention. Creating original + thumbnail + HD preview triples storage without a format need. The selected two-file layout is smaller and preserves originals; future non-browser formats require a separate supported decoder/security review.

## Acceptance
Tests prove byte/hash fidelity and disk reopen persistence; mixed BLOB/files, owner isolation, remove/restore, six-photo bounds, failure and corruption handling, snapshot old/new round-trips. Run frontend tests/typecheck/builds, backend suite and isolated MySQL if available. Real browser verification is distinguished from mocked contract tests. Independent final code review precedes draft PR readiness.

## Self-review
No open product decision blocks implementation. Backup destination and production capacity remain operational decisions. Scope is restricted to photo persistence/recovery and directly affected export/backup/API/UI contracts.
