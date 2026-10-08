#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
# Node is a build-time dependency only. The resulting production JAR runs with Java 21 and a private MySQL 8.4 database.
(cd frontend && npm ci && npm test && npm run build && npm run build:demo)
node scripts/verify-production-build.mjs
mvn -B -ntp clean verify "$@"
node --test src/test/js/*.test.cjs
