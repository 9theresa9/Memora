# Media upload port verification — 2026-10-19

Approved plan: docs/superpowers/plans/2026-10-19-modular-boundaries.md, Task 2.
Base: ecf549b8b55074dee91d10bee7d983b9f67aa7f9. Branch: backend.

`media.port.PhotoUpload` exposes only a declared length and an input stream. `media.port.PhotoStorage` accepts this port. `MultipartPhotoUpload` adapts the existing Spring multipart object without eagerly reading it. DiskPhotoStorage, PhotoSanitizer and the legacy photo migration now consume this port; callers of the relocated storage interface receive import changes. Existing disk, validation and EXIF tests use the web adapter without changing assertions.

The disk publication, permissions, quota/reserve, temporary-file cleanup, original-byte hashing, restore and owner-scoped SQL algorithms are unchanged. Published originals remain retained when a database result is uncertain. No HTTP method/path, payload, response, schema or CLI behavior is intentionally changed.

Evidence (Java 21.0.7 / Maven 3.9.10 / Node 24.10.0; workspace dependency cache):

- RED: new PhotoUploadBoundaryTest cannot compile before the new port and adapter exist.
- GREEN: `mvn -o -B -ntp -Dtest=ArchitectureBoundaryTest,PhotoUploadBoundaryTest,PhotoValidationTest,PhotoOrientationTest,ApiContractTest test`: 19/19 pass, zero skipped. Includes the 44-route HTTP inventory and real H2-backed projections, actual stream limit despite a declared length of one, IOException response mapping, multipart stream laziness, byte-derived content type and all eight EXIF orientations.
- Gate mutation: a temporary default method returning `JdbcTemplate.class` inside PhotoUpload makes the compiled dependency gate fail on that exact forbidden edge. The mutation is removed before final checks. The media port allowlist permits only java.lang, java.io, java.nio.file and its own port package.
- `node --test src/test/js/*.test.cjs`: 18/18 pass, zero skipped. These test browser acceptance tooling; they do not constitute a browser/application end-to-end run.
- Full regression: `mvn -o -B -ntp test`: 352 total, 147 pass, 16 failures, 103 errors, 86 skipped. The skipped tests require actual MySQL. The prior model-boundary full run was 348 total, 143 pass with the same failure/error/skip counts. Failing method names extracted from both full logs are identical; this is not an all-green suite. The final targeted run after restoring the dependency mutation passes 19/19.
- Logs are retained in `.superpowers/sdd/2026-10-19-modular-boundaries/media-{red,green,mutation-red,full,final,js}.log` in the local worktree.

Outstanding validation: the existing POSIX photo permissions, original-byte disk publication, backup/recovery and CLI checks require an authorized POSIX runtime. NTFS support is not added by weakening private-storage requirements. The Java NIO loopback test remains blocked by sandbox permissions; its separate out-of-sandbox diagnostic was not executed because automatic approval review was at capacity. No production system or real user data is used.

The overall SQL/use-case migration, real MySQL regression, combined frontend/backend browser tests and remaining modules are still pending. No deployment, main merge, production database change or paid AI request occurs in this batch.

Independent read-only review: zero new Critical, Important or Minor findings. The reviewer inspected stream limits, error mapping, lazy adaptation, unchanged storage/ownership algorithms, dependency-mutation evidence and saved passing logs; did not independently rerun tests. The earlier archive-domain gate's permissive java.* allowlist remains a deferred Minor in the model batch. The reviewer accepts this scoped extraction but does not certify the outstanding POSIX/MySQL/browser/CLI checks.
