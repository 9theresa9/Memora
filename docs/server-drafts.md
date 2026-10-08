# Private server drafts

Server drafts contain recoverable text for entry, fragment, and topic editors. They are separate records: saving or recovering a draft never creates, updates, restores, or converts a final record. The owner always comes from the authenticated principal. Every write uses the existing CSRF and `X-Archive-Account` preconditions; responses have `Cache-Control: no-store`.

## API contract

- `GET /api/drafts`: a bare array of active metadata summaries, newest first, at most 50. Summary fields are `id`, `kind`, `revision`, `targetId`, `targetVersion`, `submissionKey`, `createdAt`, `updatedAt`, `expiresAt`, and `target`. No draft text or attempt payload is included.
- `POST /api/drafts/{id}`: save the full current draft using a client-generated canonical UUID ID. Supply `revision: 0` for creation; subsequent saves use the returned revision. Returns the full saved draft, including `form` and nullable `attempt`, plus summary fields.
- `GET /api/drafts/{id}`: explicitly read the full draft.
- `POST /api/drafts/{id}/recover` with `{ "revision": 1 }`: explicitly retrieve the exact current draft and live target state. It does not apply the draft to a final record. A stale draft revision returns 409.
- `POST /api/drafts/{id}/discard` with `{ "revision": 1 }`: delete that revision of the draft, returning 204. A stale revision returns 409.

Example save:

```json
{
  "kind": "entry",
  "revision": 0,
  "targetId": null,
  "targetVersion": null,
  "submissionKey": "bd2e26dd-8f76-4d62-bd12-aa86d7f071c0",
  "form": {
    "body": "A thought still taking shape",
    "title": "",
    "date": "2024-",
    "precision": "MONTH"
  },
  "attempt": null
}
```

`kind` is lowercase `entry`, `fragment`, or `topic`. `targetId` and `targetVersion` must be both null (new final record), or a canonical UUID and nonnegative integer (editing a final record). `submissionKey` is a canonical UUID and remains stable. `revision` counts draft writes; `targetVersion` belongs to the final record and does not advance when saving the draft.

## Strict payload boundary

Each `form` is an object with only these fields. Fields may be absent; empty text and incomplete required fields are allowed, so an editor can save unfinished work. Text is preserved, never trimmed or date-normalized.

| Kind | Allowed fields and bounds |
| --- | --- |
| entry | `stageId` UUID, empty string, or null; `title` 120; `body` 100,000; `feelings` 30,000; `occurredOn` 10 or null; `precision` 10; `category` 20; `mood` 60; `place` 160; `tags` 300; `highlight` boolean; `date` 10 |
| fragment | `body` 10,000; `occurredOn` 10 or null; `precision` 10; `date` 10 |
| topic | `title` 120; `description` 10,000; `entryIds` an ordered, duplicate-free array of at most 200 canonical UUIDs |

Numbers denote maximum Java string lengths. `date` preserves the raw editor date, including a partially entered date. `occurredOn` is also bounded textual draft input, not an assertion that a final date is valid. Final-record APIs still perform their normal validation. String fields cannot contain arrays, objects, booleans, or numbers; boolean and integer fields do not coerce strings. Unknown fields are rejected at every level. Owner, passwords, tokens, photos, filenames, arbitrary nested data, and editor `version`/`submissionKey` fields are not accepted inside `form`.

The optional `attempt` preserves the original final-record submission separately from the current edited form:

```json
{
  "submissionKey": "bd2e26dd-8f76-4d62-bd12-aa86d7f071c0",
  "targetId": null,
  "targetVersion": null,
  "form": { "body": "The original submitted text", "precision": "UNKNOWN" },
  "uncertain": true,
  "hadFiles": false
}
```

Attempt identity must match the draft. The attempt form uses the same strict field allowlist. An uncertain original cannot be removed or rewritten by an autosave; current text may continue to change independently. A non-uncertain checkpoint also preserves its original fields while present. After a definitive final-request rejection, explicitly save `attempt: null` before checkpointing a different corrected attempt. A restored checkpoint is treated as uncertain by the client because the final request may have run before interruption. `hadFiles` records only that photos were involved. It never stores photo bytes or filenames. A recovered attempt with `hadFiles: true` cannot safely be replayed as text-only: the client must inspect the final-record result and obtain the missing photo state rather than claiming an identical retry.

## Versions, recovery, and conflicts

The target state is an object `{ "status": "CURRENT", "currentVersion": 3, "currentId": "..." }`. Nullable fields are serialized as null. Status values:

- `NEW`: no target and no final record found for the stable submission key
- `CURRENT`: the target exists and still has the saved version
- `STALE`: the target exists at a different version
- `DELETED`: the target or an already-submitted record is in the recycle bin
- `CONVERTED`: a fragment has been converted
- `MISSING`: the target is unavailable to this owner
- `SUBMITTED`: a new-record submission key already belongs to an existing final record

The client must present conflicts rather than automatically overwriting or resurrecting final content. The ordinary final-record APIs remain the authority for versions and idempotency, including races after draft retrieval. Target IDs are never looked up without their owner.

The draft kind, target ID/version, and submission key are immutable for an ID. After a final save is confirmed, discard the old draft at its latest revision. If the user made later edits, create a fresh draft ID targeting the confirmed final record/version and use its editor's new submission key. Do not silently retarget an uncertain draft.

An exact repetition of the immediately previous successful save is idempotent, including a create whose response was lost. It returns the same revision and timestamps without renewing expiry or consuming another write. A changed payload using a stale revision returns 409. Parallel differing saves against one revision have one winner.

## Retention and limits

A successful new-revision save expires seven days later. Expired drafts do not appear in lists and cannot be read, recovered, or updated. At most 50 active drafts are kept per owner; capacity returns 409 and never evicts another active draft. Successful saves are bounded to 60 per owner per fixed one-minute window. Exact retries do not consume quota. Rate exhaustion returns 429 while preserving existing draft content. Expired records are removed opportunistically on a later draft save; no background cleanup schedule is configured here. Discard and expiry cleanup retain a content-free `draft_tombstones` record for another seven days, so a delayed initial save cannot recreate that draft during this protection window. Tombstones never contain text, and are not counted as active drafts. They are pruned only after their own expiry, never evicted early. The successful-save rate bounds their creation volume. After the protection window, a client must still use a fresh UUID for a new draft.

## Storage and snapshots

V5 adds `server_drafts`, content-free `draft_tombstones(id, owner, expires_at)`, and operational `draft_write_limits`. Logical snapshots preserve draft tombstones to preserve protection across an administrative restore. `server_drafts.payload_json` contains only canonical `{form,attempt}` JSON. `DraftPayload.validateStored(kind, targetId, targetVersion, submissionKey, payloadJson)` is the public structural validator for trusted backup/export consumers; it throws `IllegalArgumentException` for invalid content. Logical snapshot integration checks owner/reference relationships and timestamps separately. Live rate-window state is operational metadata and is not part of a user content export.

No live data is accessed or purged by this implementation work. Migration/API/isolation/concurrency tests use synthetic records; `MySqlDraftApiTest` runs the same contract against MySQL only when its explicit test environment variables are provided.
