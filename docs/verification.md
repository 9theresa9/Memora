# Verification record · 2026-10-08

## Standalone Vue source integration

The approved Vue preview source is now included under `frontend/`, including the linked experience → feeling → later-reflection timeline and its inline reflection composer. Its 19 business source, public asset and unit-test files were verified byte-for-byte against frozen preview commit `8ca56a9fde75a08a67492b3b107239562a3f3712`. Package dependency versions and integrity values are unchanged; integration adds Node 24 metadata, explicit check/typecheck scripts and loopback-only development/preview defaults.

Fresh local verification after integration:

- `npm ci --cache <writable-temporary-cache> --no-audit --no-fund`: successful clean install of 46 packages from the committed lockfile. The first attempt could not create the environment's default home cache; using a writable temporary cache resolved that environment issue without changing dependencies.
- `npm run check`: all 10 frontend unit tests passed, Vue/TypeScript typecheck passed, and Vite built successfully (29 modules). The browser bundle is a standalone synthetic demo, not a production backend client.
- Java 21 / Maven 3.9.16 `mvn -o -B -ntp verify` using the existing local dependency cache: all 54 Java tests passed, 0 failures/errors/skips; executable JAR repackaged successfully.
- `node --test src/test/js/*.test.cjs`: all 10 existing progressive-enhancement tests passed.
- `git diff --check`: passed. Java source, POM, Dockerfile, Compose, deployment configuration and existing Java CI remained unchanged from `3e3622c`; the JAR contains no Vue frontend. The Docker build context excludes `frontend/`.
- The frontend CI workflow has only `contents: read` permissions and runs locked installation, unit tests and build/typecheck. This local verification does not claim that the new workflow has run on GitHub yet.

The environment still emits an npm proxy-configuration warning and the existing Flyway/H2 compatibility warning described below; neither was suppressed. The standalone frontend has no configured linter or portable browser end-to-end suite. The original preview's machine-specific browser helper, deployment identity/configuration, dependencies, build output, test runtime files and credentials were not imported. Browser testing of the independently deployed preview is reported separately and is not evidence of Java/Vue production integration.

Java remains the existing working server-rendered baseline. Vue authentication, production REST requests, persistence, private photos, trash, export and backup are still pending; the migration design remains a proposal. No Java security settings or database schema changed in this source-integration step.

## Build and automated tests

Java 21.0.12.1 (Amazon Corretto), Maven 3.9.16, Spring Boot 4.1.1. The executable JAR was built successfully with `mvn -B verify`.

54 tests, 0 failures, 0 errors, 0 skipped after the light-blue photo-book homepage (49 after the preceding homepage prototype; 43 after the first interface refinement). The earlier 39-test baseline was also independently rerun. The current prototype additionally passes 10 dependency-free Node behavior tests with `node --test src/test/js/*.test.cjs`.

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
- Four progressive-motion style contracts: no-preference opt-in, reduced-motion overrides, shared readable sizes and no hidden-content reveal gate
- Ten JavaScript behavior regressions: dirty drafts, CSRF/version refreshes, native submits, back/forward cache return, cancelled destructive confirmation, original-value restoration, ongoing stages, unknown dates and photo-selection limits
- Nine homepage regressions: ongoing/last cover-chapter selection and honest empty state; dimensioned, hashed decorative-image access; native chapter-first layout; escaped owner-scoped reflection; trashed-experience exclusion; content-hashed public assets and invalid-hash rejection; rewriting across all main screens; newest live experience target and bounded excerpt

Test fixtures are synthetic and stored in memory or temporary locations. There is no seeded production owner or invented biography.

## Red → green evidence

Initial website/lifecycle tests failed on missing functionality (11 of 12 initial tests failed). Following implementation they passed. Separate regression runs reproduced and then verified fixes for:

1. Concurrent identical submissions causing duplicate-key errors
2. JPEG orientation metadata removed before applying rotations/mirrors (7 of 8 orientation cases failed before the fix)
3. Stage preview silently returning 200 entries; regression requires 20 plus an explicit full-list link
4. Backup destination not private/precreated when the database begins writing
5. Missing rejection of insecure production cookies/public dev binding
6. Unrecognized interactive password-reset command
7. All four new motion/readability contracts failed on the preceding stylesheet, then passed with the CSS-only refinement
8. The four initial homepage/cache regressions failed before the one-page redesign and managed resource versioning were added
9. Three photo-book cover regressions failed before implementing current-chapter selection and the decorative image
10. The photo-book caption-contrast regression failed against pale-blue low-contrast text, then passed after the caption colors were strengthened
11. Browser inspection caught `text-wrap: balance` splitting a Chinese chapter-title phrase; the natural strict-wrapping source regression failed before the rule was corrected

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

