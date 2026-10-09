# Implementation plan

Execution: native implementation with parallel disjoint frontend/backup tasks, then one independent whole-branch review. Existing source checkout is untouched; worktree branch `feature/private-photo-storage` owns these changes.

1. Baseline: use available Java 21/Maven/Node tools; run backend and frontend tests. Record baseline failures rather than hiding them.
2. Storage TDD: failing original-fidelity, thumbnail, symlink, unsupported-format, capacity/reopen tests; implement PhotoStorage private disk adapter and bounded thumbnail generation.
3. Schema/services TDD: V7 MySQL/H2; file asset metadata and nullable BLOB compatibility; upload, conversion and media reads; add failing remove/restore and mixed-mode tests first. Never delete on uncertain transaction outcome.
4. Frontend TDD: fragment remove and entry/fragment restore contracts, list thumbnails/detail originals, EXIF warning. Preserve expected-account/CSRF/version and unknown-result reconciliation; no automatic fresh-version retry.
5. Backup/export TDD: version-4 metadata and original assets; old formats remain supported. Restore only after full validation into empty DB/directory, fail closed on corruption; encrypted envelope remains unchanged.
6. Offline operations: dry-run and repeatable verified legacy migration, BLOB回切, non-destructive orphan inventory, operator guide. No actual data migration or orphan deletion.
7. Verify: full unit/contract/integration/build, isolated MySQL if available, real browser flows if available, independent review and covering regression fixes. Record skipped checks honestly.
8. Commit branch and, when permitted, push privately and open draft PR; never merge/deploy. Deliver exact commit, test counts, screenshots when available, migration/rollback instructions and remaining operational decisions.

## Review focus
- Files/DB have no shared transaction: retain uncertain immutable files; never advertise cleanup as atomic rollback.
- Restore validates entire source before any destination mutation and rejects nonempty targets.
- Backup schema versions 1–3 cannot be silently changed by V7.
- Removed rows do not count toward active six-photo limit, but retention cannot bypass finite disk quota.
- EXIF remains private by authorization rather than being stripped from original bytes.

## Self-review
The schema and consumer interfaces are shared explicitly before delegation; tasks 4 and 5 own disjoint files. No task authorizes deployment or real migration. Every behavior change requires a failing test first; final checks run against the final tree.
