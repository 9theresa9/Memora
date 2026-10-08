# Verification record · 2026-10-08

## Build and automated tests

Java 21.0.12.1 (Amazon Corretto), Maven 3.9.16, Spring Boot 4.1.1. The executable JAR was built successfully with `mvn -B verify`.

39 tests, 0 failures, 0 errors, 0 skipped. The parent independently reran Maven verify with the same result.

Coverage includes:

- Private login and actual password authentication; CSRF on mutations and logout
- Stage → experience → stage-level/experience-level append-only reflections
- Cross-owner reads/writes, stage assignment, private photo and export isolation
- Escaped text, required fields, year validation, precise/approximate dates
- Edit version conflicts, including an experience trashed in another tab; submitted draft retained
- Idempotent retries and eight concurrent identical stage submissions
- Trash/restore and keyword/year/category/stage filters
- A 201-experience stage: explicit 20-item preview and access to the final page of the full list
- Image decoding, input byte/pixel bounds, metadata stripping, and EXIF orientations 1–8 (including mirrors)
- ZIP content export without credentials or other owners' records
- Real H2 file backup/restore of account, stages, reflections and photo bytes
- Backup private directory/file permissions before database output begins, final 0600 permissions, no overwrite
- Flyway V1 → V2 migration with existing records
- Production rejection of insecure cookies; rejection of publicly bound dev mode
- Interactive-only password recovery command
- Eight empty-screen template renders without processing errors

Test fixtures are synthetic and stored in memory or temporary locations. There is no seeded production owner or invented biography.

## Red → green evidence

Initial website/lifecycle tests failed on missing functionality (11 of 12 initial tests failed). Following implementation they passed. Separate regression runs reproduced and then verified fixes for:

1. Concurrent identical submissions causing duplicate-key errors
2. JPEG orientation metadata removed before applying rotations/mirrors (7 of 8 orientation cases failed before the fix)
3. Stage preview silently returning 200 entries; regression requires 20 plus an explicit full-list link
4. Backup destination not private/precreated when the database begins writing
5. Missing rejection of insecure production cookies/public dev binding
6. Unrecognized interactive password-reset command

## Packaged JAR smoke verification

A disposable synthetic account was created through the packaged JAR's real interactive terminal command. No real credentials or personal content were entered.

A real HTTP server on loopback then passed:

- /healthz and local CSS delivery
- Login through a cookie session and CSRF form
- Creating a stage
- Creating an experience using a real multipart HTTP request, including CSRF handling
- Appending a stage-level reflection
- Downloading and reading a ZIP export
- Stopping the JVM and opening the same file database again
- Interactive password reset; rejection of the old synthetic password, successful login with the new one
- Retrieval of the previously saved experience after restart
- Full backup from the executable JAR maintenance command; final file mode 0600

Observed RSS after the small synthetic HTTP flow was about 288 MiB with `-Xms64m -Xmx512m`. This is not a peak-memory bound or load test; large photo processing requires headroom. Recommend at least 1 GiB available total memory for initial self-hosting and measure on the actual server.

All disposable server processes were stopped after checks. Test data is outside the source tree and not part of the JAR.

## UI checks and limits

The eight rendered empty screens were structurally inspected: each POST form has a CSRF token; no nested forms, duplicate literal IDs, unresolved Thymeleaf attributes, remote assets, inline script/style blocked by CSP, or unlabelled controls were found. Mobile CSS breakpoints, keyboard focus, reduced motion, contrasts, unsaved-change warnings and photo-selection checks are implemented.

Actual browser appearance, mobile screenshot comparison and interactive browser history behavior remain unverified. The supported cloud browser could not reach this shell environment's loopback server in prior connectivity checks. Server-side rendered checks and real HTTP tests are not presented as browser UI acceptance.

## Remaining release/deployment verification

- Docker build and Compose were not executed because Docker is unavailable in this environment. The Maven base image tag was verified to exist in the official Docker Hub registry; this is not an image-build pass.
- systemd, Nginx, real TLS, domain routing, backups on the eventual host and server resource limits must be verified during deployment.
- GitHub upload/CI and public hosting are handled separately; this record does not claim a deployed URL.
- Flyway 12.4.0 emits an upstream compatibility warning that its last verified H2 version is 2.3.232, while Boot manages H2 2.4.240. The tested migrations, persistence and backup/restore passed; the warning was not suppressed or misreported as absent.
- No penetration test, broad fuzz campaign, accessibility assistive-technology session, or large-library/concurrent-image load test was performed.

## Intentional scope boundaries

Stages can be edited but not archived/deleted. Reflections are append-only and cannot yet be edited/deleted. Experience trash is reversible; individual photo removal deletes that photo after UI confirmation. Content ZIPs are readable exports, not automatic restore/import packages. Full restore uses a trusted H2 backup and the corresponding app version. The Java database is not compatible with the former Python application's database.
