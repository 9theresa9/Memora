#!/usr/bin/env bash
set -euo pipefail
# Run only inside ios/ci/with-backend.sh against its fresh H2 database.
: "${JIANZHANG_TEST_CA:?Missing temporary CA}" "${RUNNER_TEMP:?Use a disposable runner}"
# Use only Crashpad's local decoder. Emit no raw dumps, memory, or arguments.
host_frames() {
    local dump
    for dump in "/tmp/android-$(id -un)/emu-crash-35.6.11.db"/{completed,pending}/*.dmp; do
        [[ -f "$dump" && "$dump" -nt "$engine/started" ]] || continue
        LD_LIBRARY_PATH="$engine/emulator/lib64" timeout 10 "$engine/emulator/crashreport" -m -d "$dump" 2>/dev/null |
            awk -F'|' '
              $1=="Crash" && $4~/^[0-9]+$/ { thread=$4; found=1 }
              found && $1==thread && $2~/^[0-9]+$/ && $2<12 &&
              $3~/^(qemu-system-x86_64-headless|lib[A-Za-z0-9_.+-]+[.]so([.][0-9]+)*)$/ &&
              $7~/^0x[0-9a-f]+$/ { print "host frame", $2, $3, $7 }' || true
    done
}
check_phone() {
    local rc=0
    if [[ -n "${pid:-}" ]] && ! kill -0 "$pid" 2>/dev/null; then
        wait "$pid" || rc=$?
        echo "Emulator exit status $rc"
        if (( rc > 128 )); then
            echo "Host signal $(kill -l "$rc")"
            host_frames
        fi
        free -h
        exit 1
    fi
}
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
# Keep full instrumentation output local. Only publish fixed markers and counts.
declare -A result=()
summary() {
    for suite in ApiTest ServerLoginTest WritingTest ReadingTest; do
        echo "Device result $suite ${result[$suite]:-not-started}"
    done
}
trap summary EXIT
run_suite() {
    local suite="$1" count="$2" rc=0
    check_phone
    result[$suite]=interrupted
    echo "Device suite $suite"
    timeout 300 adb shell am instrument -w -e class "cn.jianzhang.$suite" \
        cn.jianzhang.test/androidx.test.runner.AndroidJUnitRunner 2>&1 |
        tee "$RUNNER_TEMP/$suite.txt" |
        sed -unE 's/\r$//
          /^phase=(cover|form|submit|editor|save|return|logout|signed-out)$/p
          /^OK \([0-9]+ tests?\)$/p
          /^Tests run: [0-9]+,  Failures: [0-9]+$/p
          /^[[:space:]]*at cn[.]jianzhang[.][A-Za-z0-9_.$]+\([A-Za-z]+Test[.]kt:[0-9]+\)$/p' || rc=$?
    if (( rc != 0 )); then
        echo "Instrumentation transport exit $rc"
        sleep 1
    fi
    check_phone
    if (( rc == 0 )) && grep -Fqx "OK ($count)" <(tr -d '\r' <"$RUNNER_TEMP/$suite.txt"); then
        result[$suite]="passed ($count)"
        return 0
    fi
    result[$suite]=failed
    return 1
}
# Separate processes keep each suite independent. Report every failed suite.
status=0
run_suite ApiTest "2 tests" || status=1
run_suite ServerLoginTest "1 test" || status=1
run_suite WritingTest "5 tests" || status=1
run_suite ReadingTest "4 tests" || status=1
exit "$status"
