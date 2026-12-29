#!/bin/bash
set -euo pipefail
phone=$1
shift
xcodebuild -project ios/Jianzhang.xcodeproj -scheme Jianzhang -configuration Debug \
  -sdk iphonesimulator -destination "platform=iOS Simulator,id=$phone" \
  -derivedDataPath "${RUNNER_TEMP:-$TMPDIR}/JianzhangDerivedData" \
  -parallel-testing-enabled NO CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO "$@"
