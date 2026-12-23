#!/usr/bin/env bash
# Isolated test only: real S3-compatible provider with synthetic generated files.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d)"
PID=""
cleanup(){ if [[ -n "$PID" ]]; then kill "$PID" 2>/dev/null || true; wait "$PID" 2>/dev/null || true; fi; rm -rf "$WORK"; }
trap cleanup EXIT
curl -fLsS --retry 3 https://github.com/seaweedfs/seaweedfs/releases/download/4.59/linux_amd64.tar.gz -o "$WORK/weed.tgz"
echo "6d4d63ecde9772b34aea4a23d159179dab050ad5d0163d2718d619c88728d8ab  $WORK/weed.tgz" | sha256sum -c -
tar -C "$WORK" -xzf "$WORK/weed.tgz" weed
mkdir "$WORK/data"
export JOURNAL_TEST_S3_ENDPOINT=http://127.0.0.1:18333
export JOURNAL_TEST_S3_KEY=test-access
export JOURNAL_TEST_S3_SECRET=test-secret
AWS_ACCESS_KEY_ID="$JOURNAL_TEST_S3_KEY" AWS_SECRET_ACCESS_KEY="$JOURNAL_TEST_S3_SECRET" \
 "$WORK/weed" mini -dir="$WORK/data" -ip=127.0.0.1 -ip.bind=127.0.0.1 -s3.port=18333 \
 -master.port=19333 -filer.port=18888 -volume.port=18080 -admin.port=12536 -admin.port.legacy=0 \
 -admin.allowInsecureBind=false >"$WORK/weed.log" 2>&1 &
PID=$!
ready=0
for _ in $(seq 1 60); do
  if ! kill -0 "$PID" 2>/dev/null; then cat "$WORK/weed.log"; exit 1; fi
  if curl -s --max-time 1 -o /dev/null "$JOURNAL_TEST_S3_ENDPOINT/"; then ready=1; break; fi
  sleep 1
done
if [[ "$ready" != 1 ]]; then cat "$WORK/weed.log"; exit 1; fi
cd "$ROOT"
if ! mvn -B -ntp -Dtest=S3PhotoStorageTest test; then tail -150 "$WORK/weed.log"; exit 1; fi
python3 - <<'PY'
import xml.etree.ElementTree as ET
r=ET.parse('target/surefire-reports/TEST-com.jianzhang.journal.S3PhotoStorageTest.xml').getroot()
assert int(r.attrib['tests']) >= 6 and int(r.attrib['skipped']) == 0 and int(r.attrib['failures']) == 0 and int(r.attrib['errors']) == 0, r.attrib
print('Real S3 test suite passed without skips:',r.attrib['tests'])
PY
