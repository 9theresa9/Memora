# Memory Features Implementation Plan

> For agentic workers: execute the bounded file-owned tasks with tests first and independent review before publication.

**Goal:** Add a recoverable fragment inbox, manually curated life topics, and original-versus-later reflection comparison to 简章.

**Architecture:** Existing same-origin Vue and Spring session/CSRF/expected-account guards remain authoritative. New fragment and topic aggregates use UUID identifiers, optimistic versions, transactional writes and submission keys. Comparison reads existing append-only reflection records. MySQL 8.4 remains the production default; H2 remains explicit legacy/test support.

**Constraints:** No deployment, real-data migration, real credentials, public sharing, browser-persisted private drafts, or push before independent review. Preserve applied migrations and private snapshot validation. The public Site uses synthetic memory-only data and shared feature components.

## Tasks

- [x] Restore all 137 tracked files, verify Git tree 0966859d9ce148d5894b3b82be1b1f590202c1a6 and exact base commit 1bde862758562b1fb564f9091f5683a384cbbac5.
- [x] Backend owner: add V3 migrations, MemoryService/MemoryController/MemoryModels and tests. Verify fragment unknown/approximate dates, sanitized photos, recoverable trash, source-preserving atomic conversion to an existing-model experience with required owned stage, version and retry guards. Topics hold ordered, unique, owner-validated experience references; trashed references remain transparently unavailable. No rewritten originals.
- [x] UI integration owner: extend ApiClient and production private-state/routes. Integrate shared fragment/topic/comparison components from preview owner. Preserve authentication interruption, account-switch privacy, input cancellation, immutable uncertain-write snapshots and fresh retry handling. Confirm mobile stacked comparison and actual reflection dates.
- [x] Backup owner: extend fixed snapshot schema and readable content export for fragments/photos/topics/references. Emit explicit new schema version while accepting old snapshots into an empty target without overwrite. Validate relationships, ordering, owner boundaries, limits, checksum and private permissions before writes; add round-trip and rejection tests.
- [x] Run frontend tests/typecheck/production build, all Java tests and legacy JavaScript tests. Run real MySQL and HTTP/backup/restart checks through the restored local official runtime. Distinguish unrun versus failed checks.
- [x] Review entire diff independently, fix material findings, rerun affected verification, create local commit and report exact evidence. Parent authorizes supported private repository publication later.

## Review focus

1. A lost conversion response must never create a second experience or rewrite the fragment source.
2. A stale topic reorder must not overwrite newer ordering or reference another owner's entry.
3. Trashed experience content and photos must not leak through topics, comparisons or fragment links.
4. Account switches and hidden-window resumes must hide all new private state and pending content.
5. Snapshot v1 compatibility must not silently drop v2 content or restore onto a nonempty target.
