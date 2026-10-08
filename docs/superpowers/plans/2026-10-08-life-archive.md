# Implementation plan

1. Establish Maven/Java toolchain and Boot configuration. Write failing integration tests for empty private homepage, authentication, stages, experiences, dated insights and repository isolation before implementation.
2. Implement Flyway schema, JDBC repository/service with owner-aware queries, transactions, unique submission tokens and optimistic versions. Test filters, trash and stale drafts.
3. Implement Spring Security, interactive console owner provisioning and explicit production/dev settings. Test CSRF, escaping, cookie/security headers, throttle behavior.
4. Implement bounded decode/re-encode private photos and streaming export, with tests first. Add local full backup/restore instructions.
5. Build quiet paper/deep-blue mobile-first Thymeleaf pages using the agreed controller/model contract. Provide meaningful empty/error/conflict states and unsaved-change warning without external assets.
6. Run full Maven verify, packaged JAR smoke tests and any available UI checks. Prepare Docker/Compose/CI and Chinese operations README. Independent review by parent before repository delivery.

Parallel implementation: the frontend worker owns templates/static assets only; main worker owns Java/tests/config/docs. Toolchain worker only prepares build tools outside the repository. No push or real account provisioning in this task.
