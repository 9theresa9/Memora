# Account safety, private backups and draft recovery

Approved implementation scope is local source and synthetic tests only. No live deployment, persistent keys, cloud storage or scheduled jobs are configured.

## Account safety
The existing settings screen gets session and security-history panels. The servlet-session process remains the source of active sessions; an opaque random public handle identifies each session without exposing the cookie ID. Revocation invalidates the actual session. Other-session revocation preserves the current session and CSRF. Current-session revocation returns a logout result. Metadata makes no device-identity claims. Events retain only a fixed event type, result and timestamp, scoped to the principal; no IP, password, token, photo or content logging. Retain 90 days and at most 1,000 events per owner; return pages of at most 20. Existing login throttling and expected-account write guards remain.

## Backup boundary
Normal users may generate only their own existing content export, with truthful generation history. A generated download is not a verified offsite backup or restore. No endpoint can download the administrator full database snapshot or password hashes. The CLI retains full-system backup/restore and gets authenticated encryption with AES-256-GCM and PBKDF2-HMAC-SHA256 with 600,000 iterations, independent random salt and nonce, and interactive passphrases only. Atomic no-overwrite and POSIX-private files remain. Authentication, checksum and semantic restore validation must finish before reporting success. Scheduled/offsite backup is documented as unconfigured.

## Draft boundary
Server drafts cover entry, fragment and topic editors only, using explicitly allowed text/scalar/reference fields; never photos, passwords or authentication material. The payload also preserves the stable submission key and safe textual uncertain-attempt state. Each owner has at most 50 drafts, retained for seven days after a successful save. Draft revisions and target record versions are separate. Recovery is explicit and never silently saves over a final record; changed/deleted/converted targets are identified as conflicts. The same account can recover after refresh or reauthentication; account switch clears private client state and never retrieves the former owner's data. Autosave is debounced and bounded, and errors retain in-memory content. Discard is explicit. Logical snapshots gain a backwards-compatible version containing appropriate new durable data, excluding live sessions and session secrets.

## Verification
TDD per component, existing regression suites, genuine MySQL migrations/API/isolation/concurrency, encrypted corruption/wrong-key/truncation/no-overwrite/round-trip checks, and packaged HTTP plus restart recovery. An independent reviewer checks integrated source before the final local commit. No push or public-demo change is included.
