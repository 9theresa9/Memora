# Vue + Spring Boot Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Add a production Vue application at `/app/` backed by the existing private Spring Boot archive, preserving the explicit synthetic demo and legacy interface.

**Architecture:** Thin owner-scoped REST controllers reuse ArchiveService and ExportService. A typed same-origin adapter owns CSRF/session/error handling. A separate production Vue application avoids demo data or behavior leaking into production. Existing DB schema and authentication remain authoritative.

**Tech Stack:** Java 21, Spring Boot 4.1.1, Vue 3, TypeScript, Vite, Node 24, H2.

**Spec:** `docs/superpowers/specs/2026-10-08-vue-spring-migration-design.md`. Implementation authorized by the user's subsequent instruction to continue unfinished development while away from their computer.

## Global Constraints

- No DB switch, public registration, auth bypass, credentials or private drafts in browser storage, unsafe HTML, CORS expansion, deployment, or public private-data preview.
- Owner derives from Principal only; cross-owner reads/writes return 404. Preserve CSRF, HttpOnly sessions, CSP, no-store and login throttling.
- Preserve version checks and stable submissionKey retries. Do not fall back to demo on API errors.
- Preserve legacy routes. Demo is built explicitly; production uses same-origin `/app/` and `/api/`.
- Only the integration owner commits. Workers edit owned files and report test evidence.

## Review Focus

- Login/session expiration must retain current in-memory drafts while clearing stale displayed private data.
- An uncertain create/reflection response must retry with the original key, without duplicating records.
- Unknown/month/year precision must not be displayed as an invented exact date.
- Back/Forward and repeated navigation must not discard a draft without confirmation or show stale responses.
- Photos and trashed records must remain owner-scoped and exports must contain no credentials.

## Shared REST Contract

All endpoints return JSON except media/export. Protected API POSTs and JSON logout additionally require X-Archive-Account to match the authenticated principal; it is only a rejecting precondition and never selects the owner. Missing header returns 400 EXPECTED_ACCOUNT_REQUIRED and mismatch returns 401 SESSION_CHANGED. Login and legacy HTML forms do not require it. Existing Java Models records retain their field names. `EntryDetail={entry: Entry, photos: Photo[], reflections: Reflection[]}`; `StageDetail={stage: Stage, entries: Entry[], reflections: Reflection[]}`. `Page={items: EntryDetail[],page:number,hasNext:boolean}`. `Home={stages:Stage[],recentEntries:Entry[],latestReflection:ReflectionPreview|null}`. `Review={year:number,years:number[],total:number,highlights:number,stageCount:number,categoryCounts:Count[],entries:Entry[]}`.

- GET `/api/csrf` public: `{token,headerName}`. GET `/api/session`: `{username}` or 401.
- POST `/login` form username/password, JSON Accept, CSRF header: `{username}`. POST `/logout` JSON Accept and CSRF: 204. Fetch fresh CSRF after either successful operation.
- GET `/api/home`; GET `/api/stages`: Stage[]; GET `/api/stages/{id}`: StageDetail.
- GET `/api/entries?q=&year=&category=&stageId=&highlight=false&trash=false&page=0`: Page, maximum 20 items. GET `/api/entries/{id}?trash=false`: EntryDetail.
- POST `/api/stages` or `/api/stages/{id}` JSON Forms.StageForm -> StageDetail.
- POST `/api/entries` or `/api/entries/{id}` multipart fields Forms.EntryForm, files repeated -> EntryDetail.
- POST `/api/stages/{id}/reflections` or `/api/entries/{id}/reflections` JSON `{body,submissionKey}` -> updated StageDetail/EntryDetail.
- POST `/api/entries/{id}/trash`, `/restore`, `/photos/{photoId}/remove` JSON `{version}` -> 204.
- GET `/api/review?year=2026` -> Review. POST `/api/export` -> authenticated streaming ZIP. GET `/media/{id}` unchanged.
- Errors `{message:string,fields?:Record<string,string>}` with 400/401/403/404/409/413/429; no stack trace or HTML response on API/JSON auth requests.

### Task 1: REST and session boundary
**Files:** new ApiController.java, ApiErrorAdvice.java, ApiSupport.java as needed; SecurityConfiguration.java; new ApiIntegrationTest.java. Backend worker owns Java files and Java tests.
- [x] Write and run failing API tests for session/CSRF/login, owner scoping, persistence, validation, versions and idempotency.
- [x] Implement shared REST contract using existing services and safe JSON security handlers.
- [x] Verify full Maven test suite including legacy behavior.

### Task 2: Typed production adapter
**Files:** frontend/src/services/api.ts; frontend/tests/api.test.ts; frontend/src/domain/productionForms.ts and tests if needed. Adapter worker owns these files only.
- [x] Write failing transport tests covering CSRF refresh, real multipart writes, errors, versions and stable keys.
- [x] Implement typed contract and form/date helpers without demo imports or persistence.
- [x] Run all frontend tests and type checks; report evidence.

### Task 3: Production Vue interface
**Files:** frontend/src/ProductionApp.vue and frontend/src/production/**. UI worker owns these files only.
- [x] Test pure production form/state helpers first, then implement login, navigation guards, bounded reads, chapters, entries, timeline, feelings/reflections, photos, filters/pagination, favorites, trash/restore, review and ZIP export.
- [x] Use the adapter contract; surface errors and preserve drafts with stable keys on failure.
- [x] Verify frontend tests/typecheck/build; report coverage and remaining gaps.

### Task 4: Packaging and integration verification
**Files:** frontend/src/main.ts, vite.config.ts, package.json, index.html; pom.xml/Dockerfile/CI; README docs; new smoke script/tests. Integration owner owns these files.
- [x] Explicit demo build and production `/app/` build; package production output in JAR and Docker/CI without committed generated binaries or sample accounts.
- [x] Test SPA entry/resource boundaries and legacy fallback.
- [x] Run full Java, legacy JS, frontend tests/typecheck/both builds; actual synthetic HTTP create/login/edit/photo/reflection/export/logout and restart-persistence smoke against immutable JAR copy.
- [ ] Coordinate desktop/mobile browser QA through parent; record exact passed/not-run checks.
- [x] Review integrated changes and create cohesive local commit, no push until independent parent review.

## Subsequent database decision

After the integration began, the user chose MySQL for formal production. That migration is isolated in a separate worktree and will be merged after this tested Vue/API baseline. H2 evidence in this phase is not a claim of MySQL acceptance or the final production database choice.
