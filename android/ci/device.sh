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
# Release the compiler heap before the emulator begins software rendering.
if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
    ./gradlew --stop
    # Drop only the scratch directory allocated in this job. Android 35
    # can reserve at least 6 GiB regardless of the requested data size.
    python3 - <<'PYTHON'
import os, pathlib, shutil
root = pathlib.Path(os.environ["RUNNER_TEMP"]).resolve()
home = pathlib.Path(os.environ["GRADLE_USER_HOME"]).resolve()
if home.parent != root or not home.name.startswith("journal-gradle."):
    raise RuntimeError("expected a job-local Gradle home")
shutil.rmtree(home)
PYTHON
    source ci/phone.sh
fi
# Never select a physical device or a different emulator by accident.
[[ "${ANDROID_SERIAL:-}" =~ ^emulator-[0-9]+$ ]] || { echo "Specify a disposable emulator serial"; exit 1; }
check_phone() {
    if [[ -n "${pid:-}" ]] && ! kill -0 "$pid" 2>/dev/null; then
        wait "$pid" || echo "Emulator exit status $?"
        free -h
        tail -35 "$RUNNER_TEMP/emulator.log"
        exit 1
    fi
}
deadline=$((SECONDS+360))
while true; do
    check_phone
    if [[ "$(timeout 6 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]] &&
       timeout 10 adb shell pm path android 2>/dev/null | grep -q '^package:'; then
        break
    fi
    (( SECONDS < deadline )) || { echo "Boot or package manager timeout"; exit 1; }
    sleep 2
done
adb shell input keyevent 82
adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell wm size
adb shell wm density
adb reverse tcp:18443 tcp:18443
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
free -h
run_suite() {
    local suite="$1" count="$2"
    echo "Device suite $suite"
    check_phone
    if ! timeout 300 adb shell am instrument -w -e class "cn.jianzhang.$suite" \
        cn.jianzhang.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/$suite.txt"; then
        free -h
        adb devices
        if [[ -n "${pid:-}" ]] && ! kill -0 "$pid" 2>/dev/null; then
            wait "$pid" || echo "Emulator exit status $?"
            exit 1
        fi
        return 1
    fi
    check_phone
    grep -Fqx "OK ($count)" <(tr -d '\r' <"$RUNNER_TEMP/$suite.txt")
}
# Separate processes keep each suite independent. Report every failed suite.
status=0
run_suite ApiTest "2 tests" || status=1
run_suite ServerLoginTest "1 test" || status=1
run_suite WritingTest "5 tests" || status=1
run_suite ReadingTest "4 tests" || status=1
exit "$status"
