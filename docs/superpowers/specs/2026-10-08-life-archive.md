# 简章 · 人生档案（Java 网站）

## Intent and delegated decisions
The owner explicitly delegates routine implementation decisions. Latest request: Java website primarily for their own life experiences and the personal insights in each life stage. Stages are first-class, not a relationship-specific diary. The site contains no invented biography, default account, real memory imports, external analytics or paid services.

## Architecture
Java 21, Spring Boot 4.1.1 (official stable release checked 2026-10-08), Spring MVC + Thymeleaf, Spring Security sessions and CSRF, JDBC + H2 file database, Flyway migrations. All static assets local. A single-process small private site. Photos are sanitized JPEG/PNG stored as database BLOBs for transactional consistency and a single durable data directory. No npm or Python runtime.

## Product
Homepage shows self-named life stages, optional approximate start/end years or ongoing flag, summary and a chronological list. Experiences belong to stages (daily notes may omit one), with event text and then-current feelings kept separate. Later insights are dated append-only reflections attached to a stage or experience. Stage editing and entry editing use version checks; conflicts preserve submitted fields. Creating stages, entries and reflections uses unique submission keys against repeated submissions.

Entries support date precision (day/month/year/unknown), six broad categories (work, growth, travel, relationships, daily, milestones), optional mood/place/tags, highlights, photos, search/year/category/stage filters, pagination, trash and restore. Year review reports only neutral counts, not inferred emotional or psychological scores. Rich empty states prompt the owner to write without fictional examples posing as their history.

Private authenticated media is always owner-scoped. Images have maximum 8 MiB each, six per experience, 20 million decoded pixels and maximum dimension 10000; decode and re-encode removes metadata. JPEG and PNG are supported to avoid optional plugins. Exports are streamed ZIP archives with structured JSON, Markdown and images. Full local H2 backup and restore require explicit operator commands with service stopped; backup contains password hashes and is handled as private.

## Security
No signup or default credentials. First owner creation is a local interactive console command, so credential entry belongs to the user on their eventual host. Session cookies Secure/HttpOnly/SameSite=Lax by default; dev profile is explicit loopback-only. All mutations POST plus CSRF, escaped text, restrictive CSP and no-store protected pages/media. Spring password hashing; bounded account/IP login throttling without trusting forwarded headers. Owner isolation for every object. H2 console and SQL logging disabled. Single process; proxy configuration and HTTPS prerequisite documented.

## Verification
Test-first service and HTTP coverage: stages→experiences→dated insights; lifecycle; conflicts/idempotency; authentication, CSRF and foreign-owner denial; malformed/oversized images and metadata stripping; filters; ZIP and backup. CI Maven verify and executable JAR artifact. No hosting claimed until verified by parent. Tests use only synthetic data.
