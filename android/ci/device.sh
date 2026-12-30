#!/usr/bin/env bash
set -euo pipefail
# Run only inside ios/ci/with-backend.sh against its fresh H2 database.
: "${JIANZHANG_TEST_CA:?Missing temporary CA}" "${RUNNER_TEMP:?Use a disposable runner}"
fixture=$(mktemp -d "$RUNNER_TEMP/loopback.XXXXXX")
mkdir -p "$fixture/res/xml" "$fixture/res/raw"
cp "$JIANZHANG_TEST_CA" "$fixture/res/raw/fixture.pem"
cat > "$fixture/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:networkSecurityConfig="@xml/fixture_security" />
</manifest>
XML
cat > "$fixture/res/xml/fixture_security.xml" <<'XML'
<network-security-config>
    <domain-config cleartextTrafficPermitted="false">
        <domain>localhost</domain>
        <trust-anchors><certificates src="@raw/fixture" /></trust-anchors>
    </domain-config>
</network-security-config>
XML
cd android
JIANZHANG_ANDROID_FIXTURE="$fixture" ./gradlew --console=plain :app:assembleDebug :app:assembleDebugAndroidTest
timeout 180 adb wait-for-device
for i in {1..180}; do
    if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; then break; fi
    sleep 2
done
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell wm size
adb shell wm density
adb reverse tcp:18443 tcp:18443
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w cn.jianzhang.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/results.txt"
grep -E '^OK \([1-9][0-9]* tests?\)' "$RUNNER_TEMP/results.txt"
