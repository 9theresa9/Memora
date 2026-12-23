# Infrastructure Implementation Plan
> **For agentic workers:** execute native, test each task and verify through the user's entry point.
**Goal:** Add a storage backend boundary and optional S3 implementation; harden Nginx while preserving the existing default.
**Architecture:** PhotoStorage owns inventory/description and immutable byte semantics; DiskPhotoStorage remains the default. S3PhotoStorage uses explicit credentials and a private dedicated prefix. Redis is deferred until a workload justifies it.
**Tech Stack:** Java 21, Spring Boot, MySQL, AWS S3 SDK, Nginx.
**Spec:** docs/superpowers/specs/2026-12-23-infrastructure.md

## Global constraints
- Default local disk and old data compatible. No production migration/deployment.
- Keep existing security, upload limits, checksums, original/thumbnail integrity, snapshots, no overwrite and quota.
- Test on synthetic data, no real private photos.

## Review focus
- Malformed asset IDs, corrupted bytes, collision, partial upload, empty-target restore, storage quota, header spoofing and private cache exposure.

### Task 1: Storage port
- Add failing inventory and description contract tests.
- Remove Path from PhotoStorage; add Inventory inventory(String[] knownIds) and String description(); implement in disk adapter; delegate photo inventory; retain DiskPhotoStorage.root() for disk-specific tests.
- Run the targeted tests and all legacy backup/media tests.

### Task 2: Optional S3
- Add failing S3 protocol tests for original+thumbnail, bounded read, no overwrite, quota and partial publish.
- Pin official AWS SDK and implement S3PhotoStorage; gated on journal.photos.backend=s3, disk remains default. Require explicit region, bucket, credentials, HTTPS endpoint (loopback only for http), single writer. Avoid public bucket URLs.
- Run full Java suite and synthetic S3 test. Restore to a fresh empty target through portable snapshot; verify hashes.
- Provider-specific deployment remains opt-in, not silently switched.

### Task 3: Nginx and staging
- Test proxy config and default composition; only loopback Java port, TLS, overwrite forwarded identity headers, no shared private cache, upload size limit.
- Document configuration and backup/restore; Redis integration deferred because existing security-center session revocation is process-local.
- Build front and Java app, run isolated demo smoke and present authorized cloud preview. Do not expose new public tunnel.
