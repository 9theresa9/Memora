# Frontend HTTP transport boundary — 2026-10-19

Base: e9fe3e89d1c755e66851cbef71f9ab43a45e4d31. Branch: frontend.
Approved scope: the same-origin transport task in the modular boundaries plan.

requestResponse now owns the existing headers/default Accept and credentials=same-origin/cache=no-store/redirect=error options. ApiClient retains account/CSRF epochs, error/status interpretation, JSON and ZIP decoding and every business interface. .gitattributes pins source/test LF bytes so Windows checkout does not break the existing source-parsing tests.

Verification with portable Node 24.10.0:
- RED: new transport tests fail because httpTransport.ts is absent.
- GREEN: node --experimental-strip-types --test --test-reporter=tap tests/httpTransport.test.ts: 5/5 pass, 0 skipped.
- npm run check: 216/216 tests pass, 0 skipped; vue-tsc and both production/demo Vite builds pass.
- The redirect test uses actual loopback HTTP and global fetch, verifying the redirect target receives no request. Other transport tests exercise the emitted request policy, multipart header handling, original HTTP response/error ownership and no automatic write retry.

No application source/test assertions were changed for the earlier CRLF baseline issue: this isolated checkout was restored to exact Git blob bytes before changes. Existing test failures were not hidden with skips. No real browser or Java HTTP combination is claimed by these unit/transport checks; that remains later integration work.

At the time of verification, pushes to the Memora frontend and backend branches ran checks without deploying to production. No remote push, deployment or main merge occurred.