The eight rendered empty screens were structurally inspected again after the refinement: each POST form has a CSRF token; no nested forms, duplicate literal IDs, unresolved Thymeleaf attributes, remote scripts or blocking scripts were found. The original markup review also found no inline script/style blocked by CSP or unlabelled controls. Core text tokens across the three primary paper/sidebar surfaces have a calculated minimum contrast of 5.30:1. Mobile CSS breakpoints, keyboard focus, reduced motion, unsaved-change warnings and photo-selection checks are implemented.

Actual baseline home, stage and writing-screen browser screenshots were subsequently captured from the packaged Java JAR, using a disposable synthetic fixture and a server started in the cloud computer's native terminal. The earlier shell-executor loopback route remained unreachable from that browser; a headless Chromium attempt in the shell also failed on sandbox socket restrictions. These restrictions were not bypassed.

The refined build is handed to the independent browser review using that working native-terminal route. Its screenshot/computed-style findings are reported separately rather than assumed here. True mobile emulation, reduced-motion runtime switching, JavaScript-disabled runtime behavior, assistive technology, and full interactive history behavior have not been verified by the implementation worker. DevTools emulation was unavailable because the managed browser explicitly disables DevTools. Source contracts, synthetic DOM tests and HTTP checks are not presented as those browser acceptance checks.

Following feedback on the baseline, a structurally different home-only prototype was created for review: top navigation, a chronological chapter list and a real latest-reflection reading column. Other screen layouts remain unchanged. The earlier refined-home capture was invalid because it mixed updated templates with cached old CSS, and is not acceptance evidence. Shared content-hashed URLs now address that stale-asset problem. The new prototype is handed off as an immutable, uniquely named JAR; see `home-prototype.md` for its scope.

The independent browser worker then verified and captured the new homepage from the immutable prototype JAR. Content-hashed CSS/JS were active; computed body type was 16px system sans-serif on `#f5f6f8`. At a 1180px viewport, document scroll width was 1165px (no horizontal overflow); the real synthetic chapter and full latest-reflection panel were visible in the first 757px viewport. The implementation worker also inspected the screenshot pixels: the top navigation, chapter title/summary and reflection text were readable without overlap. This is desktop homepage evidence only, not approval of the direction or full mobile/accessibility acceptance.

## Remaining release/deployment verification

- Docker build and Compose were not executed because Docker is unavailable in this environment. The Maven base image tag was verified to exist in the official Docker Hub registry; this is not an image-build pass.
- systemd, Nginx, real TLS, domain routing, backups on the eventual host and server resource limits must be verified during deployment.
- GitHub upload/CI and public hosting are handled separately; this record does not claim a deployed URL.
- Flyway 12.4.0 emits an upstream compatibility warning that its last verified H2 version is 2.3.232, while Boot manages H2 2.4.240. The tested migrations, persistence and backup/restore passed; the warning was not suppressed or misreported as absent.
- No penetration test, broad fuzz campaign, accessibility assistive-technology session, or large-library/concurrent-image load test was performed.

## Intentional scope boundaries

Stages can be edited but not archived/deleted. Reflections are append-only and cannot yet be edited/deleted. Experience trash is reversible; individual photo removal deletes that photo after UI confirmation. Content ZIPs are readable exports, not automatic restore/import packages. Full restore uses a trusted H2 backup and the corresponding app version. The Java database is not compatible with the former Python application's database.

## Light-blue photo-book revision

The user selected a light-blue photo-book direction after reviewing the earlier prototype. The homepage now pairs a real chapter title with an explicitly labeled AI-generated sky/sea cover, follows with a full-width saved-reflection excerpt and an asymmetrical chapter sequence, and retains native links/forms. The rest of the site has not yet received this structural redesign. The new frozen preview is handed to independent actual-browser capture; results are recorded after they are observed. See `home-prototype.md` for asset provenance and scope.

The corrected photo-book preview was captured from an immutable JAR in the actual managed browser at 1180×757. The 1672×941 cover loaded through its content-hashed URL; the computed page background was `#eaf5ff`. The initial capture had no horizontal overflow, but its title balancing split “开始” between lines. After switching only the title wrapping rule, both implementation and parent review inspected corrected desktop and full-page screenshots: “一个新的开始” stays on the first line and “（示例）” stays on the second, with the original fixture text unchanged. The sky print, real synthetic stage summary, native actions and reflection excerpt were readable without overlap. The reflection begins in the first viewport; the chapter sequence follows below. This establishes desktop rendering, not mobile/runtime reduced-motion/no-JavaScript acceptance or final aesthetic approval.
